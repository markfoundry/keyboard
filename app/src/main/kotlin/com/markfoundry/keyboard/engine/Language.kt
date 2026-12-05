package com.markfoundry.keyboard.engine

/** A typing language: the same QWERTY keys, a different word list. Asset names are `dict/<id>.bin`, `.next.bin`, `.whitelist.tsv`. */
enum class Language(val id: String, val label: String) {
    ENGLISH("en_US", "English"),
    HINGLISH("hi_Latn", "Hinglish");

    val other: Language get() = if (this == ENGLISH) HINGLISH else ENGLISH

    companion object {
        fun byId(id: String?): Language = entries.firstOrNull { it.id == id } ?: ENGLISH
    }
}
