package com.snip.app.ai

/** USD per 1 million tokens, best-effort snapshot (Nov 2026) — providers change these without
 * notice and some figures come from third-party trackers rather than the providers' own pages,
 * so treat displayed costs as an estimate, not a bill. A model not in this table (including any
 * custom string typed into "기타") just shows token counts with no $ figure, rather than guessing. */
private val PRICE_PER_MILLION_TOKENS_USD: Map<String, Pair<Double, Double>> = mapOf(
    // Claude — input to output
    "claude-opus-5" to (5.0 to 25.0),
    "claude-sonnet-5" to (2.0 to 10.0),
    "claude-fable-5-1" to (10.0 to 50.0),
    "claude-sonnet-4-6" to (3.0 to 15.0),
    "claude-haiku-4-5-20251001" to (1.0 to 5.0),
    "claude-haiku-4-5" to (1.0 to 5.0),
    // ChatGPT — third-party pricing trackers disagree on whether Sol/Terra/Luna carry a "6" or
    // "6.1" generation number; both spellings show up in the wild, so both are priced the same.
    "gpt-6-astra" to (10.0 to 50.0),
    "gpt-6-sol" to (2.0 to 10.0),
    "gpt-6.1-sol" to (2.0 to 10.0),
    "gpt-6-luna" to (0.10 to 0.50),
    "gpt-6.1-luna" to (0.10 to 0.50),
    "gpt-5.6-terra" to (2.50 to 15.0),
    "gpt-6.1-terra" to (2.50 to 15.0),
    // Gemini
    "gemini-3.8-flash" to (0.75 to 3.75),
    "gemini-3.5-flash-lite" to (0.30 to 2.50),
    "gemini-3.1-pro" to (2.0 to 12.0),
    "gemini-2.5-flash" to (0.30 to 2.50),
)

object ModelPricing {
    /** [model] may be a bare model id or an OpenRouter-style "provider/model" string. */
    fun estimateCostUsd(model: String, inputTokens: Int, outputTokens: Int): Double? {
        val (inputPrice, outputPrice) = PRICE_PER_MILLION_TOKENS_USD[model.substringAfterLast('/')] ?: return null
        return (inputTokens * inputPrice + outputTokens * outputPrice) / 1_000_000.0
    }
}
