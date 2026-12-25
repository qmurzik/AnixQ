package ru.qmods.anixq.mobile.ui

/** Wire names are stable IDs, not ordinals or localized labels. */
internal enum class DockAction(val label: String) {
    EPISODES("Серии"), VOICE("Озвучка"), NEXT("Следующая серия"), PREVIOUS("Предыдущая серия"),
    BACK_10("Назад на 10 секунд"), FORWARD_10("Вперёд на 10 секунд"),
    QUALITY("Качество"), SUBTITLES("Субтитры"), SPEED("Скорость"), SLEEP("Таймер сна"),
    SCALE("Масштаб видео"), LOCK("Блокировка"), PIP("Картинка в картинке"), TV("На телевизор"),
    ROOM("Смотреть вместе"), SOURCE("Источник"), BALANCER("Балансер"), AV("Картинка и звук"),
}

internal data class PlayerDockSpec(val slots: List<DockAction>, val leading: Boolean = false) {
    fun add(action: DockAction) = if (slots.size >= MAX || action in slots) this else copy(slots = slots + action)
    fun remove(action: DockAction) = copy(slots = slots - action)
    fun move(action: DockAction, by: Int): PlayerDockSpec {
        val from = slots.indexOf(action)
        if (from < 0 || by !in listOf(-1, 1) || from + by !in slots.indices) return this
        val new = slots.toMutableList()
        new.add(from + by, new.removeAt(from))
        return copy(slots = new)
    }
    fun encode() = "1|${if (leading) 1 else 0}|${slots.distinct().take(MAX).joinToString(",") { it.name }}"

    companion object {
        const val MAX = 5
        fun defaults(orbit: Boolean) = PlayerDockSpec(if (orbit) listOf(DockAction.EPISODES, DockAction.VOICE)
            else listOf(DockAction.EPISODES, DockAction.VOICE, DockAction.NEXT))
        fun decode(raw: String?, orbit: Boolean): PlayerDockSpec {
            val bits = raw?.split('|') ?: return defaults(orbit)
            if (bits.size != 3 || bits[0] != "1" || bits[1] !in listOf("0","1")) return defaults(orbit)
            val parsed = bits[2].split(',').mapNotNull { name -> DockAction.entries.find { it.name == name } }
                .distinct().take(MAX)
            // Empty is an intentional minimal player; a wholly unrecognised payload is not.
            if (bits[2].isNotEmpty() && parsed.isEmpty()) return defaults(orbit)
            return PlayerDockSpec(parsed, bits[1] == "1")
        }
        /** Keep a seek lane >=80 dp, fullscreen/play 48 dp each and reserve both clock widths.
         * A stale action which isn't available for the stream doesn't squander a visible slot. */
        fun inlineCount(width: Int, bothClocks: Boolean) =
            ((width - 96 - 80 - (if (bothClocks) 122 else 60) - 28) / 48).coerceIn(0, MAX)
        /** Keep the pod out of the seek row; the title row reserves a separate edge column. */
        fun sideCount(height: Int) = ((height - 54) / 48 - 1).coerceIn(0, MAX)
    }
}
