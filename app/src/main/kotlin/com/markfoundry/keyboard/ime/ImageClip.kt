package com.markfoundry.keyboard.ime

/** Whether a field that lists the kinds of content it takes (a chat box) takes a copied picture of type [mime]. */
object ImageClip {
    fun accepts(fieldTypes: Array<String>?, mime: String): Boolean {
        if (fieldTypes == null || !mime.startsWith("image/")) return false
        return fieldTypes.any { t ->
            when {
                t == "*/*" || t == "image/*" -> true
                t.endsWith("/*") -> mime.startsWith(t.dropLast(1))
                else -> t.equals(mime, ignoreCase = true)
            }
        }
    }
}
