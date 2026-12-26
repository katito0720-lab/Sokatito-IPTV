package com.streamvault.feature.live.lineup

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import com.streamvault.core.ui.design.BrowseColors
import com.streamvault.core.ui.design.BrowseShapes
import com.streamvault.core.ui.image.ChannelLogoBadge
import com.streamvault.core.ui.interaction.TvButton
import com.streamvault.core.ui.interaction.TvClickableSurface
import com.streamvault.domain.model.Channel
import com.streamvault.domain.model.Program
import com.streamvault.domain.util.CleanTvSection
import com.streamvault.feature.live.R
import com.streamvault.feature.live.presentation.epg.LiveGuideSearchField
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

private val accent get() = if (BrowseColors.current.isLight) Color(0xFF006D65) else Color(0xFF6CE7CB)
private val focusInk = Color(0xFF0C2027)
private val rowShape = RoundedCornerShape(12.dp)

@Composable
fun CleanLineupScreen(
    onPlayChannel: (Channel, Long?) -> Unit,
    onProviderGuide: () -> Unit,
) {
    val viewModel: CleanLineupViewModel = hiltViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf(CleanTvSection.BROADCAST) }
    var query by rememberSaveable { mutableStateOf("") }
    var optionsId by rememberSaveable { mutableStateOf<Long?>(null) }
    val active = selected.takeIf(state.sections::containsKey) ?: state.sections.keys.firstOrNull()
    val searching = query.isNotBlank()
    val sections = state.sections
    val results by produceState<List<Channel>>(emptyList(), sections, query) {
        value = emptyList()
        if (searching) {
            val terms = query.trim().split(' ').filter(String::isNotEmpty)
            value = withContext(Dispatchers.Default) {
                sections.values.flatMap { channels ->
                    channels.filter { channel -> terms.all { channel.name.contains(it, ignoreCase = true) } }
                }
            }
        }
    }
    val channels = if (searching) results else sections[active].orEmpty()
    val options = optionsId?.let { id -> channels.firstOrNull { it.id == id && it.variants.size > 1 } }
    val play: (Channel) -> Unit = { channel ->
        optionsId = null
        onPlayChannel(channel, state.combinedProfileId)
    }
    BackHandler(enabled = searching && options == null) { query = "" }
    if (options != null) StreamOptions(options, onDismiss = { optionsId = null }, onPlay = play)

    BoxWithConstraints(
        Modifier.fillMaxSize().background(BrowseColors.Canvas)
            .padding(horizontal = 20.dp, vertical = 8.dp)
    ) {
        val compact = maxWidth < 650.dp
        val sectionsShown = sections.keys.toList()
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.clean_lineup_title),
                        fontWeight = FontWeight.Bold, fontSize = if (compact) 19.sp else 23.sp,
                        color = BrowseColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (!compact && !state.isLoading && sections.isNotEmpty()) {
                        val count = if (searching) results.size else sections.values.sumOf { it.size }
                        Text(
                            stringResource(R.string.live_channel_results, count),
                            fontSize = 12.sp, color = BrowseColors.TextSecondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!compact) ChannelSearch(query, { query = it }, Modifier.fillMaxWidth(.4f))
                TvButton(onClick = onProviderGuide, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ViewList, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(stringResource(R.string.clean_lineup_provider), maxLines = 1, fontSize = 13.sp)
                }
            }
            if (compact) ChannelSearch(query, { query = it }, Modifier.fillMaxWidth())
            val chooseSection: (CleanTvSection) -> Unit = { section ->
                selected = section
                query = ""
            }
            if (compact) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(sectionsShown, key = { it.name }) { section ->
                        SectionButton(section, sections.getValue(section).size, !searching && active == section,
                            Modifier.width(206.dp), chooseSection)
                    }
                }
            }
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                if (!compact && sectionsShown.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier.width(223.dp),
                        contentPadding = PaddingValues(vertical = 3.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(sectionsShown, key = { it.name }) { section ->
                            SectionButton(section, sections.getValue(section).size, !searching && active == section,
                                Modifier.fillMaxWidth(), chooseSection)
                        }
                    }
                }
                when {
                    state.isLoading -> Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    ) {
                        CircularProgressIndicator(color = accent)
                        Text(stringResource(R.string.home_loading_channels), color = BrowseColors.TextSecondary)
                    }
                    channels.isEmpty() -> Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    ) {
                        val message = when {
                            state.hasError -> R.string.epg_error
                            searching -> R.string.live_sports_no_matching_channels
                            state.sourceCount == 0 -> R.string.home_add_first_provider_subtitle
                            else -> R.string.epg_no_channels_in_category
                        }
                        Text(stringResource(message), color = BrowseColors.TextSecondary)
                        if (!searching) TvButton(onClick = viewModel::retry) { Text(stringResource(R.string.epg_retry)) }
                    }
                    else -> key(active, query) {
                        Stations(channels, state.programs, state.nowMillis, compact, viewModel::setVisibleChannels,
                            onPlay = play, onOptions = { optionsId = it.id })
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelSearch(query: String, onQuery: (String) -> Unit, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        LiveGuideSearchField(
            value = query, onValueChange = onQuery, placeholder = stringResource(R.string.clean_lineup_search),
            modifier = Modifier.weight(1f),
        )
        if (query.isNotEmpty()) {
            TvButton(onClick = { onQuery("") }, contentPadding = PaddingValues(8.dp)) {
                Icon(Icons.Default.Close, stringResource(R.string.epg_clear_search), Modifier.size(18.dp))
            }
        }
    }
}

