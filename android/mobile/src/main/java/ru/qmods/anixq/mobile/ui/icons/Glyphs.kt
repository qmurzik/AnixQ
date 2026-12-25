package ru.qmods.anixq.mobile.ui.icons

/**
 * Original AnixQ line drawings, on an optical 24-unit grid. The visual vocabulary is the same
 * from browsing to remotes: split-corner frames for Lumen, soft continuous frames for Orbit.
 * All paths are static, parsed only on first use; these do not depend on an icon font.
 */
internal data class Glyph(val lines: String = "", val solid: String = "")
private fun circle(x: Double = 12.0, y: Double = 12.0, r: Double = 8.5): String =
    "M ${x-r} $y a $r $r 0 1 0 ${2*r} 0 a $r $r 0 1 0 ${-2*r} 0 Z "
private fun points(vararg coords: Pair<Int,Int>) =
    coords.joinToString(" ") { (x,y) -> circle(x.toDouble(), y.toDouble(), 1.05) }

internal fun glyph(n: String, orbit: Boolean): Glyph? {
    fun l(s: String) = Glyph(lines = s)
    fun f(s: String) = Glyph(solid = s)
    fun frame(x: Int, y: Int, right: Int, bottom: Int): String {
        // Clamp radii on compact strokes and miniatures, e.g. the three-unit pause bars.
        val r = minOf(3.0, (right - x) / 2.0, (bottom - y) / 2.0)
        val c = minOf(1.6, r)
        val cut = minOf(3.6, r * 1.5, minOf(right-x, bottom-y) / 2.0)
        return if (orbit)
            "M ${x+r} $y H ${right-r} Q $right $y $right ${y+r} V ${bottom-r} Q $right $bottom ${right-r} $bottom H ${x+r} Q $x $bottom $x ${bottom-r} V ${y+r} Q $x $y ${x+r} $y Z "
        else "M $x ${y+c} L ${x+c} $y H ${right-cut} L $right ${y+cut} V ${bottom-c} L ${right-c} $bottom H ${x+c} L $x ${bottom-c} Z "
    }
    val play = if (orbit) "M9 6.8 Q9 5.5 10.3 6.3 L18 11 Q19.6 12 18 13 L10.3 17.7 Q9 18.5 9 17.2 Z "
        else "M8.5 5.5 L18.5 11.4 V12.6 L8.5 18.5 Z "
    val tinyPlay = "M10 8.3 L15.7 12 L10 15.7 Z "
    val face = circle(12.0,9.0,2.5) + "M6.5 17.5 Q7.4 13.6 12 13.6 Q16.6 13.6 17.5 17.5 "
    val screen = frame(3,4,21,17) + "M9 20 H15 "
    val bookmark = if (orbit) "M8 3.4 H16 Q18 3.4 18 5.4 V20 L12 16.3 L6 20 V5.4 Q6 3.4 8 3.4 Z "
        else "M6 4 H15 L18 7 V20 L12 16.2 L6 20 Z "
    val star = "M12 3.3 L14.5 8.9 L20.7 9.5 L16 13.7 L17.2 19.9 L12 16.7 L6.8 19.9 L8 13.7 L3.3 9.5 L9.5 8.9 Z "
    val eye = "M2.3 12 Q6.5 6 12 6 Q17.5 6 21.7 12 Q17.5 18 12 18 Q6.5 18 2.3 12 Z "
    val seekR = "M11 3 L16 5.6 L11 8 M15 5.6 C18.5 6.3 20 9 20 12.2 C20 16.9 16.6 20 12 20 C7.6 20 4.4 17.2 4 13.6 "
    val seekL = "M13 3 L8 5.6 L13 8 M9 5.6 C5.5 6.3 4 9 4 12.2 C4 16.9 7.4 20 12 20 C16.4 20 19.6 17.2 20 13.6 "
    val ten = "M8.5 11.8 L10 10.8 V15 M13.5 10.8 Q15.2 10.8 15.2 12.9 Q15.2 15 13.5 15 Q12 15 12 12.9 Q12 10.8 13.5 10.8 Z "
    val speaker = "M3.8 10 H7 L11.5 6.1 V17.9 L7 14 H3.8 Z "
    val left = if (orbit) "M14.3 6.4 L9 11.4 Q8.3 12 9 12.6 L14.3 17.6" else "M14.8 6 L9.2 11.6 V12.4 L14.8 18"
    val right = if (orbit) "M9.7 6.4 L15 11.4 Q15.7 12 15 12.6 L9.7 17.6" else "M9.2 6 L14.8 11.6 V12.4 L9.2 18"
    val tray = "M4 15.5 V19.5 H20 V15.5 "
    val volumeWaves = "M15 8.4 Q18.2 12 15 15.6 "
    val wifi = "M3 8.3 Q12 0.9 21 8.3 M6.2 11.8 Q12 6.8 17.8 11.8 M9.2 15.3 Q12 12.8 14.8 15.3 "
    val dial = "M3.3 16.9 A9 9 0 1 1 20.7 16.9 L18.5 18.5 H5.5 Z M6.2 13.5 L7.4 13 M8.9 8.6 L9.5 9.7 M15.1 8.6 L14.5 9.7 "
    val pause = if (orbit) frame(6,5,9,19) + frame(15,5,18,19)
        else "M6 5 H9 V18 L8 19 H6 Z M15 6 L16 5 H18 V19 H15 Z"
    val trash = "M4.7 6.5 H19.3 M9 6.3 L10 3.8 H14 L15 6.3 M7 7.5 L7.8 18.9 Q8 20 9.3 20 H14.7 Q16 20 16.2 18.9 L17 7.5 M10.1 10 V16.7 M13.9 10 V16.7"
    val clock = circle() + "M12 6.4 V12.2 L15.8 14.4"
    val cc = frame(2,5,22,19)
    val cursorPlus = "M17.5 11.5 V18.5 M14 15 H21"
    val lens = circle(9.8,9.8,5.9) + "M14.3 14.3 L20.3 20.3 "
    val chevrons = "M3.8 5.4 L12.5 12 L3.8 18.6 Z M12 6 L20.4 12 L12 18 Z"
    val lockBox = frame(5,10,19,21) + "M12 14 V17 "
    val group = circle(9.7,8.0,3.0) + "M3.4 19 C3.7 15.5 6.2 13.2 9.7 13.2 C13.2 13.2 15.7 15.5 16 19 M16 6 Q20.5 7.7 17.1 11 M17.6 13.7 Q20.5 14.4 21 17.9 "
    val transfer = "M4 8 H19 M15.3 4.4 L19.3 8 L15.3 11.6 M20 16 H5 M8.7 12.4 L4.7 16 L8.7 19.6 "
    val bubble = if (orbit) "M6 4.5 H18 Q21 4.5 21 7.5 V14.5 Q21 17.5 18 17.5 H10 L5 20 V17.3 Q3 17 3 14.5 V7.5 Q3 4.5 6 4.5 Z "
        else "M3 6.5 L5 4.5 H18 L21 7.5 V15.5 L19 17.5 H10 L5 20 V17.5 H3 Z "
    val spark = "M10 5 Q10.9 10.3 16 11.5 Q10.9 12.7 10 18 Q9.1 12.7 4 11.5 Q9.1 10.3 10 5 Z "
    return when (n) {
        // App sections and artwork
        "List" -> Glyph("M9 6 H20 M9 12 H20 M9 18 H20", points(5 to 6, 5 to 12, 5 to 18))
        "KeyboardArrowUp" -> l("M6 15 L12 9 L18 15")
        "Layers" -> l("M3 8 L12 3 L21 8 L12 13 Z M4 12 L12 16 L20 12 M4 16 L12 20 L20 16")
        "Save" -> l(frame(4,3,20,21) + "M8 3 V10 H16 V3 M8 21 V15 H16 V21")

        "ConfirmationNumber" -> l("M3.5 7.2 H20.5 V10.0 Q17.4 10.2 17.4 12 Q17.4 13.8 20.5 14 V16.8 H3.5 V14 Q6.6 13.8 6.6 12 Q6.6 10.2 3.5 10 Z M12 8.5 V10 M12 12 V13 M12 15 V16")
        "Explore" -> l(circle(12.0,12.0,8.6) + "M15.8 7.8 L13.5 13.5 L7.8 15.8 L10.5 10.5 Z M10.5 10.5 L13.5 13.5")
        "Public" -> Glyph("M15.7 5.1 A7.4 7.4 0 1 0 19.0 11.9 M2.2 16.8 C6 10.4 16.6 6 21.0 7.8 C24 11 15.5 18.8 7.3 20.1 C4.3 20.8 2.0 19.8 2.2 16.8", circle(19.0,4.8,1.45))

        "Subscriptions" -> Glyph(frame(3,8,21,21) + "M5.5 5 H18.5 M8 2.4 H16", "M10 11.4 L15.8 14.5 L10 17.6 Z")
        "GridView" -> l(frame(3,3,11,11) + frame(14,3,21,9) + frame(3,14,10,21) + frame(13,12,21,21))
        "VideoLibrary" -> Glyph(frame(6,4,21,17) + "M3 8 V18.5 L5 20.5 H17", "M12 7.8 L16.2 10.5 L12 13.2 Z")
        "Search" -> l(lens)
        "Star" -> f(star)
        "StarBorder" -> l(star)
        "Movie" -> l(frame(3,6,21,20) + "M3 10.6 H21 M6 6.3 L9 10.5 M11 6.3 L14 10.5 M16 6.3 L19 10.5")
        "Tv" -> l(screen)
        "History" -> l("M3.2 8.5 V13 H7.6 M3.8 12.1 A8.3 8.3 0 1 1 6.1 18 M12 7 V12.2 L15.5 14.4")
        "CollectionsBookmark" -> l(frame(5,5,21,19) + "M2.6 9.5 V19 Q2.6 21.5 5 21.5 H16 M13 5 V12 L15.6 10.3 L18.1 12 V5")
        "Bookmarks" -> l("M3.5 6 V20.5 L5.6 19.2 M7 3.5 H16.1 L19.5 6.9 V19.8 L13.2 16.2 L7 19.8 Z")
        "Bookmark" -> f(bookmark)
        "BookmarkBorder" -> l(bookmark)
        "ViewList" -> l(frame(3,5,21,11) + frame(3,14,21,20) + "M8.5 6 V10 M8.5 15 V19")
        "ViewAgenda" -> l(frame(3,3,21,12) + frame(3,15,21,21) + "M6 8 H12")
        "Theaters" -> l(frame(3,3,21,21) + "M7 3.8 V20.2 M17 3.8 V20.2 M4 8 H7 M4 15 H7 M17 8 H20 M17 15 H20")
        // Transport and player
        "PlayArrow" -> f(play)
        "PlayCircle" -> Glyph(circle(), tinyPlay)
        "Pause" -> f(pause)
        "PauseCircle" -> Glyph(circle(), "M9.3 8 H11 V16 H9.3 Z M13 8 H14.7 V16 H13 Z")
        "Stop" -> f(frame(5,5,19,19))
        "Replay" -> l(seekL)
        "Replay10" -> l(seekL + ten)
        "Forward10" -> l(seekR + ten)
        "FastForward" -> l(chevrons)
        "SkipNext" -> Glyph("M18.5 5.5 V18.5", "M5.9 5.7 L15.2 12 L5.9 18.3 Z")
        "SkipPrevious" -> Glyph("M5.5 5.5 V18.5", "M18.1 5.7 L8.8 12 L18.1 18.3 Z")
        "VolumeDown" -> l(speaker + volumeWaves)
        "VolumeUp" -> l(speaker + volumeWaves + "M18 5.8 Q23.1 12 18 18.2")
        "Headphones" -> l("M3.6 14 V11.5 C3.6 .9 20.4 .9 20.4 11.5 V14 " + frame(3,12,7,19) + frame(17,12,21,19))
        "HighQuality" -> l(cc + "M6 9 V15 M9.5 9 V15 M6 12 H9.5 M13 10 Q13 9 14 9 H16 Q17.5 9 17.5 10.5 V13.6 Q17.5 14.8 16.2 14.8 H14.5 Q13 14.8 13 13.6 Z M15.4 13 L18 15.8")
        "Subtitles" -> l(cc + "M5.8 11 H9.4 M12.3 11 H18.2 M5.8 14.5 H13.4 M16 14.5 H18.2")
        "ClosedCaption" -> l(cc + "M10.2 10.3 Q6.7 8.6 6.7 12 Q6.7 15.4 10.2 13.7 M17.5 10.3 Q14 8.6 14 12 Q14 15.4 17.5 13.7")
        "Fullscreen" -> l("M4 9 V4 H9 M15 4 H20 V9 M20 15 V20 H15 M9 20 H4 V15")
        "FullscreenExit" -> l("M3.8 9 H9 V3.8 M15 3.8 V9 H20.2 M20.2 15 H15 V20.2 M9 20.2 V15 H3.8")
        "ZoomOutMap" -> l("M3.7 8.6 V3.7 H8.6 M3.7 3.7 L9.2 9.2 M15.4 3.7 H20.3 V8.6 M20.3 3.7 L14.8 9.2 M20.3 15.4 V20.3 H15.4 M20.3 20.3 L14.8 14.8 M8.6 20.3 H3.7 V15.4 M3.7 20.3 L9.2 14.8")
        "PictureInPictureAlt" -> Glyph(frame(2,4,22,20), frame(11,11,19,17))
        "Speed" -> l(dial + "M11 14.8 L17.4 9.2")
        "GraphicEq" -> l("M3.5 10 V14 M7.7 6 V18 M12 9 V15 M16.3 3.8 V20.2 M20.5 9 V15")
        "Equalizer" -> l("M5 18 V10 M10 18 V4.5 M15 18 V13 M20 18 V7.3")
        "TextFields" -> l("M2.8 6 H14.2 M8.5 6 V19 M5.5 19 H11.5 M14 11 H21 M17.5 11 V19")
        "Brightness6" -> Glyph(circle(12.0,12.0,5.1) + "M12 2 V4 M12 20 V22 M2 12 H4 M20 12 H22 M5 5 L6.3 6.3 M19 5 L17.7 6.3 M5 19 L6.3 17.7 M19 19 L17.7 17.7", "M12 7 A5 5 0 0 1 12 17 Z")
        "Bedtime" -> l("M17.3 15.8 C11 16.4 7.3 10.5 9.9 5 C4.2 6.6 2.7 13.7 6.1 17.9 C9.4 22.1 16.8 21.7 19.6 15.2 Q18.4 15.8 17.3 15.8 Z")
        "NightsStay" -> l("M16.2 16 C10.5 16.3 7.4 11.1 9.5 5.6 C4.4 7.5 3.4 13.4 6.5 17.3 C9.4 21 15.4 20.5 18 16 Z M16 3.7 L16.6 5.5 L18.5 6.1 L16.6 6.7 L16 8.5 L15.4 6.7 L13.5 6.1 L15.4 5.5 Z")
        "Tune" -> l("M3 7.5 H7 M11.5 7.5 H21 M3 16.5 H13 M17.5 16.5 H21 " + circle(9.2,7.5,2.2) + circle(15.2,16.5,2.2))
        "Lock" -> l(lockBox + "M8.2 10 V7.1 Q8.2 3 12 3 Q15.8 3 15.8 7.1 V10")
        "LockOpen" -> l(lockBox + "M8.2 10 V7.1 Q8.2 3 12 3 Q15.3 3 15.8 6.1")
        // Pairing, casting, calls and remotes
        "SettingsRemote" -> Glyph(frame(6,2,18,22) + circle(12.0,8.5,3.1) + "M9 16 H15", points(10 to 19, 14 to 19))
        "PhoneAndroid" -> l(frame(6,2,18,22) + "M10 4.7 H14 M10.6 18.9 H13.4")
        "QrCodeScanner" -> l("M3 8 V3 H8 M16 3 H21 V8 M21 16 V21 H16 M8 21 H3 V16 M7 7 H10.2 V10.2 H7 Z M14 7 H17 V10 H14 Z M7 14 H10 V17 H7 Z M14 13.7 V16 H16.9 V17.5 M17.5 13.7 V14")
        "Sensors" -> Glyph("M7 7.4 Q2 12 7 16.6 M17 7.4 Q22 12 17 16.6 M9.5 9.7 Q7 12 9.5 14.3 M14.5 9.7 Q17 12 14.5 14.3", circle(12.0,12.0,1.15))
        "Bluetooth" -> l("M6 6.8 L16.9 16.9 L11.2 21 V3 L16.9 7.1 L6 17.2")
        "Wifi" -> Glyph(wifi,circle(12.0,18.3,1.15))
        "WifiOff" -> Glyph("M3.4 8.6 Q5.2 7.1 7.2 6.2 M11.5 5 Q17 4.7 21 8.3 M6.2 11.8 Q8.8 9.6 11 9.4 M15 9.9 Q16.7 10.5 17.8 11.8 M9.2 15.3 Q12 12.8 14.8 15.3 M3 3 L21 21", circle(12.0,18.3,1.15))
        "NetworkCheck" -> l("M2.8 8.2 Q11.3 1.7 20.8 7.5 M6 11.5 Q10.6 7.9 15.8 9.6 M9 15 Q11 13 13.3 13.6 M13.5 17 L15.7 19.1 L21 13.6")
        "Swipe" -> l("M2.5 6.2 Q9 2.7 16 5 M12.7 2.7 L16.6 5 L13.4 8 M5.6 13.4 Q6.3 12.7 7.4 13.5 L10.5 15.7 V8.5 C10.5 6.7 13.4 6.7 13.4 8.5 V12.4 L16.6 12.7 Q19.2 13 19.2 15.1 L18.3 20.5 H10 L5.6 15 Q4.9 14.1 5.6 13.4 Z")
        "SwipeVertical" -> l("M4.8 4 V19 M2.8 6 L4.8 3.8 L6.8 6 M2.8 17 L4.8 19.2 L6.8 17 M9 13.6 L12 16 V8.6 C12 6.7 15 6.7 15 8.6 V12.5 L18.4 13 Q20.5 13.3 20.3 15.5 L19.5 20.6 H12.5 L8.4 15.2 Q7.7 13.7 9 13.6 Z")
        "Call" -> l("M4.3 4.2 L8.3 3.7 L10.2 8.2 L8 10.5 Q10 14.1 13.6 16 L15.9 13.9 L20.2 15.6 L19.8 19.8 Q19.6 21.2 17.5 20.7 C10.7 19.3 4.8 13.5 3.5 6.4 Q3.3 4.8 4.3 4.2 Z")
        "Mic" -> l(frame(9,3,15,14) + "M5.5 11.4 A6.5 6.5 0 0 0 18.5 11.4 M12 18 V21 M9.4 21 H14.6")
        "RecordVoiceOver" -> l(circle(8.2,8.6,3.1) + "M2.7 19 Q3.5 14 8.2 14 Q12.5 14 13.7 18.7 M15 8.1 Q18.4 11 15 13.9 M17.8 5.8 Q23.5 11 17.8 16.2")
        // Social, menus and utilities
        "Check" -> l("M4.3 12.2 L9.4 17.1 L19.7 6.9")
        "CheckCircle" -> l(circle() + "M7.7 12.2 L10.6 15 L16.4 9.2")
        "Add" -> l("M12 5.1 V18.9 M5.1 12 H18.9")
        "Remove" -> l("M5.1 12 H18.9")
        "Close" -> l("M5.8 5.8 L18.2 18.2 M18.2 5.8 L5.8 18.2")
        "Cancel" -> l(circle() + "M8.5 8.5 L15.5 15.5 M15.5 8.5 L8.5 15.5")
        "ArrowBack" -> l("M20 12 H4.4 M10.9 5.5 L4.4 12 L10.9 18.5")
        "ArrowForward" -> l("M4 12 H19.6 M13.1 5.5 L19.6 12 L13.1 18.5")
        "KeyboardArrowLeft" -> l(left)
        "ChevronRight", "KeyboardArrowRight" -> l(right)
        "KeyboardArrowDown" -> l("M5.8 9 L11.35 14.4 Q12 15 12.65 14.4 L18.2 9")
        "MoreHoriz" -> f(points(5 to 12, 12 to 12, 19 to 12))
        "MoreVert" -> f(points(12 to 5, 12 to 12, 12 to 19))
        "Download" -> l(tray + "M12 3.3 V14.7 M7.8 10.6 L12 14.9 L16.2 10.6")
        "DownloadDone" -> l(tray + "M6.4 9.8 L10.3 13.6 L17.8 6.2")
        "Upload" -> l(tray + "M12 15 V3.5 M7.8 7.8 L12 3.5 L16.2 7.8")
        "Delete", "DeleteOutline" -> l(trash)
        "Edit" -> l("M4 19.9 L5 15 L15.8 4.2 Q16.9 3.2 18 4.2 L19.8 6 Q20.8 7.1 19.8 8.2 L9 19 L4 19.9 Z M13.8 6.2 L17.8 10.2 M12 20 H20.3")
        "Share" -> l(circle(6.4,12.0,2.5) + circle(17.3,5.5,2.5) + circle(17.3,18.5,2.5) + "M8.6 10.7 L15.1 6.8 M8.6 13.3 L15.1 17.2")
        "Send" -> l("M3 4.3 L21.2 11.6 V12.4 L3 19.7 L5.4 13.7 L13.9 12 L5.4 10.3 Z")
        "ChatBubbleOutline" -> l(bubble)
        "Comment" -> l(bubble + "M7 9 H17 M7 13 H13.5")
        "ThumbUp" -> l("M3.3 10.7 H6.8 V19.5 H3.3 Z M9 10.6 L12.4 6 Q12.9 5.1 12.5 3.7 Q15.8 2.8 15.6 6.5 L15 9 H18.8 Q21.2 9 20.6 11.6 L19.2 17.5 Q18.7 19.6 16.8 19.6 H9 Z")
        "PersonAdd" -> l(circle(8.5,7.7,3.1) + "M2.6 19 Q3.1 13.4 8.5 13.4 Q11.2 13.4 12.5 14.5 " + cursorPlus)
        "AccountCircle" -> l(circle() + face)
        "Group", "Groups" -> l(group)
        "PersonSearch" -> l(circle(8.2,7.5,3.0) + "M2.8 19.1 Q3.4 13.1 8.3 13.1 Q9.9 13.1 11 13.5 " + circle(15.8,14.2,3.1) + "M18.1 16.5 L21.3 19.7")
        "Language" -> l(circle() + "M3.8 12 H20.2 M12 3.7 C7.3 7.4 7.3 16.6 12 20.3 C16.7 16.6 16.7 7.4 12 3.7 Z")
        "Logout" -> l("M11.8 4 H5.7 Q4 4 4 6 V18 Q4 20 5.7 20 H11.8 M10.5 12 H20.4 M16.6 8.2 L20.4 12 L16.6 15.8")
        "Refresh" -> l("M19.8 5.5 V10.2 H15.2 M4.2 18.5 V13.8 H8.8 M19.3 9.4 C16.8 2.7 7.4 2.7 4.8 9 M4.7 14.6 C7.2 21.3 16.6 21.3 19.2 15")
        "Restore" -> l("M4.3 5.8 V10.8 H9.3 M4.8 9.9 A7.7 7.7 0 1 1 5.5 16.5 M12.5 7.8 V12.2 L15.5 14")
        "Backup" -> l("M6.8 18.4 C1.8 18 2.1 10.9 6.9 10.4 C7.7 3.3 17.1 3.1 18.3 10.4 C22.8 11.7 21.7 18 17.6 18.4 M12 19.4 V11 M9.2 13.8 L12 11 L14.8 13.8")
        "CloudSync" -> l("M6.4 17.4 C1.8 16.9 2.1 10.6 6.8 10.2 C7.8 3.2 17.1 3.3 18.4 10.1 Q21.4 10.9 21 14 M8.6 15.4 Q11.5 11.3 15 14.5 L16.3 15.7 M16.3 13.1 V15.7 H13.7 M17 18.2 Q14.1 22.3 10.6 19.1 L9.3 17.9 M9.3 20.5 V17.9 H11.9")
        "SwapHoriz" -> l(transfer)
        "SwapVert" -> l("M8 20 V4.7 M4.4 8.5 L8 4.7 L11.6 8.5 M16 4 V19.3 M12.4 15.5 L16 19.3 L19.6 15.5")
        "Sort" -> l("M3.4 5.5 H20.6 M3.4 12 H16.1 M3.4 18.5 H11.6")
        "FilterList" -> l("M3.4 6.3 H20.6 M6.9 12 H17.1 M10.4 17.7 H13.6")
        "Visibility" -> l(eye + circle(12.0,12.0,2.6))
        "VisibilityOff" -> l("M2.3 12 Q4.1 9.5 6.3 8 M10.8 6.1 Q17.1 5.1 21.7 12 Q20 14.5 17.6 16.1 M13.6 17.8 Q7.4 19 2.3 12 M9.5 11 A2.6 2.6 0 0 0 13 14.5 M3.4 3.4 L20.6 20.6")
        "SystemUpdate" -> l(frame(6,2,18,22) + "M12 6 V14 M9.4 11.6 L12 14.2 L14.6 11.6 M10.3 18.8 H13.7")
        "Info" -> Glyph(circle() + "M12 11.2 V16.7", circle(12.0,7.5,1.05))
        "ErrorOutline" -> Glyph(circle() + "M12 7 V12.8", circle(12.0,16.7,1.05))
        "BarChart" -> Glyph("M3.8 20.2 H21", frame(5,12,8,17) + frame(10,5,13,17) + frame(15,8,18,17))
        "CameraAlt" -> l("M4.4 7.5 H7.5 L9 4.5 H15 L16.5 7.5 H19.6 Q21 7.5 21 9 V18.2 Q21 19.8 19.4 19.8 H4.6 Q3 19.8 3 18.2 V9 Q3 7.5 4.4 7.5 Z " + circle(12.0,13.1,3.25))
        "ImageSearch" -> l("M11.8 19.2 H4.8 Q3 19.2 3 17.4 V5.4 Q3 3.7 4.8 3.7 H16.8 Q18.5 3.7 18.5 5.4 V8 M4 16 L8.1 11.6 L10.3 13.6 " + circle(15.8,14.0,4.0) + "M18.8 17 L21.5 19.8")
        "Casino" -> Glyph(frame(3,3,21,21), points(7 to 7, 17 to 7, 12 to 12, 7 to 17, 17 to 17))
        "SearchOff" -> l("M4 4 L20.4 20.4 M6.5 6.6 Q3.1 9.7 5.4 13 Q7.8 16.5 12.4 14.8 M10 3.9 C15 3.7 18 8.4 15.1 12.9")
        "Favorite" -> l("M12 20.2 C10.3 18.6 3.3 14.5 3.3 9.3 C3.3 4.3 9.1 3.1 12 7.8 C14.9 3.1 20.7 4.3 20.7 9.3 C20.7 14.5 13.7 18.6 12 20.2 Z")
        "Block" -> l(circle() + "M6.1 17.9 L17.9 6.1")
        "Fingerprint" -> l("M3.8 11.3 C4.6 1.4 19.7 1.5 20.2 11.5 M6.1 16.2 Q7.2 14.1 7.3 10.8 C7.8 5.2 16.2 5.4 16.8 11.1 Q17 15.1 14.9 19.2 M8.7 19 Q10.6 16 10.7 11.5 C10.8 9.6 13.5 9.6 13.5 11.6 Q13.6 16.8 11.2 20.7 M19.5 16.2 L18.3 19.1")
        "AccountTree" -> l(frame(2,8,8,15) + frame(15,3,21,9) + frame(15,15,21,21) + "M8 11.5 H11.5 M11.5 6 V18 M11.5 6 H15 M11.5 18 H15")
        "CalendarMonth" -> l(frame(3,5,21,20) + "M7 3.2 V7 M17 3.2 V7 M4 10 H20 M7.2 14 H9.2 M12.2 14 H14.2")
        "Schedule" -> l(clock)
        "HourglassBottom" -> l("M5.7 3.5 H18.3 M5.7 20.5 H18.3 M7.5 3.5 V6 C7.5 8.4 10 9.8 12 12 C14 14.2 16.5 15.6 16.5 18 V20.5 M16.5 3.5 V6 C16.5 8.4 14 9.8 12 12 C10 14.2 7.5 15.6 7.5 18 V20.5 M9 17.8 H15")
        "EmojiEvents" -> l("M7 4.5 H17 V9.1 C17 16.4 7 16.4 7 9.1 Z M7 6.5 H3.6 Q3.4 11.8 7.8 12.3 M17 6.5 H20.4 Q20.6 11.8 16.2 12.3 M12 14.7 V19 M8.4 20.1 H15.6")
        "Bolt" -> f("M13.6 2.5 L4.8 13.5 H10.7 L9.6 21.5 L19.5 9.7 H13.4 Z")
        "LocalFireDepartment" -> l("M12.8 2.9 C13.7 7.2 16.5 8.4 17.6 11.5 Q18.7 10.7 18.8 8.9 C23.2 14.9 18.7 21.4 12.4 21.4 C6 21.4 2.7 16.2 5 11 C5.9 13.1 7.4 13.4 7.9 13.5 C7.5 8.8 11.4 7.5 12.8 2.9 Z M12.6 14.1 Q11.9 17.1 10.2 18.3")
        "WorkspacePremium" -> l(circle(12.0,9.0,5.6) + "M8.8 14.1 L7.7 20.8 L12 18.4 L16.3 20.8 L15.2 14.1 M9.8 9 L11.4 10.6 L14.1 7.5")
        "AutoAwesome" -> Glyph(spark, "M17.9 2.7 Q18.4 5.4 21 6 Q18.4 6.6 17.9 9.3 Q17.4 6.6 14.8 6 Q17.4 5.4 17.9 2.7 Z " + circle(18.0,16.8,1.1))
        "NewReleases" -> Glyph("M12 2.8 L14.4 4.8 L17.4 4.7 L18.2 7.6 L20.8 9 L19.9 12 L20.8 15 L18.2 16.4 L17.4 19.3 L14.4 19.2 L12 21.2 L9.6 19.2 L6.6 19.3 L5.8 16.4 L3.2 15 L4.1 12 L3.2 9 L5.8 7.6 L6.6 4.7 L9.6 4.8 Z M12 7.8 V12.6", circle(12.0,16.1,.95))
        "BugReport" -> l(frame(7,7,17,19) + "M9 7 L7.5 4.4 M15 7 L16.5 4.4 M4 9.5 L7 10.8 M3.6 14 H7 M4.5 18 L7 16.4 M20 9.5 L17 10.8 M20.4 14 H17 M19.5 18 L17 16.4 M12 11 V15.3")
        "Settings" -> l("M10.5 3.5 H13.5 L14.2 6.2 L16.2 7.4 L18.8 6.7 L20.4 9.2 L18.5 11.2 V13 L20.4 15 L18.8 17.6 L16.1 16.8 L14.2 17.9 L13.5 20.6 H10.5 L9.8 17.9 L7.9 16.8 L5.2 17.6 L3.6 15 L5.5 13 V11.2 L3.6 9.2 L5.2 6.7 L7.8 7.4 L9.8 6.2 Z " + circle(12.0,12.0,3.0))
        else -> null
    }
}
