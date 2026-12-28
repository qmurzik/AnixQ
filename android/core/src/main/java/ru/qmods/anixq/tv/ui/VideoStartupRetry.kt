package ru.qmods.anixq.tv.ui

/** Bound recovery: a ready player that starts without a frame is retried once before source fallback. */
internal class VideoStartupRetry {
    private var tried = false
    fun reset() { tried = false }
    fun take(manual: Boolean, ready: Boolean, playRequested: Boolean, firstFrame: Boolean): Boolean {
        if (!manual && (tried || !ready || !playRequested || firstFrame)) return false
        tried = true
        return true
    }
}
