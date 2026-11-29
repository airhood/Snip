package com.snip.app.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.snip.app.ai.AiProvider
import com.snip.app.capture.SelectionMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "snip_settings")

enum class ActivationMode { ASSISTANT_ROLE, EDGE_SWIPE }
enum class ResponseMode { NATIVE_APP_INTENT, OWN_API }
enum class EdgeSide { LEFT, RIGHT }
enum class EdgePosition { TOP, CENTER, BOTTOM }

data class SnipSettings(
    val activationMode: ActivationMode = ActivationMode.EDGE_SWIPE,
    val responseMode: ResponseMode = ResponseMode.NATIVE_APP_INTENT,
    val edgeSide: EdgeSide = EdgeSide.RIGHT,
    val edgePosition: EdgePosition = EdgePosition.CENTER,
    val defaultPrompt: String = "",
    val defaultNativeTargetPackage: String? = null,
    val activeProvider: AiProvider = AiProvider.ANTHROPIC,
    val modelByProvider: Map<AiProvider, String> = AiProvider.entries.associateWith { it.defaultModel },
    val defaultSelectionMode: SelectionMode = SelectionMode.RECTANGLE,
    val annotationColor: Int = 0xFF6FA8F0.toInt(),
    /** How many of a conversation's most recent images still get resent with each follow-up
     * request — older ones are dropped from the request (their text stays). Bounds per-turn
     * payload size regardless of how long a conversation gets; see ChatViewModel. */
    val imageContextWindowSize: Int = 3,
)

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.dataStore

    private object Keys {
        val ACTIVATION_MODE = stringPreferencesKey("activation_mode")
        val RESPONSE_MODE = stringPreferencesKey("response_mode")
        val EDGE_SIDE = stringPreferencesKey("edge_side")
        val EDGE_POSITION = stringPreferencesKey("edge_position")
        val DEFAULT_PROMPT = stringPreferencesKey("default_prompt")
        val DEFAULT_NATIVE_TARGET = stringPreferencesKey("default_native_target")
        val ACTIVE_PROVIDER = stringPreferencesKey("active_provider")
        val DEFAULT_SELECTION_MODE = stringPreferencesKey("default_selection_mode")
        val ANNOTATION_COLOR = intPreferencesKey("annotation_color")
        val IMAGE_CONTEXT_WINDOW_SIZE = intPreferencesKey("image_context_window_size")
        fun modelKey(provider: AiProvider) = stringPreferencesKey("model_${provider.name}")
    }

    val settings: Flow<SnipSettings> = store.data.map { prefs ->
        SnipSettings(
            activationMode = prefs[Keys.ACTIVATION_MODE]?.let { runCatching { ActivationMode.valueOf(it) }.getOrNull() }
                ?: ActivationMode.EDGE_SWIPE,
            responseMode = prefs[Keys.RESPONSE_MODE]?.let { runCatching { ResponseMode.valueOf(it) }.getOrNull() }
                ?: ResponseMode.NATIVE_APP_INTENT,
            edgeSide = prefs[Keys.EDGE_SIDE]?.let { runCatching { EdgeSide.valueOf(it) }.getOrNull() }
                ?: EdgeSide.RIGHT,
            edgePosition = prefs[Keys.EDGE_POSITION]?.let { runCatching { EdgePosition.valueOf(it) }.getOrNull() }
                ?: EdgePosition.CENTER,
            defaultPrompt = prefs[Keys.DEFAULT_PROMPT] ?: "",
            defaultNativeTargetPackage = prefs[Keys.DEFAULT_NATIVE_TARGET],
            activeProvider = prefs[Keys.ACTIVE_PROVIDER]?.let { runCatching { AiProvider.valueOf(it) }.getOrNull() }
                ?: AiProvider.ANTHROPIC,
            modelByProvider = AiProvider.entries.associateWith { provider ->
                prefs[Keys.modelKey(provider)] ?: provider.defaultModel
            },
            defaultSelectionMode = prefs[Keys.DEFAULT_SELECTION_MODE]?.let { runCatching { SelectionMode.valueOf(it) }.getOrNull() }
                ?: SelectionMode.RECTANGLE,
            annotationColor = prefs[Keys.ANNOTATION_COLOR] ?: 0xFF6FA8F0.toInt(),
            imageContextWindowSize = prefs[Keys.IMAGE_CONTEXT_WINDOW_SIZE] ?: 3,
        )
    }

    suspend fun setActivationMode(mode: ActivationMode) = store.edit { it[Keys.ACTIVATION_MODE] = mode.name }
    suspend fun setResponseMode(mode: ResponseMode) = store.edit { it[Keys.RESPONSE_MODE] = mode.name }
    suspend fun setEdgeSide(side: EdgeSide) = store.edit { it[Keys.EDGE_SIDE] = side.name }
    suspend fun setEdgePosition(position: EdgePosition) = store.edit { it[Keys.EDGE_POSITION] = position.name }
    suspend fun setDefaultPrompt(prompt: String) = store.edit { it[Keys.DEFAULT_PROMPT] = prompt }
    suspend fun setDefaultNativeTarget(pkg: String?) = store.edit {
        if (pkg == null) it.remove(Keys.DEFAULT_NATIVE_TARGET) else it[Keys.DEFAULT_NATIVE_TARGET] = pkg
    }
    suspend fun setActiveProvider(provider: AiProvider) = store.edit { it[Keys.ACTIVE_PROVIDER] = provider.name }
    suspend fun setModel(provider: AiProvider, model: String) = store.edit { it[Keys.modelKey(provider)] = model }
    suspend fun setDefaultSelectionMode(mode: SelectionMode) = store.edit { it[Keys.DEFAULT_SELECTION_MODE] = mode.name }
    suspend fun setAnnotationColor(color: Int) = store.edit { it[Keys.ANNOTATION_COLOR] = color }
    suspend fun setImageContextWindowSize(size: Int) = store.edit { it[Keys.IMAGE_CONTEXT_WINDOW_SIZE] = size }
}
