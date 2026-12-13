package ai.kubedroid.feature.workspace

import androidx.annotation.DrawableRes
import ai.kubedroid.core.design.R as DesignR

/**
 * P2 A3: real official brand icons (converted by scripts/svg2vd.py from
 * official sources — zero generic placeholders, zero emojis).
 * Returns null when no honest icon exists rather than faking one.
 */
@DrawableRes
fun providerIconFor(provider: String): Int? = when (provider) {
    "google" -> DesignR.drawable.brand_google
    "openai" -> DesignR.drawable.brand_openai
    "anthropic" -> DesignR.drawable.brand_anthropic
    "opencode", "OpenCode" -> DesignR.drawable.brand_opencode
    // Free models are served through the OpenCode runtime.
    "OpenCode Free" -> DesignR.drawable.brand_opencode
    "deepseek" -> DesignR.drawable.brand_deepseek
    "openrouter" -> DesignR.drawable.brand_openrouter
    "gemini" -> DesignR.drawable.brand_gemini
    "github" -> DesignR.drawable.brand_github
    "antigravity" -> DesignR.drawable.brand_antigravity
    "claude code", "claude" -> DesignR.drawable.brand_claude
    else -> null
}

/**
 * P2 A3: the empty-state hero switches with the ACTIVE ENGINE —
 * `Claude Code` shows the real Claude mark (+ its title, already the
 * engine label); OpenCode keeps the official geometric wordmark.
 */
@DrawableRes
fun heroIconFor(engineLabel: String): Int? = when {
    engineLabel.contains("Claude", ignoreCase = true) -> DesignR.drawable.brand_claude
    else -> null // OpenCode (and blank) use the official wordmark.
}