private fun CleanTvSection.presentation(): Pair<Int, ImageVector> = when (this) {
    CleanTvSection.BROADCAST -> R.string.clean_lineup_broadcast to Icons.Default.LiveTv
    CleanTvSection.NEWS -> R.string.clean_lineup_news to Icons.Default.Newspaper
    CleanTvSection.SPORTS -> R.string.clean_lineup_sports to Icons.Default.SportsSoccer
    CleanTvSection.KIDS -> R.string.clean_lineup_kids to Icons.Default.ChildCare
    CleanTvSection.MOVIES -> R.string.clean_lineup_movies to Icons.Default.Movie
    CleanTvSection.OTHER -> R.string.clean_lineup_other to Icons.Default.Apps
    CleanTvSection.EVENTS -> R.string.clean_lineup_events to Icons.Default.Event
    CleanTvSection.ALWAYS_ON -> R.string.clean_lineup_always_on to Icons.Default.AllInclusive
}

@Composable
private fun SectionButton(
    section: CleanTvSection,
    count: Int,
    active: Boolean,
    modifier: Modifier,
    onChoose: (CleanTvSection) -> Unit,
) {
    val (label, icon) = section.presentation()
    TvClickableSurface(
        onClick = { onChoose(section) },
        modifier = modifier.height(43.dp).semantics { selected = active },
        shape = ClickableSurfaceDefaults.shape(rowShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        border = ClickableSurfaceDefaults.border(),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (active) accent.copy(alpha = .14f) else Color.Transparent,
            contentColor = if (active) accent else BrowseColors.TextSecondary,
            focusedContainerColor = Color(0xFF9EF4DD),
            focusedContentColor = focusInk,
        ),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(19.dp))
            Text(stringResource(label), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, fontSize = 14.sp)
            Text(count.toString(), fontSize = 12.sp, color = LocalContentColor.current.copy(alpha = .85f))
        }
    }
}

@Composable
private fun Stations(
    channels: List<Channel>,
    programs: Map<Long, Program>,
    now: Long,
    compact: Boolean,
    onVisible: (List<Channel>) -> Unit,
    onPlay: (Channel) -> Unit,
    onOptions: (Channel) -> Unit,
) {
    val list = rememberLazyListState()
    val context = LocalContext.current
    val clock = remember(context) { DateFormat.getTimeFormat(context) }
    LaunchedEffect(channels, list) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.map { it.index } }
            .distinctUntilChanged()
            .collect { indices -> onVisible(indices.mapNotNull(channels::getOrNull)) }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = list,
        contentPadding = PaddingValues(vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(channels, key = { it.id }) { channel ->
            val program = programs[channel.id]
            val hasOptions = channel.variants.size > 1
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TvClickableSurface(
                    onClick = { onPlay(channel) },
                    onLongClick = if (hasOptions) ({ onOptions(channel) }) else null,
                    modifier = Modifier.weight(1f).height(65.dp),
                    shape = ClickableSurfaceDefaults.shape(rowShape),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = BrowseColors.Surface,
                        contentColor = BrowseColors.TextPrimary,
                        focusedContainerColor = BrowseColors.SurfaceEmphasis,
                        focusedContentColor = BrowseColors.TextPrimary,
                    ),
                    border = ClickableSurfaceDefaults.border(
                        focusedBorder = Border(BorderStroke(2.dp, accent), shape = rowShape),
                    ),
                ) {
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChannelLogoBadge(
                            channelName = channel.name, logoUrl = channel.logoUrl, modifier = Modifier.size(46.dp),
                            contentPadding = PaddingValues(4.dp), shape = RoundedCornerShape(9.dp),
                            backgroundColor = if (channel.logoUrl.isNullOrBlank()) BrowseColors.SurfaceEmphasis
                                else Color(0xFFA5B4C2),
                            textColor = if (channel.logoUrl.isNullOrBlank()) BrowseColors.TextPrimary else focusInk,
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(channel.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(program?.title ?: stringResource(R.string.epg_no_schedule_short),
                                color = BrowseColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontSize = 13.sp)
                        }
                        if (program != null && !compact) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(clock.format(Date(program.startTime)) + " – " + clock.format(Date(program.endTime)),
                                    fontSize = 12.sp, color = BrowseColors.TextSecondary)
                                Box(Modifier.width(120.dp).height(3.dp).clip(rowShape).background(BrowseColors.Outline)) {
                                    Box(Modifier.fillMaxWidth(program.progressPercent(now)).fillMaxHeight().background(accent))
                                }
                            }
                        }
                        if (!compact) Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp), tint = accent)
                    }
                }
                if (hasOptions) {
                    val label = stringResource(R.string.clean_lineup_streams)
                    TvClickableSurface(
                        onClick = { onOptions(channel) },
                        modifier = Modifier.width(50.dp).height(62.dp)
                            .semantics { contentDescription = label + " · " + channel.name },
                    ) {
                        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.Layers, null, Modifier.size(18.dp))
                            Text(channel.variants.size.toString(), fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamOptions(channel: Channel, onDismiss: () -> Unit, onPlay: (Channel) -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(BrowseShapes.Panel).background(BrowseColors.Surface).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(channel.name, fontSize = 20.sp, color = BrowseColors.TextPrimary, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.clean_lineup_streams), color = BrowseColors.TextSecondary)
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(4.dp)) {
                items(channel.variants, key = { it.rawChannelId }) { variant ->
                    TvButton(
                        onClick = { channel.withSelectedVariant(variant.rawChannelId)?.let(onPlay) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(variant.originalName, modifier = Modifier.weight(1f),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Default.PlayArrow, null, Modifier.size(20.dp))
                    }
                }
            }
            TvButton(onClick = onDismiss) { Text(stringResource(R.string.hidden_channels_dialog_close)) }
        }
    }
}
