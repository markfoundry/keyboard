package com.markfoundry.keyboard.engine

/** A one-time code the way an app copies it: 4 to 8 digits on their own, split once by a space or dash at most ("123 456"). */
object OneTimeCode {
    private val SHAPE = Regex("""\d{4,8}|\d{3,4}[ -]\d{3,4}""")

    /** The digits of [raw] when all of it is a code, otherwise null. */
    fun parse(raw: String?): String? {
        val text = raw?.trim() ?: return null
        return if (SHAPE.matches(text)) text.filter { it in '0'..'9' } else null
    }
}
