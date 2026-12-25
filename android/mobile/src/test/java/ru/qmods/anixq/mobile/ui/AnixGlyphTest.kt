package ru.qmods.anixq.mobile.ui

import androidx.compose.ui.graphics.vector.PathParser
import org.junit.Assert.*
import org.junit.Test
import ru.qmods.anixq.mobile.ui.icons.glyph

class AnixGlyphTest {
    @Test fun allMobileGlyphsHaveValidPathDataInBothEditions() {
        val names = listOf(
            "AccountCircle", "AccountTree", "Add", "ArrowBack", "ArrowForward", "AutoAwesome", "Backup",
            "BarChart", "Bedtime", "Block", "Bluetooth", "Bolt", "Bookmark", "BookmarkBorder",
            "Bookmarks", "Brightness6", "BugReport", "CalendarMonth", "Call", "CameraAlt", "Cancel",
            "Casino", "ChatBubbleOutline", "Check", "CheckCircle", "ChevronRight", "Close", "ClosedCaption",
            "CloudSync", "CollectionsBookmark", "Comment", "ConfirmationNumber", "Delete", "DeleteOutline", "Download",
            "DownloadDone", "Edit", "EmojiEvents", "Equalizer", "ErrorOutline", "Explore", "FastForward",
            "Favorite", "FilterList", "Fingerprint", "Forward10", "Fullscreen", "FullscreenExit", "GraphicEq",
            "GridView", "Group", "Groups", "Headphones", "HighQuality", "History", "HourglassBottom",
            "ImageSearch", "Info", "KeyboardArrowDown", "KeyboardArrowLeft", "KeyboardArrowRight", "KeyboardArrowUp", "Language",
            "Layers", "List", "LocalFireDepartment", "Lock", "LockOpen", "Logout", "Mic",
            "MoreHoriz", "MoreVert", "Movie", "NetworkCheck", "NewReleases", "NightsStay", "Pause",
            "PauseCircle", "PersonAdd", "PersonSearch", "PhoneAndroid", "PictureInPictureAlt", "PlayArrow", "PlayCircle",
            "Public", "QrCodeScanner", "RecordVoiceOver", "Refresh", "Remove", "Replay", "Replay10",
            "Restore", "Save", "Schedule", "Search", "SearchOff", "Send", "Sensors",
            "Settings", "SettingsRemote", "Share", "SkipNext", "SkipPrevious", "Sort", "Speed",
            "Star", "StarBorder", "Stop", "Subscriptions", "Subtitles", "SwapHoriz", "SwapVert",
            "Swipe", "SwipeVertical", "SystemUpdate", "TextFields", "Theaters", "ThumbUp", "Tune",
            "Tv", "Upload", "VideoLibrary", "ViewAgenda", "ViewList", "Visibility", "VisibilityOff",
            "VolumeDown", "VolumeUp", "Wifi", "WifiOff", "WorkspacePremium", "ZoomOutMap",
        )
        for (name in names) {
            for (orbit in listOf(false, true)) {
                val icon = requireNotNull(glyph(name, orbit)) { "Missing AnixQ glyph: $name" }
                assertTrue(name, icon.lines.isNotBlank() || icon.solid.isNotBlank())
                listOf(icon.lines, icon.solid).filter { it.isNotBlank() }.forEach { data ->
                    assertTrue(name, PathParser().parsePathString(data).toNodes().isNotEmpty())
                }
            }
        }
    }
}
