package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import com.example.filters.ALL_FACE_FILTERS
import com.example.filters.ALL_VOICE_FILTERS
import com.example.filters.FaceFilterCategory
import com.example.filters.FaceFilterId
import com.example.filters.VoiceFilterCategory
import com.example.filters.VoiceFilterId
import com.example.filters.VoiceFilterPreviewer
import com.example.filters.VoicePreviewUiState

enum class MediaFilterTab(val label: String) {
    VISUAL("Visual"),
    AUDIO("Audio")
}

/**
 * Dual-mode studio panel combining:
 * 1) **Visual** face filters (Big Head, Big Eyes, Alien, hats, crowns, glasses, ears, etc.)
 * 2) **Audio** voice changer filters (Helium, Chipmunk, Alien, Autotune, Trap Tune, Deep, Monster, Robot, etc.)
 *
 * Both visual and audio filters can be active at the same time.
 */
@Composable
fun MediaFilterStudioPanel(
    selectedFaceFilter: FaceFilterId,
    onSelectFaceFilter: (FaceFilterId) -> Unit,
    selectedVoiceFilter: VoiceFilterId,
    onSelectVoiceFilter: (VoiceFilterId) -> Unit,
    modifier: Modifier = Modifier,
    showVisualTab: Boolean = true,
    showAudioTab: Boolean = true,
    initialTab: MediaFilterTab = if (showVisualTab) MediaFilterTab.VISUAL else MediaFilterTab.AUDIO,
    isInsideLiveCall: Boolean = false,
    showBackdrop: Boolean = true
) {
    val context = LocalContext.current
    val previewer = remember(context) { VoiceFilterPreviewer(context.applicationContext) }
    val previewState by previewer.state.collectAsStateWithLifecycle()

    LaunchedEffect(selectedVoiceFilter) {
        previewer.setFilter(selectedVoiceFilter)
    }
    DisposableEffect(previewer) {
        onDispose { previewer.stop() }
    }

    val resolvedInitial = when {
        initialTab == MediaFilterTab.VISUAL && showVisualTab -> MediaFilterTab.VISUAL
        initialTab == MediaFilterTab.AUDIO && showAudioTab -> MediaFilterTab.AUDIO
        showVisualTab -> MediaFilterTab.VISUAL
        else -> MediaFilterTab.AUDIO
    }
    var activeTab by remember(showVisualTab, showAudioTab) { mutableStateOf(resolvedInitial) }

    val effectiveTab = when {
        activeTab == MediaFilterTab.VISUAL && !showVisualTab -> MediaFilterTab.AUDIO
        activeTab == MediaFilterTab.AUDIO && !showAudioTab -> MediaFilterTab.VISUAL
        else -> activeTab
    }

    val hasAnyActive =
        (showVisualTab && selectedFaceFilter != FaceFilterId.NONE) ||
            (showAudioTab && selectedVoiceFilter != VoiceFilterId.NONE)

    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = if (showBackdrop) 10.dp else 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top segmented switcher: Visual | Audio + optional Reset pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (showVisualTab && showAudioTab) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.10f))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        MediaFilterTab.entries.forEach { tab ->
                            val isSelected = effectiveTab == tab
                            val hasBadge = when (tab) {
                                MediaFilterTab.VISUAL -> selectedFaceFilter != FaceFilterId.NONE
                                MediaFilterTab.AUDIO -> selectedVoiceFilter != VoiceFilterId.NONE
                            }
                            val accent = when (tab) {
                                MediaFilterTab.VISUAL -> selectedFaceFilter.accentColor
                                MediaFilterTab.AUDIO -> selectedVoiceFilter.accentColor
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .heightIn(min = 40.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (isSelected) {
                                            Brush.horizontalGradient(
                                                if (tab == MediaFilterTab.VISUAL) {
                                                    listOf(Color(0xFF38BDF8), Color(0xFFA855F7))
                                                } else {
                                                    listOf(Color(0xFF10B981), Color(0xFF06B6D4))
                                                }
                                            )
                                        } else {
                                            Brush.horizontalGradient(
                                                listOf(Color.Transparent, Color.Transparent)
                                            )
                                        }
                                    )
                                    .clickable { activeTab = tab }
                                    .testTag("filter_tab_${tab.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (tab == MediaFilterTab.VISUAL) {
                                            Icons.Filled.AutoAwesome
                                        } else {
                                            Icons.Filled.GraphicEq
                                        },
                                        contentDescription = null,
                                        tint = if (isSelected) Color(0xFF071014) else Color.White.copy(alpha = 0.86f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = if (tab == MediaFilterTab.VISUAL) "Visual" else "Audio",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (isSelected) Color(0xFF071014) else Color.White.copy(alpha = 0.90f),
                                        maxLines = 1
                                    )
                                    if (hasBadge) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(if (isSelected) Color(0xFF071014) else accent)
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (showAudioTab) Icons.Filled.GraphicEq else Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = Color(0xFF34D399),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (showAudioTab) "Voice Changer Filters" else "Visual Face Filters",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                }

                if (hasAnyActive) {
                    Surface(
                        onClick = {
                            if (showVisualTab) onSelectFaceFilter(FaceFilterId.NONE)
                            if (showAudioTab) onSelectVoiceFilter(VoiceFilterId.NONE)
                        },
                        color = Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .semantics { contentDescription = "Reset all filters" }
                            .testTag("filter_reset_all_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Reset",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White
                            )
                        }
                    }
                }
            }

            // Active dual summary row when both or either filter is enabled
            if (hasAnyActive) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showVisualTab && selectedFaceFilter != FaceFilterId.NONE) {
                        ActiveFilterBadge(
                            text = "${selectedFaceFilter.emoji} ${selectedFaceFilter.label}",
                            color = selectedFaceFilter.accentColor
                        )
                    }
                    if (showAudioTab && selectedVoiceFilter != VoiceFilterId.NONE) {
                        ActiveFilterBadge(
                            text = "${selectedVoiceFilter.emoji} ${selectedVoiceFilter.label}",
                            color = selectedVoiceFilter.accentColor
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
            }

            AnimatedContent(
                targetState = effectiveTab,
                transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
                label = "filter_tab_content"
            ) { tab ->
                if (tab == MediaFilterTab.VISUAL && showVisualTab) {
                    FaceFilterCarouselContent(
                        selectedFilter = selectedFaceFilter,
                        onSelectFilter = onSelectFaceFilter,
                        showCategoryTabs = true
                    )
                } else {
                    VoiceFilterCarouselContent(
                        selectedFilter = selectedVoiceFilter,
                        onSelectFilter = { chosen ->
                            onSelectVoiceFilter(chosen)
                            previewer.setFilter(chosen)
                        },
                        previewState = previewState,
                        isInsideLiveCall = isInsideLiveCall,
                        hasRecordedVoice = previewer.hasRecordedUserVoice(),
                        onPreviewMyVoice = { previewer.startMyVoicePreview(selectedVoiceFilter, forceRecordNew = false) },
                        onReRecordVoice = { previewer.startMyVoicePreview(selectedVoiceFilter, forceRecordNew = true) },
                        onPreviewDemo = { previewer.startDemoPreview(selectedVoiceFilter) },
                        onStopPreview = { previewer.stop() }
                    )
                }
            }
        }
    }

    if (showBackdrop) {
        Surface(
            color = Color(0xC2090E13),
            shape = RoundedCornerShape(24.dp),
            modifier = modifier
                .fillMaxWidth()
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(24.dp))
        ) {
            content()
        }
    } else {
        Box(modifier = modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun ActiveFilterBadge(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.24f),
        shape = RoundedCornerShape(50),
        modifier = Modifier.border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(50))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp
            ),
            color = Color.White,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            maxLines = 1
        )
    }
}

