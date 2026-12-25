package ru.qmods.anixq.mobile.ui

/** Horizontal movement is relative to the last preview; entering precision mode never jumps. */
internal fun cinemaSeekStep(previousSeconds: Double, deltaPx: Float, widthPx: Float, durationSeconds: Double, fine: Boolean): Double {
    if (durationSeconds <= 0.0 || !durationSeconds.isFinite()) return 0.0
    val previous = previousSeconds.takeIf(Double::isFinite)?.coerceIn(0.0, durationSeconds) ?: 0.0
    if (!deltaPx.isFinite() || !widthPx.isFinite() || widthPx <= 0f) return previous
    val distance = deltaPx.toDouble() / widthPx * durationSeconds * if (fine) 0.18 else 1.0
    return (previous + distance).coerceIn(0.0, durationSeconds)
}
