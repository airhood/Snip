package com.snip.app.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.snip.app.SnipApplication
import com.snip.app.ai.AiProvider
import com.snip.app.ai.ChatRole
import com.snip.app.ai.ChatTurn
import com.snip.app.ai.ImageAttachment
import com.snip.app.ai.StreamEvent
import com.snip.app.ai.aiClientFor
import com.snip.app.capture.CaptureStore
import com.snip.app.data.db.ConversationEntity
import com.snip.app.data.db.MessageEntity
import com.snip.app.data.db.UsageRecordEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** How many images beyond the user's configured window can still accumulate before a trim
 * happens — see buildTurnsForRequest for why this needs to be "rare", not "every request". */
private const val IMAGE_TRIM_HYSTERESIS_GAP = 10

data class DisplayMessage(val role: ChatRole, val text: String, val imagePath: String?)

data class ChatUiState(
    val provider: AiProvider = AiProvider.ANTHROPIC,
    val model: String = "",
    val messages: List<DisplayMessage> = emptyList(),
    val isStreaming: Boolean = false,
    val error: String? = null,
    val missingApiKey: Boolean = false,
)

class ChatViewModel(private val app: SnipApplication) : ViewModel() {

    private var conversationId: Long? = null
    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state

    fun start(imagePath: String, initialPrompt: String, existingConversationId: Long?) {
        viewModelScope.launch {
            val settings = app.settingsRepository.settings.first()
            val provider = settings.activeProvider
            val model = settings.modelByProvider[provider] ?: provider.defaultModel
            _state.value = _state.value.copy(provider = provider, model = model)

            if (!app.apiKeyStore.hasKey(provider)) {
                _state.value = _state.value.copy(missingApiKey = true)
                return@launch
            }

            conversationId = existingConversationId ?: createConversation(provider, model)
            val history = loadHistory(conversationId!!)
            _state.value = _state.value.copy(messages = history)

            sendUserTurn(text = initialPrompt, imagePath = imagePath)
        }
    }

    /** Loads an existing conversation to view/continue it — no new capture involved. */
    fun open(existingConversationId: Long) {
        viewModelScope.launch {
            val conversation = app.database.conversationDao().getById(existingConversationId) ?: return@launch
            val provider = runCatching { AiProvider.valueOf(conversation.provider) }.getOrDefault(AiProvider.ANTHROPIC)
            conversationId = existingConversationId
            _state.value = _state.value.copy(
                provider = provider,
                model = conversation.model,
                messages = loadHistory(existingConversationId),
                missingApiKey = !app.apiKeyStore.hasKey(provider),
            )
        }
    }

    fun sendFollowUp(text: String, imagePath: String? = null) {
        if (text.isBlank() && imagePath == null) return
        sendUserTurn(text = text, imagePath = imagePath)
    }

    private fun sendUserTurn(text: String, imagePath: String?) {
        viewModelScope.launch {
            val cid = conversationId ?: return@launch
            val provider = _state.value.provider
            val model = _state.value.model
            val apiKey = app.apiKeyStore.getKey(provider) ?: return@launch
            val isFirstMessage = _state.value.messages.isEmpty()

            persistMessage(cid, ChatRole.USER, text, imagePath)
            touchConversation(cid, newTitle = if (isFirstMessage) text.take(40) else null)
            _state.value = _state.value.copy(
                messages = _state.value.messages + DisplayMessage(ChatRole.USER, text, imagePath),
                isStreaming = true,
                error = null,
            )

            val turns = buildTurnsForRequest(cid)
            val client = aiClientFor(provider)
            val builder = StringBuilder()
            // Every provider client fires Done twice on a normal finish — once for the
            // explicit completion event/marker, again from the connection's onClosed — so
            // guard against persisting (and displaying) the same reply a second time.
            var persisted = false
            var usage: StreamEvent.Usage? = null
            client.streamReply(apiKey, model, turns).collect { event ->
                when (event) {
                    is StreamEvent.TextDelta -> {
                        builder.append(event.text)
                        updateStreamingAssistantMessage(builder.toString())
                    }
                    is StreamEvent.Error -> {
                        _state.value = _state.value.copy(isStreaming = false, error = event.message)
                    }
                    is StreamEvent.Usage -> usage = event
                    is StreamEvent.Done -> {
                        _state.value = _state.value.copy(isStreaming = false)
                        if (!persisted && builder.isNotEmpty()) {
                            persisted = true
                            persistMessage(cid, ChatRole.ASSISTANT, builder.toString(), null)
                            usage?.let { recordUsage(provider, model, it) }
                        }
                    }
                }
            }
        }
    }

