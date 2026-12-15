package com.rehearsecam.director

/** Explicit preferences survive an incomplete or timed-out model turn. Coordinates always come from a frame or a tap. */
data class SetupRequest(val label: String?, val landscape: Boolean?, val fullBody: Boolean, val cinematic: Boolean) {
    companion object {
        private val joined = Regex("""\band\s+the\s+([\p{L}\p{N}-]+(?:\s+[\p{L}\p{N}-]+){0,2})\s+(?:clear|unobstructed)\b""",RegexOption.IGNORE_CASE)
        private val clear = Regex("""\b(?:keep|leave)\s+(?:the\s+)?([\p{L}\p{N}-]+(?:\s+[\p{L}\p{N}-]+){0,2})\s+(?:clear|unobstructed)\b""",RegexOption.IGNORE_CASE)
        private val avoid = Regex("""\b(?:don't|do not)\s+block\s+(?:the\s+)?([\p{L}\p{N}-]+(?:\s+[\p{L}\p{N}-]+){0,2})(?:[.!?,]|$)""",RegexOption.IGNORE_CASE)
        fun parse(text: String): SetupRequest {
            val label = (clear.find(text) ?: avoid.find(text) ?: joined.find(text))?.groupValues?.get(1)?.lowercase()
            val words = text.lowercase().split(Regex("""[^\p{L}\p{N}]+""")).toSet()
            val landscape = when {
                "portrait" in words && "landscape" !in words -> false
                "landscape" in words && "portrait" !in words -> true
                else -> null
            }
            return SetupRequest(label,landscape,"body" in words && ("full" in words || "entire" in words),
                "cinematic" in words)
        }
    }
}