/**
 * Legacy single-mode visual face filter carousel wrapper kept for compatibility.
 */
@Composable
fun FaceFilterCarouselPanel(
    selectedFilter: FaceFilterId,
    onSelectFilter: (FaceFilterId) -> Unit,
    modifier: Modifier = Modifier,
    showCategoryTabs: Boolean = true,
    showBackdrop: Boolean = true
) {
    val content: @Composable () -> Unit = {
        Box(modifier = Modifier.padding(vertical = if (showBackdrop) 10.dp else 4.dp)) {
            FaceFilterCarouselContent(
                selectedFilter = selectedFilter,
                onSelectFilter = onSelectFilter,
                showCategoryTabs = showCategoryTabs
            )
        }
    }
    if (showBackdrop) {
        Surface(
            color = Color(0xB3090E13),
            shape = RoundedCornerShape(22.dp),
            modifier = modifier
                .fillMaxWidth()
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(22.dp))
        ) {
            content()
        }
    } else {
        Box(modifier = modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun FaceFilterCarouselContent(
    selectedFilter: FaceFilterId,
    onSelectFilter: (FaceFilterId) -> Unit,
    showCategoryTabs: Boolean
) {
    var activeCategory by remember { mutableStateOf(FaceFilterCategory.ALL) }

    val filteredItems = remember(activeCategory) {
        if (activeCategory == FaceFilterCategory.ALL) {
            ALL_FACE_FILTERS
        } else {
            listOf(FaceFilterId.NONE) + ALL_FACE_FILTERS.filter { it.category == activeCategory }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (showCategoryTabs) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FaceFilterCategory.entries.forEach { cat ->
                    val isSelected = activeCategory == cat
                    Surface(
                        onClick = { activeCategory = cat },
                        color = if (isSelected) Color.White else Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("filter_cat_${cat.name.lowercase()}")
                    ) {
                        Text(
                            text = cat.label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isSelected) Color(0xFF0A0E12) else Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("face_filter_carousel")
        ) {
            items(filteredItems, key = { it.name }) { filter ->
                val isSelected = filter == selectedFilter
                FilterBubbleItem(
                    emoji = filter.emoji,
                    label = filter.label,
                    subLabel = null,
                    accentColor = filter.accentColor,
                    isSelected = isSelected,
                    onClick = { onSelectFilter(filter) },
                    testTag = "face_filter_${filter.name.lowercase()}"
                )
            }
        }
    }
}

@Composable
private fun VoiceFilterCarouselContent(
    selectedFilter: VoiceFilterId,
    onSelectFilter: (VoiceFilterId) -> Unit,
    previewState: VoicePreviewUiState,
    isInsideLiveCall: Boolean,
    hasRecordedVoice: Boolean,
    onPreviewMyVoice: () -> Unit,
    onReRecordVoice: () -> Unit,
    onPreviewDemo: () -> Unit,
    onStopPreview: () -> Unit
) {
    var activeCategory by remember { mutableStateOf(VoiceFilterCategory.ALL) }

    val filteredItems = remember(activeCategory) {
        if (activeCategory == VoiceFilterCategory.ALL) {
            ALL_VOICE_FILTERS
        } else {
            listOf(VoiceFilterId.NONE) + ALL_VOICE_FILTERS.filter { it.category == activeCategory }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Feedback-free Voice Preview Bar: record 3s of your voice once & switch filters live, or play demo sample
        VoicePreviewControlBar(
            previewState = previewState,
            selectedFilter = selectedFilter,
            isInsideLiveCall = isInsideLiveCall,
            hasRecordedVoice = hasRecordedVoice,
            onPreviewMyVoice = onPreviewMyVoice,
            onReRecordVoice = onReRecordVoice,
            onPreviewDemo = onPreviewDemo,
            onStopPreview = onStopPreview,
            modifier = Modifier.padding(horizontal = 12.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            VoiceFilterCategory.entries.forEach { cat ->
                val isSelected = activeCategory == cat
                Surface(
                    onClick = { activeCategory = cat },
                    color = if (isSelected) Color.White else Color.White.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("voice_filter_cat_${cat.name.lowercase()}")
                ) {
                    Text(
                        text = cat.label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (isSelected) Color(0xFF0A0E12) else Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("voice_filter_carousel")
        ) {
            items(filteredItems, key = { it.name }) { filter ->
                val isSelected = filter == selectedFilter
                FilterBubbleItem(
                    emoji = filter.emoji,
                    label = filter.label,
                    subLabel = filter.subtitle,
                    accentColor = filter.accentColor,
                    isSelected = isSelected,
                    onClick = { onSelectFilter(filter) },
                    testTag = "voice_filter_${filter.name.lowercase()}"
                )
            }
        }
    }
}

@Composable
private fun VoicePreviewControlBar(
    previewState: VoicePreviewUiState,
    selectedFilter: VoiceFilterId,
    isInsideLiveCall: Boolean,
    hasRecordedVoice: Boolean,
    onPreviewMyVoice: () -> Unit,
    onReRecordVoice: () -> Unit,
    onPreviewDemo: () -> Unit,
    onStopPreview: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.09f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        when (previewState) {
            is VoicePreviewUiState.Idle -> {
                val primaryLabel = when {
                    isInsideLiveCall -> "Hear sample"
                    hasRecordedVoice -> "Play my voice"
                    else -> "Preview my voice"
                }
                val primaryAction = if (isInsideLiveCall) onPreviewDemo else onPreviewMyVoice
                val primaryIcon = if (isInsideLiveCall) Icons.Filled.VolumeUp else Icons.Filled.Mic

                Surface(
                    onClick = primaryAction,
                    color = Color(0xFF10B981).copy(alpha = 0.25f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .border(1.dp, Color(0xFF10B981).copy(alpha = 0.65f), RoundedCornerShape(50))
                        .testTag("voice_preview_primary_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = primaryIcon,
                            contentDescription = null,
                            tint = Color(0xFF34D399),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = primaryLabel,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!isInsideLiveCall) {
                    Surface(
                        onClick = if (hasRecordedVoice) onReRecordVoice else onPreviewDemo,
                        color = Color.White.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("voice_preview_secondary_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (hasRecordedVoice) Icons.Filled.Mic else Icons.Filled.PlayArrow,
                                contentDescription = if (hasRecordedVoice) "Re-record voice sample" else "Play demo voice sample",
                                tint = Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = if (hasRecordedVoice) "New" else "Demo",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White
                            )
                        }
                    }
                }
            }

            is VoicePreviewUiState.Recording -> {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFEF4444))
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "Speak now… ${previewState.secondsLeft}s",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.18f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(previewState.level.coerceIn(0.08f, 1f))
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFFEF4444))
                        )
                    }
                }
                Surface(
                    onClick = onStopPreview,
                    color = Color(0xFFEF4444).copy(alpha = 0.25f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("voice_preview_stop_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = "Stop recording preview", tint = Color.White, modifier = Modifier.size(15.dp))
                        Text("Stop", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
                    }
                }
            }

            is VoicePreviewUiState.Playing -> {
                Icon(
                    imageVector = Icons.Filled.VolumeUp,
                    contentDescription = null,
                    tint = selectedFilter.accentColor,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = buildString {
                            append(if (previewState.isSynthesizedDemo) "Sample: " else "Your voice: ")
                            append("${selectedFilter.emoji} ${selectedFilter.label}")
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.18f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(previewState.level.coerceIn(0.08f, 1f))
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(50))
                                .background(selectedFilter.accentColor)
                        )
                    }
                }
                if (!isInsideLiveCall) {
                    Surface(
                        onClick = onReRecordVoice,
                        color = Color.White.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .semantics { contentDescription = "Record new voice preview" }
                            .testTag("voice_preview_rerecord_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Mic,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier
                                .padding(8.dp)
                                .size(16.dp)
                        )
                    }
                }
                Surface(
                    onClick = onStopPreview,
                    color = Color.White.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("voice_preview_stop_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = "Stop preview", tint = Color.White, modifier = Modifier.size(15.dp))
                        Text("Stop", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterBubbleItem(
    emoji: String,
    label: String,
    subLabel: String?,
    accentColor: Color,
    isSelected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .width(68.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(
                    if (isSelected) accentColor.copy(alpha = 0.34f)
                    else Color.Black.copy(alpha = 0.48f)
                )
                .border(
                    width = if (isSelected) 2.5.dp else 1.2.dp,
                    color = if (isSelected) accentColor else Color.White.copy(alpha = 0.38f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = emoji,
                fontSize = if (isSelected) 25.sp else 22.sp
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                fontSize = 10.sp
            ),
            color = if (isSelected) Color.White else Color.White.copy(alpha = 0.88f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        if (!subLabel.isNullOrBlank()) {
            Text(
                text = subLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 8.5.sp
                ),
                color = if (isSelected) accentColor else Color.White.copy(alpha = 0.56f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}
