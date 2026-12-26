package ru.qmods.anixq.mobile.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Keep the video edge-to-edge, but put the actual touch targets inside an inset
 * region even while Android's navigation bars are hidden. The first swipe from
 * an edge must reveal system bars, not start a seek or change volume.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Modifier.fullscreenPlayerInputPadding(): Modifier = windowInsetsPadding(
    WindowInsets.safeContent
        .union(WindowInsets.systemBarsIgnoringVisibility)
        .union(WindowInsets(left = 28.dp, top = 28.dp, right = 28.dp, bottom = 48.dp))
)
