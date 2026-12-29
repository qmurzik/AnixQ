package ru.qmods.anixq.tv.data.ocr

enum class OcrScript(val languageTag: String) {
    JAPANESE("ja"), CHINESE("zh"), KOREAN("ko"), LATIN("en");
    internal fun accepts(char: Char): Boolean = when (this) {
        JAPANESE -> char in '\u3040'..'\u30ff' || char in '\uff66'..'\uff9f' || isHan(char)
        CHINESE -> isHan(char)
        KOREAN -> char in '\u1100'..'\u11ff' || char in '\u3130'..'\u318f' || char in '\uac00'..'\ud7af'
        LATIN -> char in 'a'..'z' || char in 'A'..'Z' || char in '\u00c0'..'\u024f'
    }
    private fun isHan(c: Char) = c in '\u3400'..'\u9fff' || c in '\uf900'..'\ufaff'
}

/** Coordinates in [0,1] relative to the captured video frame. */
data class OcrText(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    companion object {
        internal fun fromPixels(text: String, left: Int, top: Int, right: Int, bottom: Int,
                                width: Int, height: Int, script: OcrScript): OcrText? {
            if (width <= 0 || height <= 0) return null
            val normalized = clean(text, script)
            if (normalized.isEmpty() || normalized.length > 500 || !normalized.any { script.accepts(it) }) return null
            val l = left.coerceIn(0, width)
            val t = top.coerceIn(0, height)
            val r = right.coerceIn(0, width)
            val b = bottom.coerceIn(0, height)
            // Filter zero-area or sub-glyph detections.
            if (r - l < 4 || b - t < 4) return null
            return OcrText(normalized, l.toFloat() / width, t.toFloat() / height,
                r.toFloat() / width, b.toFloat() / height)
        }

        internal fun clean(raw: String, script: OcrScript): String {
            val value = raw.replace('\u3000', ' ').filterNot { it.isISOControl() && it != '\n' && it != '\t' }
                .replace(Regex("[\\t ]+"), " ").trim()
            if (script != OcrScript.JAPANESE && script != OcrScript.CHINESE) return value
            // Game UI often spaces every ideograph; remove artificial spaces only where both neighbours
            // are CJK, preserving spaces in mixed alphanumeric text.
            return buildString(value.length) {
                value.forEachIndexed { index, c ->
                    if (c != ' ' || index == 0 || index == value.lastIndex ||
                        !script.accepts(value[index - 1]) || !script.accepts(value[index + 1])) append(c)
                }
            }
        }
    }
}
