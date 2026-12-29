package ru.qmods.anixq.tv.data

import java.text.Normalizer
import java.util.Locale

/** Small deterministic UI-label glossary, not a local model. Exact standalone choices only. */
object FrameMenuTranslation {
    private val languages = setOf("ja", "zh", "ko")
    private val eastern = "[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}]"
    private val invisible = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u206F\\uFEFF]")
    private val common = mapOf("yes" to "Да", "no" to "Нет", "ok" to "ОК", "cancel" to "Отмена", "confirm" to "Подтвердить")
    private val choices = mapOf(
        "ja" to mapOf("はい" to "Да", "いいえ" to "Нет", "キャンセル" to "Отмена", "確認" to "Подтвердить"),
        "zh" to mapOf("是" to "Да", "否" to "Нет", "取消" to "Отмена", "确定" to "Подтвердить", "確認" to "Подтвердить", "确认" to "Подтвердить"),
        "ko" to mapOf("예" to "Да", "네" to "Да", "아니요" to "Нет", "취소" to "Отмена", "확인" to "Подтвердить"),
    )

    /** Complete standalone labels, or a block consisting exclusively of labels separated by line breaks. */
    fun translate(text: String, source: String): String? {
        val language = source.trim().lowercase(Locale.ROOT).substringBefore('-').takeIf { it in languages } ?: return null
        if (text.length > 200) return null
        val lines = Normalizer.normalize(text, Normalizer.Form.NFKC).replace(invisible, "")
            .split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty() || lines.size > 6) return null
        val mapped = lines.map { line ->
            // OCR may insert spaces between Japanese/Chinese glyphs; never remove Latin word spaces.
            val token = line.replace(Regex("(?<=$eastern)\\s+(?=$eastern)"), "").lowercase(Locale.ROOT)
            val clean = token.removeSuffix("。").removeSuffix(".")
            choices[language]?.get(clean) ?: common[clean] ?: return null
        }
        return mapped.joinToString("\n")
    }
}
