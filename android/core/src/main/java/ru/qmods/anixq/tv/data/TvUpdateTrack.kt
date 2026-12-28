package ru.qmods.anixq.tv.data

/** Stable is the default. Beta may also receive a newer stable build. */
enum class TvUpdateTrack {
    STABLE, BETA;

    companion object {
        fun fromPreference(value: String?): TvUpdateTrack = entries.firstOrNull { it.name == value } ?: STABLE
    }
}

internal fun selectTvRelease(track: TvUpdateTrack, stable: Release?, beta: Release?): Release? =
    when (track) {
        TvUpdateTrack.STABLE -> stable
        TvUpdateTrack.BETA -> if (beta != null && (stable == null || beta.code > stable.code)) beta else stable
    }

/** A channel must never advertise an APK from a different feed or arbitrary URL. */
internal fun isTvReleaseUrl(release: Release, feed: String): Boolean {
    if (release.code <= 0 || !release.name.matches(Regex("\\d+\\.\\d+\\.\\d+"))) return false
    if (feed != "tv" && feed != "tv-beta") return false
    val prefix = if (feed == "tv-beta") "tv-beta-v" else "tv-v"
    return release.apk == "https://github.com/qmurzik/AnixQ/releases/download/$prefix${release.name}/AnixQ-TV.apk"
}