    private fun updateStreamingAssistantMessage(text: String) {
        val current = _state.value.messages
        val last = current.lastOrNull()
        _state.value = if (last?.role == ChatRole.ASSISTANT) {
            _state.value.copy(messages = current.dropLast(1) + DisplayMessage(ChatRole.ASSISTANT, text, null))
        } else {
            _state.value.copy(messages = current + DisplayMessage(ChatRole.ASSISTANT, text, null))
        }
    }

    private suspend fun buildTurnsForRequest(conversationId: Long): List<ChatTurn> {
        val entities = app.database.messageDao().getForConversation(conversationId)
        // Every turn resends the *entire* history, so an old image re-encoded as base64 text on
        // every single follow-up made a long-lived, often-reused conversation's request body
        // grow unboundedly — slower each time, and eventually large enough that serializing it
        // to a JSON string threw OutOfMemoryError outright.
        //
        // The first fix recomputed "keep last N images" on *every* request. That's worse than
        // the bug it fixed: prefix caching needs a byte-identical prefix, and sliding the window
        // on every new image retroactively edits an older message's content (its image vanishes)
        // instead of just appending new content at the tail. That breaks the cached prefix for
        // everything after it — on every single turn, if images arrive often — forcing full-price
        // reprocessing of the whole growing history each time. Measured effect: cache hit rate
        // dropped to 0% and cost rose rather than fell.
        //
        // Fix: hysteresis. Don't touch anything until the image count crosses a much higher
        // ceiling, then trim once, hard, back down to the target window. Below the ceiling, every
        // request is a pure append (new message added, nothing earlier changed) — exactly what
        // caching needs — so this only pays the "rebuild the cache" cost once per `HYSTERESIS_GAP`
        // images instead of once per image.
        val imageWindowSize = app.settingsRepository.settings.first().imageContextWindowSize
        val imageEntities = entities.filter { it.imagePath != null }
        val idsToKeepImageFor = if (imageEntities.size <= imageWindowSize + IMAGE_TRIM_HYSTERESIS_GAP) {
            imageEntities.map { it.id }.toSet()
        } else {
            imageEntities.takeLast(imageWindowSize).map { it.id }.toSet()
        }
        return entities.map { entity ->
            val images = if (entity.id in idsToKeepImageFor) {
                entity.imagePath?.let { CaptureStore.base64PngFromPath(it) }
                    ?.let { listOf(ImageAttachment(it)) } ?: emptyList()
            } else {
                emptyList()
            }
            ChatTurn(
                role = if (entity.role == "USER") ChatRole.USER else ChatRole.ASSISTANT,
                text = entity.text,
                images = images,
            )
        }
    }

    private suspend fun loadHistory(conversationId: Long): List<DisplayMessage> =
        app.database.messageDao().getForConversation(conversationId).map {
            DisplayMessage(if (it.role == "USER") ChatRole.USER else ChatRole.ASSISTANT, it.text, it.imagePath)
        }

    private suspend fun createConversation(provider: AiProvider, model: String): Long =
        app.database.conversationDao().insert(
            ConversationEntity(
                title = "새 대화 ${System.currentTimeMillis()}",
                provider = provider.name,
                model = model,
                updatedAt = System.currentTimeMillis(),
            ),
        )

    /** updatedAt only got set once at creation, so the history list never re-sorted by
     * actual last activity — every follow-up needs to bump it, not just the first message. */
    private suspend fun touchConversation(conversationId: Long, newTitle: String?) {
        val existing = app.database.conversationDao().getById(conversationId) ?: return
        app.database.conversationDao().update(
            existing.copy(
                title = newTitle?.takeIf { it.isNotBlank() } ?: existing.title,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    private suspend fun recordUsage(provider: AiProvider, model: String, usage: StreamEvent.Usage) {
        app.database.usageDao().insert(
            UsageRecordEntity(
                provider = provider.name,
                model = model,
                inputTokens = usage.inputTokens,
                outputTokens = usage.outputTokens,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    private suspend fun persistMessage(conversationId: Long, role: ChatRole, text: String, imagePath: String?) {
        app.database.messageDao().insert(
            MessageEntity(
                conversationId = conversationId,
                role = role.name,
                text = text,
                imagePath = imagePath,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    class Factory(private val app: SnipApplication) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ChatViewModel(app) as T
    }
}
