@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.streamvault.feature.live.sports

import com.streamvault.core.ui.layout.AdaptiveRow

import com.streamvault.core.ui.layout.isPortraitLayout

import android.text.format.DateUtils
import java.time.Instant
import java.time.ZoneId
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import com.streamvault.data.sports.scoreboard.SPORT_SCORE_URL
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import com.streamvault.domain.sports.provider.ProviderAttributionFormat
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import com.streamvault.core.ui.design.BrowseColors
import com.streamvault.core.ui.design.BrowseShapes
import com.streamvault.core.ui.design.contentOnColor
import com.streamvault.core.ui.image.ChannelLogoBadge
import com.streamvault.core.ui.interaction.TvButton
import com.streamvault.core.ui.interaction.TvClickableSurface
import androidx.tv.material3.ClickableSurfaceDefaults
import com.streamvault.domain.model.Channel
import com.streamvault.feature.live.R
import com.streamvault.feature.live.api.LiveChannelPlaybackRequest
import com.streamvault.feature.live.api.LiveHomeScaffoldContent
import com.streamvault.feature.live.navigation.LiveRoutePatterns
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.DateRange
import com.streamvault.core.navigation.AppDestination
import com.streamvault.core.ui.platform.rememberNotificationPermissionGate
import androidx.compose.material3.CircularProgressIndicator
import kotlinx.coroutines.launch

private data class SportsLeagueFilterOption(val id: String, val label: String, val sport: SportType)

@Composable
fun SportsHubScreen(
    onPlaybackRequested: (LiveChannelPlaybackRequest) -> Unit,
    onOpenGuide: (AppDestination.Guide) -> Unit,
    scaffold: LiveHomeScaffoldContent,
) {
    val viewModel: SportsHubViewModel = hiltViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val permissionGate = rememberNotificationPermissionGate(
        onNotificationsBlocked = { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show() },
        reminderBlockedMessage = stringResource(R.string.notification_permission_reminder_required),
        recordingBlockedMessage = stringResource(R.string.notification_permission_recording_alert_required),
    )
    scaffold(LiveRoutePatterns.SPORTS, stringResource(R.string.nav_sports), null) {
        SportsHubContent(
            state = state,
            onRetry = viewModel::retry,
            onSearchQueryChanged = viewModel::setSearchQuery,
            onSetSportIncluded = viewModel::setSportIncluded,
            onSetLeagueIncluded = viewModel::setLeagueIncluded,
            onResetInclusions = viewModel::resetInclusions,
            onSelectTimeRange = viewModel::selectTimeRange,
            onSelectSportFilter = viewModel::selectSportFilter,
            onSelectLeagueFilter = viewModel::selectLeagueFilter,
            onSearchChannels = viewModel::searchChannels,
            onRememberChannelForEvent = viewModel::rememberChannelForEvent,
            onForgetChannelForEvent = viewModel::forgetChannelForEvent,
            onLoadStandings = viewModel::loadStandings,
            onLoadExtraDetails = viewModel::loadExtraDetails,
            onOpenGuide = onOpenGuide,
            reminderContent = { target ->
                SportsReminderButton(target, permissionGate, viewModel::isReminderScheduled, viewModel::setReminder)
            },
            onPlayBroadcast = { broadcast ->
                onPlaybackRequested(
                    LiveChannelPlaybackRequest(
                        channel = broadcast.channel,
                        categoryId = broadcast.channel.categoryId,
                        providerId = broadcast.channel.providerId,
                        isVirtual = false,
                        combinedProfileId = broadcast.combinedProfileId,
                        combinedSourceFilterProviderId = broadcast.combinedProfileId
                            ?.let { broadcast.channel.providerId },
                        returnRoute = LiveRoutePatterns.SPORTS,
                        sportsPlan = broadcast.playbackPlan,
                    ),
                )
            },
        )
    }
}

@Composable
internal fun SportsHubContent(
    state: SportsHubUiState,
    onRetry: () -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onSetSportIncluded: (SportType, Boolean) -> Unit,
    onSetLeagueIncluded: (String, Boolean) -> Unit,
    onResetInclusions: () -> Unit,
    onSelectTimeRange: (SportsTimeRange) -> Unit,
    onSelectSportFilter: (SportsSportFilter) -> Unit,
    onSelectLeagueFilter: (String?) -> Unit,
    onSearchChannels: suspend (SportsEvent, String) -> List<SportsBroadcast>,
    onRememberChannelForEvent: suspend (SportsEvent, SportsBroadcast) -> Boolean,
    onForgetChannelForEvent: suspend (SportsEvent) -> Unit,
    onLoadStandings: suspend (SportsEvent) -> LoadedSportsStandings?,
    onLoadExtraDetails: suspend (SportsEvent) -> LoadedSportsEventExtraDetails?,
    onPlayBroadcast: (SportsBroadcast) -> Unit,
    onOpenGuide: (AppDestination.Guide) -> Unit = {},
    reminderContent: @Composable (SportsReminderTarget) -> Unit = {},
) {
    var detailsEvent by remember { mutableStateOf<SportsEvent?>(null) }
    var manualPickerEvent by remember { mutableStateOf<SportsEvent?>(null) }
    val context = LocalContext.current
    val actionScope = rememberCoroutineScope()
    val chooseBroadcast: (SportsEvent, SportsBroadcast) -> Unit = { event, broadcast ->
        val guide = event.guideDestinationFor(broadcast, System.currentTimeMillis())
        if (guide != null) onOpenGuide(guide) else onPlayBroadcast(event.withBackups(broadcast, System.currentTimeMillis()))
    }
    var inclusionsOpen by remember { mutableStateOf(false) }
    val searchTerms = remember(state.searchQuery) { sportsSearchTerms(state.searchQuery) }
    val visibleEvents = remember(state.events, state.selectedSportFilter, state.selectedLeagueFilter,
        state.excludedSports, state.excludedLeagues, searchTerms) {
        state.events.filter { it.matchesDiscovery(state, searchTerms) }
    }
    val eflChampionshipLabel = stringResource(R.string.live_sports_league_efl_championship)
    val (current, remainingEvents) = visibleEvents.partition {
        it.isLiveAt(state.nowMillis) || it.preferredLiveBroadcast(state.nowMillis) != null
    }
    val ordered = current.sortedWith(compareByDescending<SportsEvent> {
        it.preferredLiveBroadcast(state.nowMillis) != null
    }.thenByDescending { it.isLiveAt(state.nowMillis) }
        .thenByDescending { it.league in listOf("Premier League", "NBA", "NFL", "La Liga") }
        .thenByDescending { it.leagueInfo != null })
    val (watchable, scoresOnly) = ordered.partition { it.preferredLiveBroadcast(state.nowMillis) != null }
    var showScores by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val liveGames = if (showScores || watchable.isEmpty()) ordered else watchable
    val activateGame: (SportsEvent) -> Unit = { event ->
        val now = System.currentTimeMillis()
        val channel = event.preferredLiveBroadcast(now)
        when {
            channel != null -> onPlayBroadcast(event.withBackups(channel, now))
            event.isLiveAt(now) && event.broadcasts.isEmpty() -> manualPickerEvent = event
            else -> detailsEvent = event
        }
    }
    val channelLeagues = remember(state.leagueChannels, state.selectedTimeRange, state.nowMillis / 60_000L, state.selectedSportFilter,
        state.excludedSports, state.excludedLeagues) {
        state.leagueChannels.inTimeRange(state.selectedTimeRange, state.nowMillis).filterKeys { league ->
            league.sport.matches(state.selectedSportFilter) && league.sport.discoveryKey !in state.excludedSports &&
                league.id !in state.excludedLeagues
        }
    }
    val confirmedLiveByChannel = remember(state.events, state.nowMillis) {
        state.events.asSequence().filter { it.isLiveAt(state.nowMillis) }.flatMap { event ->
            event.broadcasts.asSequence().map { it.channelIdentityKey() to event }
        }.groupBy({ it.first }, { it.second })
    }
    val channelRows = remember(channelLeagues, state.selectedLeagueFilter, searchTerms, confirmedLiveByChannel) {
        channelLeagues.filterKeys { state.selectedLeagueFilter == null || it.id == state.selectedLeagueFilter }
            .mapValues { (league, channels) ->
                if (searchTerms.isEmpty()) channels else channels.filter { entry ->
                    searchTerms.all { term -> term in entry.searchText || league.aliases.any { term in it } }
                }
            }.filterValues { it.isNotEmpty() }.mapValues { (_, channels) ->
                channels.map { entry ->
                    val tile = entry.tile
                    val liveEvents = confirmedLiveByChannel[tile.broadcast.channelIdentityKey()]
                    if (liveEvents != null && tile.isLiveAt(liveEvents, state.nowMillis)) tile.copy(isLive = true) else tile
                }.sortedWith(compareByDescending<SportsFeedTile> { it.isLive }
                    .thenByDescending { it.fixture != null || it.listing != null })
            }.entries.sortedWith(compareByDescending<Map.Entry<SportsLeague, List<SportsFeedTile>>> {
                it.value.first().isLive
            }.thenBy { it.key.labelResource != R.string.live_sports_playlist_events }
                .thenBy { it.key.displayName.ifBlank { it.key.id } })
    }
    val channelLeagueOptions = channelLeagues.keys.map { SportsLeagueFilterOption(it.id, it.displayLabel(), it.sport) }
    val availableLeagues = state.events.asSequence()
        .filter { it.matches(state.selectedSportFilter) && it.sport.discoveryKey !in state.excludedSports &&
            it.leagueFilterKey !in state.excludedLeagues }
        .mapNotNull { event -> event.leagueFilterKey?.let { key ->
            SportsLeagueFilterOption(key, event.localizedLeagueName(eflChampionshipLabel).orEmpty(), event.sport)
        } }
        .plus(channelLeagueOptions.asSequence())
        .filter { it.label.isNotBlank() }
        .distinctBy(SportsLeagueFilterOption::id)
        .sortedWith(compareByDescending<SportsLeagueFilterOption> { option ->
            state.events.any { it.leagueFilterKey == option.id && it.isLiveAt(state.nowMillis) }
        }.thenBy { it.label })
        .toList()
    val fallbackLeague = stringResource(R.string.nav_sports)
    val portrait = isPortraitLayout()
    val fullRow: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    Column(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.nav_sports), fontSize = 22.sp,
            fontWeight = FontWeight.Bold, color = BrowseColors.TextPrimary)
        if (state.events.any { it.usesSportScore }) SportScoreLink()
        Spacer(Modifier.weight(1f))
        if (!portrait) SportsTimeRangeFilters(state.selectedTimeRange, onSelectTimeRange)
    }
    LazyVerticalGrid(
        columns = if (portrait) GridCells.Fixed(1) else GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize().background(if (BrowseColors.current.isLight) BrowseColors.Canvas else Color(0xFF10141E)),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (portrait) item(key = "sports-header", span = fullRow) {
            SportsTimeRangeFilters(state.selectedTimeRange, onSelectTimeRange)
        }
        item(key = "sports-filters", span = fullRow) {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .clip(BrowseShapes.Panel)
                    .background(BrowseColors.Surface.copy(alpha = 0.65f))
                    .border(1.dp, BrowseColors.Outline, BrowseShapes.Panel)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                SportsDiscoverySearch(state.searchQuery, onSearchQueryChanged, onOpenInclusions = { inclusionsOpen = true }) {
                    SportsSportFilters(state.selectedSportFilter, onSelectSportFilter)
                }
                if (availableLeagues.isNotEmpty()) {
                    SportsLeagueFilters(availableLeagues, state.selectedLeagueFilter, onSelectLeagueFilter)
                }
            }
        }
        if (liveGames.size == 1 && liveGames.single().competitors.size != 2) {
            val event = liveGames.single()
            item(key = "live:${event.id}", span = fullRow) {
                LiveGameSpotlight(event, state.nowMillis, { activateGame(event) }) { detailsEvent = event }
            }
        } else if (liveGames.isNotEmpty()) {
            gridItems(liveGames, key = { "live:${it.id}" }) { event ->
                SportsEventCard(
                    event = event, isLive = event.isLiveAt(state.nowMillis), showDate = false,
                    attributionLines = event.attributionCredits.sumOf { it.lineCount },
                    onActivate = { activateGame(event) },
                    onShowDetails = { detailsEvent = it },
                )
            }
        }
        if (watchable.isNotEmpty() && scoresOnly.isNotEmpty()) {
            item(key = "toggle-scores", span = fullRow) {
                Row {
                    SportsFilterButton(
                        label = if (showScores) stringResource(R.string.live_sports_hide_scores)
                            else stringResource(R.string.live_sports_show_scores, scoresOnly.size),
                        selected = showScores, onClick = { showScores = !showScores },
                    )
                }
            }
        }
        when {
            state.isLoading -> if (channelRows.isEmpty() && liveGames.isEmpty()) item(span = fullRow) { SportsLoadingState() } else Unit
            state.hasError -> item(span = fullRow) { SportsErrorState(onRetry) }
            remainingEvents.isEmpty() -> if (channelRows.isEmpty() && liveGames.isEmpty()) item(span = fullRow) { SportsEmptyState() } else Unit
            else -> {
                val leagueGroups = remainingEvents.groupBy { event ->
                    event.leagueFilterKey ?: event.categoryLabel?.let {
                        "category:${SportsTextNormalizer.normalize(it)}"
                    } ?: "category:sports"
                }.map { (key, events) ->
                    val label = events.firstNotNullOfOrNull { it.localizedLeagueName(eflChampionshipLabel) }
                        ?: events.firstNotNullOfOrNull { it.categoryLabel }
                        ?: fallbackLeague
                    Triple(key, label, events)
                }.sortedWith(compareBy<Triple<String, String, List<SportsEvent>>> {
                    it.third.none { event -> event.leagueInfo != null || event.league != null }
                }.thenByDescending { it.third.size })
                val upcoming = state.selectedTimeRange == SportsTimeRange.UPCOMING
                val zone = ZoneId.systemDefault()
                val sections = if (upcoming) {
                    val dateFormat = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY
                    remainingEvents.groupBy { event -> Instant.ofEpochMilli(event.startTime).atZone(zone).toLocalDate() }
                        .toSortedMap().map { (date, events) ->
                            val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
                            Triple("day:$date", DateUtils.formatDateTime(context, dayStart, dateFormat),
                                events.sortedBy { it.startTime })
                        }
                } else leagueGroups.map { (key, title, events) -> Triple("league:$key", title, events) }
                val leadEvents = sections.first().third
                val featured = if (upcoming) leadEvents.first()
                    else leadEvents.firstOrNull { it.competitors.size == 2 } ?: leadEvents.first()
                if (liveGames.isEmpty() && featured.competitors.size != 2) item(key = "sports-featured", span = fullRow) {
                    FeaturedSportsEvent(
                        event = featured,
                        isLive = featured.isLiveAt(state.nowMillis),
                        showDate = state.selectedTimeRange == SportsTimeRange.UPCOMING,
                        onShowDetails = { detailsEvent = it },
                        nowMillis = state.nowMillis,
                        onChooseBroadcast = { broadcast -> chooseBroadcast(featured, broadcast) },
                    )
                }
                sections.forEach { (key, title, events) ->
                    item(key = key, span = fullRow) {
                        Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = BrowseColors.TextPrimary)
                    }
                    gridItems(events, key = { "event:${it.id}" }) { event ->
                        SportsEventCard(
                            event = event, isLive = event.isLiveAt(state.nowMillis),
                            showDate = state.selectedTimeRange == SportsTimeRange.UPCOMING,
                            attributionLines = event.attributionCredits.sumOf { it.lineCount },
                            onActivate = { activateGame(event) },
                            onShowDetails = { detailsEvent = it },
                        )
                    }
                }
            }
        }
        channelRows.forEach { (league, channels) ->
            val overview = state.selectedLeagueFilter == null && channels.size > 3
            item(key = "channels:${league.id}", span = fullRow) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(league.displayLabel(), modifier = Modifier.weight(1f), fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold, color = BrowseColors.TextPrimary)
                    val count = stringResource(R.string.live_sports_channel_choices, channels.size)
                    if (overview) {
                        TvButton(onClick = { onSelectLeagueFilter(league.id) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                            Text(count, fontSize = 11.sp)
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, modifier = Modifier.size(18.dp))
                        }
                    } else {
                        Text(count, fontSize = 12.sp, color = BrowseColors.TextSecondary)
                    }
                }
            }
            gridItems(if (overview) channels.take(4) else channels,
                key = { "feed:${league.id}:${it.broadcast.channelIdentityKey()}" }) { feed ->
                val start = feed.listedStartMillis
                val showGuide = state.selectedTimeRange != SportsTimeRange.ON_NOW && start != null && start > state.nowMillis
                SportsFeedCard(league, feed, opensGuide = showGuide) {
                    if (showGuide && start > System.currentTimeMillis()) {
                        onOpenGuide(AppDestination.Guide(
                            categoryId = feed.broadcast.channel.categoryId.takeIf { feed.broadcast.combinedProfileId == null },
                            anchorTimeMs = start,
                        ))
                    } else onPlayBroadcast(feed.broadcast)
                }
            }
        }
    }
    }
    if (inclusionsOpen) {
        SportsInclusionsDialog(state, onSetSportIncluded, onSetLeagueIncluded, onResetInclusions) { inclusionsOpen = false }
    }
    detailsEvent?.let { selected ->
        val event = state.events.firstOrNull { it.id == selected.id } ?: selected
        SportsEventDetailsDialog(
            event = event,
            nowMillis = state.nowMillis,
            onLoadStandings = onLoadStandings,
            onLoadExtraDetails = onLoadExtraDetails,
            reminderContent = reminderContent,
            onDismiss = { detailsEvent = null },
            onFindAnotherChannel = {
                detailsEvent = null
                manualPickerEvent = event
            },
            onForgetChoice = {
                actionScope.launch {
                    onForgetChannelForEvent(event)
                    detailsEvent = null
                }
            },
            onChooseBroadcast = { broadcast ->
                detailsEvent = null
                chooseBroadcast(event, broadcast)
            },
        )
    }
    manualPickerEvent?.let { event ->
        SportsManualChannelPickerDialog(
            event = event,
            onDismiss = { manualPickerEvent = null },
            onSearchChannels = onSearchChannels,
            onUseForEvent = { broadcast ->
                actionScope.launch {
                    val suggestion = broadcast.fallbackMatch?.reasons?.contains(SportsChannelMatchReason.SUGGESTION) == true
                    if (suggestion || onRememberChannelForEvent(event, broadcast)) {
                        manualPickerEvent = null
                        chooseBroadcast(event, broadcast)
                    } else {
                        android.widget.Toast.makeText(context, R.string.live_sports_channel_changed,
                            android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }
}

@Composable
private fun SportsTimeRangeFilters(
    selected: SportsTimeRange,
    onSelected: (SportsTimeRange) -> Unit,
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(3.dp).focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SportsFilterButton(
            label = stringResource(R.string.live_sports_on_now),
            selected = selected == SportsTimeRange.ON_NOW,
            onClick = { onSelected(SportsTimeRange.ON_NOW) },
        )
        SportsFilterButton(
            label = stringResource(R.string.epg_day_today),
            selected = selected == SportsTimeRange.TODAY,
            onClick = { onSelected(SportsTimeRange.TODAY) },
        )
        SportsFilterButton(
            label = stringResource(R.string.live_sports_upcoming),
            selected = selected == SportsTimeRange.UPCOMING,
            onClick = { onSelected(SportsTimeRange.UPCOMING) },
        )
    }
}

@Composable
private fun SportsSportFilters(
    selected: SportsSportFilter,
    onSelected: (SportsSportFilter) -> Unit,
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(3.dp).focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SportsFilterButton(
            label = stringResource(R.string.home_quick_filters_all),
            selected = selected == SportsSportFilter.ALL,
            onClick = { onSelected(SportsSportFilter.ALL) },
        )
        SportsFilterButton(
            label = stringResource(R.string.live_sports_filter_football),
            selected = selected == SportsSportFilter.FOOTBALL,
            onClick = { onSelected(SportsSportFilter.FOOTBALL) },
        )
        SportsFilterButton(
            label = stringResource(R.string.live_sports_filter_basketball),
            selected = selected == SportsSportFilter.BASKETBALL,
            onClick = { onSelected(SportsSportFilter.BASKETBALL) },
        )
        SportsFilterButton(
            label = stringResource(R.string.live_sports_american_football),
            selected = selected == SportsSportFilter.AMERICAN_FOOTBALL,
            onClick = { onSelected(SportsSportFilter.AMERICAN_FOOTBALL) },
        )
        SportsFilterButton(
            label = stringResource(R.string.live_sports_baseball),
            selected = selected == SportsSportFilter.BASEBALL,
            onClick = { onSelected(SportsSportFilter.BASEBALL) },
        )
        SportsFilterButton(
            label = stringResource(R.string.live_sports_hockey),
            selected = selected == SportsSportFilter.HOCKEY,
            onClick = { onSelected(SportsSportFilter.HOCKEY) },
        )
        SportsFilterButton(
            label = stringResource(R.string.live_sports_filter_motorsport),
            selected = selected == SportsSportFilter.MOTORSPORT,
            onClick = { onSelected(SportsSportFilter.MOTORSPORT) },
        )
        SportsFilterButton(
            label = stringResource(R.string.live_sports_filter_other),
            selected = selected == SportsSportFilter.OTHER,
            onClick = { onSelected(SportsSportFilter.OTHER) },
        )
    }
}

@Composable
private fun SportsLeagueFilters(
    leagues: List<SportsLeagueFilterOption>,
    selected: String?,
    onSelected: (String?) -> Unit,
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth().focusGroup(),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item(key = "all") {
            SportsFilterButton(stringResource(R.string.live_sports_filter_all_leagues), selected == null) { onSelected(null) }
        }
        items(leagues, key = { it.id }) { league ->
            SportsFilterButton(league.label, selected == league.id) { onSelected(league.id) }
        }
    }
}

@Composable
private fun SportsFilterButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    TvButton(
        onClick = onClick,
        modifier = Modifier.height(30.dp).semantics { this.selected = selected },
        scale = ButtonDefaults.scale(focusedScale = 1f),
        colors = ButtonDefaults.colors(
            containerColor = if (selected) BrowseColors.Brand.copy(alpha = 0.20f) else Color.Transparent,
            contentColor = if (selected) BrowseColors.BrandStrong else BrowseColors.TextSecondary,
            focusedContainerColor = BrowseColors.BrandStrong,
            focusedContentColor = contentOnColor(BrowseColors.BrandStrong),
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
    ) {
        if (selected) {
            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(label, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun LiveGameSpotlight(
    event: SportsEvent,
    now: Long,
    activate: () -> Unit,
    details: () -> Unit,
) {
    if (isPortraitLayout()) {
        SportsEventCard(event, event.isLiveAt(now), false, event.attributionCredits.sumOf { it.lineCount },
            onActivate = activate,
            onShowDetails = { details() })
        return
    }
    val shape = RoundedCornerShape(14.dp)
    val station = event.preferredLiveBroadcast(now)?.channel
    val color = if (BrowseColors.current.isLight) Color(0xFF006E64) else Color(0xFF7BEAD8)
    TvClickableSurface(
        onClick = activate,
        onLongClick = details,
        modifier = Modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
        border = sportsCardBorder(shape),
    ) {
        Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(
            listOf(BrowseColors.Surface, color.copy(alpha = .12f)))).padding(horizontal = 22.dp, vertical = 15.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1.12f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                EventEyebrow(event, event.isLiveAt(now))
                SportsFixture(event, featured = true, modifier = Modifier.fillMaxWidth())
            }
            Box(Modifier.width(1.dp).height(90.dp).background(BrowseColors.Outline))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (station != null) {
                        ChannelLogoBadge(station.name, station.logoUrl, Modifier.size(36.dp),
                            backgroundColor = Color(0xFFB8C4CF), textColor = Color(0xFF10242C),
                            contentPadding = PaddingValues(4.dp))
                    }
                    Text(if (station == null) stringResource(R.string.live_sports_score_only)
                        else stringResource(R.string.live_sports_matches_hint, event.broadcasts.size),
                        fontSize = 13.sp, color = BrowseColors.TextSecondary)
                }
                Row(Modifier.clip(CircleShape).background(color).padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(if (station == null) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.Default.PlayArrow,
                        null, Modifier.size(20.dp), tint = contentOnColor(color))
                    Text(if (station == null) stringResource(R.string.live_sports_find_another_channel)
                        else stringResource(R.string.live_sports_play_channel_content_description, station.name),
                        fontSize = 14.sp, color = contentOnColor(color), fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun FeaturedSportsEvent(
    event: SportsEvent,
    isLive: Boolean,
    showDate: Boolean,
    onShowDetails: (SportsEvent) -> Unit,
    nowMillis: Long,
    onChooseBroadcast: (SportsBroadcast) -> Unit,
) {
    if (isPortraitLayout()) {
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(Brush.horizontalGradient(listOf(BrowseColors.SurfaceEmphasis, BrowseColors.Surface)))
                .border(1.dp, BrowseColors.Outline, RoundedCornerShape(12.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            EventEyebrow(event, isLive)
            SportsFixture(event, featured = true, modifier = Modifier.fillMaxWidth().height(72.dp))
            Text(formatEventTime(event, showDate), fontSize = 12.sp, color = BrowseColors.TextSecondary)
            Text(sportsDescriptionForPresentation(event.description).ifBlank { event.title },
                fontSize = 12.sp, color = BrowseColors.TextSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                event.broadcastsForPresentation().firstOrNull()?.let { broadcast ->
                    SportsChannelButton(
                        channel = broadcast.channel,
                        compact = true,
                        opensGuide = event.guideDestinationFor(broadcast, nowMillis) != null,
                        onClick = { onChooseBroadcast(broadcast) },
                    )
                }
                TvButton(onClick = { onShowDetails(event) }) {
                    Text(stringResource(R.string.epg_program_details_show), fontSize = 12.sp)
                }
            }
            Text(stringResource(R.string.live_sports_channel_matches, event.broadcasts.size),
                fontSize = 11.sp, color = BrowseColors.TextTertiary)
        }
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth().height(180.dp + 18.dp * event.attributionCredits.sumOf { it.lineCount })
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.horizontalGradient(listOf(BrowseColors.SurfaceEmphasis, BrowseColors.Surface)))
            .border(1.dp, BrowseColors.Outline, RoundedCornerShape(12.dp))
            .padding(18.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Column(Modifier.weight(1.15f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            EventEyebrow(event, isLive)
            SportsFixture(event, featured = true, modifier = Modifier.weight(1f))
            Text(formatEventTime(event, showDate), fontSize = 12.sp, color = BrowseColors.TextSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(BrowseColors.Outline))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(sportsDescriptionForPresentation(event.description).ifBlank { event.title }, fontSize = 12.sp,
                color = BrowseColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                event.broadcastsForPresentation().firstOrNull()?.let { broadcast ->
                    SportsChannelButton(channel = broadcast.channel, compact = true,
                        modifier = Modifier.weight(1f), opensGuide = event.guideDestinationFor(broadcast, nowMillis) != null,
                        onClick = { onChooseBroadcast(broadcast) })
                }
                TvButton(onClick = { onShowDetails(event) }, modifier = Modifier.height(36.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    Text(stringResource(R.string.epg_program_details_show), fontSize = 12.sp)
                }
            }
            Text(stringResource(R.string.live_sports_channel_matches, event.broadcasts.size),
                fontSize = 11.sp, color = BrowseColors.TextTertiary)
        }
    }
}

@Composable
private fun EventEyebrow(event: SportsEvent, isLive: Boolean) {
    val leagueLabel = event.localizedLeagueName(
        stringResource(R.string.live_sports_league_efl_championship),
    ) ?: event.categoryLabel ?: stringResource(R.string.nav_sports)
    val sourcedStatus = event.provenance.status
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(leagueLabel,
                modifier = Modifier.weight(1f), fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                color = BrowseColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (isLive) LiveBadge()
            else if (event.preferredLiveBroadcast(System.currentTimeMillis()) != null) {
                Text(stringResource(R.string.live_sports_on_now), fontSize = 11.sp,
                    fontWeight = FontWeight.Bold, color = BrowseColors.TextPrimary)
            }
            sourcedStatus?.value?.let { status ->
                val liveDetail = listOfNotNull(status.period, status.clock, status.detail)
                    .map(String::trim)
                    .filter(String::isNotEmpty)
                    .distinct()
                    .joinToString(" · ")
                if (liveDetail.isNotEmpty()) {
                    Text(
                        liveDetail,
                        fontSize = 10.sp,
                        color = if (sourcedStatus?.isStale == true) BrowseColors.TextTertiary else BrowseColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        SportsProviderCredits(event)
    }
}

@Composable
private fun SportsProviderCredits(event: SportsEvent) {
    event.attributionCredits.forEach { attribution -> SportsAttributionLine(attribution) }
}

private data class SportsAttributionCredit(
    val sourceName: String,
    val format: ProviderAttributionFormat,
    val sourceUrl: String? = null,
    val licenseUrl: String? = null,
) {
    val lineCount: Int get() = if (format == ProviderAttributionFormat.ODBL) 2 else 1
}

private val SportsEvent.usesSportScore: Boolean
    get() = providerAttributions.any { it.sourceUrl == SPORT_SCORE_URL }

// A persistent linked credit stays visible even after the grid scrolls or a dialog opens.
@Composable
internal fun SportScoreLink() {
    val handler = LocalUriHandler.current
    val label = stringResource(R.string.live_sports_standings_attribution, "SportScore")
    val html = """<a href="$SPORT_SCORE_URL">${android.text.TextUtils.htmlEncode(label)}</a>"""
    val link = AnnotatedString.fromHtml(html, linkInteractionListener = { runCatching { handler.openUri(SPORT_SCORE_URL) } })
    Text(link, modifier = Modifier.clickable { runCatching { handler.openUri(SPORT_SCORE_URL) } }.padding(4.dp),
        fontSize = 12.sp, color = BrowseColors.TextPrimary, textDecoration = TextDecoration.Underline)
}

private val SportsEvent.attributionCredits: List<SportsAttributionCredit>
    get() = (providerAttributions.filterNot { it.sourceUrl == SPORT_SCORE_URL }.map {
        SportsAttributionCredit(it.sourceName, it.format, it.sourceUrl, it.licenseUrl)
    } + listOfNotNull(metadataAttributionName?.let {
        SportsAttributionCredit(it, ProviderAttributionFormat.SOURCE_NAME)
    })).distinctBy(SportsAttributionCredit::sourceName)

@Composable
private fun SportsAttributionLine(
    attribution: SportsAttributionCredit,
    modifier: Modifier = Modifier,
    color: Color = BrowseColors.TextSecondary,
) {
    if (attribution.format == ProviderAttributionFormat.ODBL && attribution.licenseUrl != null) {
        val uriHandler = LocalUriHandler.current
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                attributionText(attribution),
                modifier = Modifier.clickable { attribution.sourceUrl?.let(uriHandler::openUri) },
                fontSize = 10.sp,
                color = color,
                textDecoration = TextDecoration.Underline,
            )
            Text(
                stringResource(R.string.live_sports_odbl_license_name),
                modifier = Modifier.clickable { uriHandler.openUri(attribution.licenseUrl) },
                fontSize = 10.sp,
                color = color,
                textDecoration = TextDecoration.Underline,
            )
        }
    } else {
        Text(attributionText(attribution), modifier = modifier, fontSize = 10.sp, color = color)
    }
}

@Composable
private fun attributionText(attribution: SportsAttributionCredit): String = when (attribution.format) {
    ProviderAttributionFormat.SOURCE_NAME, ProviderAttributionFormat.ODBL -> stringResource(
        R.string.live_sports_standings_attribution, attribution.sourceName,
    )
    ProviderAttributionFormat.FOOTBALL_DATA -> stringResource(
        R.string.live_sports_football_data_attribution, attribution.sourceName,
    )
}

private fun SportsEvent.localizedLeagueName(eflChampionshipLabel: String): String? =
    if (leagueInfo?.id == "efl-championship") eflChampionshipLabel
    else league ?: leagueInfo?.displayName

internal fun SportsEvent.scoreFor(competitor: SportsCompetitor): String? {
    val scores = provenance.score?.value?.scores.orEmpty()
    return scores.firstOrNull {
        SportsAliasRegistry.normalizeTeamName(it.competitor.name) == competitor.canonicalName
    }?.value?.takeIf(String::isNotBlank)
}

@Composable
private fun SportsFixture(event: SportsEvent, featured: Boolean, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (featured) 8.dp else 6.dp)) {
        if (event.competitors.size == 2) {
            event.competitors.forEach { competitor ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChannelLogoBadge(
                        channelName = competitor.displayName,
                        logoUrl = competitor.logoUrl ?: SportsTeamMarks.find(event.sport, competitor.displayName)?.url,
                        modifier = Modifier.size(if (featured) 32.dp else 26.dp),
                        shape = CircleShape,
                        backgroundColor = BrowseColors.Brand.copy(alpha = 0.14f),
                    )
                    Text(competitor.displayName, fontSize = if (featured) 18.sp else 14.sp,
                        modifier = Modifier.weight(1f),
                        fontWeight = FontWeight.SemiBold, color = BrowseColors.TextPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    event.scoreFor(competitor)?.let { score ->
                        Text(
                            score,
                            fontSize = if (featured) 18.sp else 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (event.provenance.score?.isStale == true) {
                                BrowseColors.TextTertiary
                            } else {
                                BrowseColors.TextPrimary
                            },
                            maxLines = 1,
                        )
                    }
                }
            }
        } else {
            Text(event.title, fontSize = if (featured) 20.sp else 15.sp,
                fontWeight = FontWeight.SemiBold, color = BrowseColors.TextPrimary,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            event.session?.let {
                Text(it, fontSize = 11.sp, color = BrowseColors.TextSecondary, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SportsEventCard(
    event: SportsEvent,
    isLive: Boolean,
    showDate: Boolean,
    attributionLines: Int,
    onActivate: () -> Unit,
    onShowDetails: (SportsEvent) -> Unit,
) {
    if (event.competitors.size == 2) {
        val (first, second) = event.competitors
        val status = event.provenance.status?.value
        val phase = listOfNotNull(status?.period, status?.clock, status?.detail)
            .map(String::trim).filter(String::isNotEmpty).distinct().joinToString(" · ")
        val left = event.scoreFor(first)
        val right = event.scoreFor(second)
        val score = if (isLive && event.provenance.score?.isStale == false && left != null && right != null)
            "$left – $right" else null
        val playable = event.preferredLiveBroadcast(System.currentTimeMillis())
        SportsMosaicCard(
            sport = event.sport, first = first, second = second,
            league = event.localizedLeagueName(stringResource(R.string.live_sports_league_efl_championship))
                ?: event.categoryLabel ?: stringResource(R.string.nav_sports),
            isLive = isLive,
            timing = when {
                isLive -> phase
                playable != null -> stringResource(R.string.live_sports_on_now)
                else -> formatEventTime(event, showDate)
            },
            score = score,
            hint = when {
                playable != null -> stringResource(R.string.live_sports_matches_hint, event.broadcasts.size)
                isLive -> stringResource(R.string.live_sports_score_only)
                else -> stringResource(R.string.live_sports_channel_matches, event.broadcasts.size)
            },
            onClick = onActivate, onLongClick = { onShowDetails(event) },
            credits = {
                event.attributionCredits.forEach { SportsAttributionLine(it, color = Color.White) }
            },
        )
        return
    }
    TvClickableSurface(
        onClick = onActivate,
        onLongClick = { onShowDetails(event) },
        modifier = Modifier.fillMaxWidth().height(172.dp + 18.dp * attributionLines),
        border = sportsCardBorder(RoundedCornerShape(10.dp)),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
    ) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EventEyebrow(event, isLive)
            SportsFixture(event, featured = false, modifier = Modifier.weight(1f))
            Text(if (isLive && event.broadcasts.isEmpty()) stringResource(R.string.live_sports_score_only)
                else if (isLive) stringResource(R.string.live_sports_matches_hint, event.broadcasts.size)
                else formatEventTime(event, showDate), fontSize = 11.sp,
                color = BrowseColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val playable = event.preferredLiveBroadcast(System.currentTimeMillis())
                val display = playable ?: if (isLive) null else event.broadcastsForPresentation().firstOrNull()
                if (isLive && display == null) {
                    Text(stringResource(R.string.live_sports_find_another_channel), fontSize = 11.sp,
                        color = BrowseColors.TextSecondary)
                }
                display?.channel?.let { channel ->
                    ChannelLogoBadge(channelName = channel.name, logoUrl = channel.logoUrl, modifier = Modifier.size(18.dp))
                    Text(if (playable == null) channel.name else stringResource(R.string.live_sports_play_channel_content_description, channel.name),
                        modifier = Modifier.weight(1f), fontSize = 11.sp,
                        color = if (isLive) BrowseColors.TextPrimary else BrowseColors.TextTertiary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun SportsChannelButton(
    channel: Channel,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    opensGuide: Boolean = false,
    onClick: () -> Unit,
) {
    val channelLabel = if (opensGuide) "${stringResource(R.string.nav_epg)} · ${channel.name}" else channel.name
    val accessibilityLabel = if (opensGuide) channelLabel else stringResource(
        R.string.live_sports_play_channel_content_description,
        channel.name,
    )
    TvButton(
        onClick = onClick,
        modifier = modifier
            .height(if (compact) 36.dp else 60.dp)
            .semantics { contentDescription = accessibilityLabel },
    ) {
        Icon(if (opensGuide) Icons.Default.DateRange else Icons.Default.PlayArrow,
            contentDescription = null, modifier = Modifier.size(if (compact) 16.dp else 20.dp))
        Spacer(Modifier.width(6.dp))
        ChannelLogoBadge(
            channelName = channel.name,
            logoUrl = channel.logoUrl,
            modifier = Modifier.size(if (compact) 22.dp else 34.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = channelLabel,
            fontSize = if (compact) 11.sp else 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SportsEventDetailsDialog(
    event: SportsEvent,
    nowMillis: Long,
    onDismiss: () -> Unit,
    onFindAnotherChannel: () -> Unit,
    onForgetChoice: () -> Unit,
    onChooseBroadcast: (SportsBroadcast) -> Unit,
    reminderContent: @Composable (SportsReminderTarget) -> Unit,
    onLoadStandings: suspend (SportsEvent) -> LoadedSportsStandings?,
    onLoadExtraDetails: suspend (SportsEvent) -> LoadedSportsEventExtraDetails?,
) {
    val firstChannelFocusRequester = remember(event.id) { FocusRequester() }
    val displayBroadcasts = event.broadcastsForPresentation()
    val standingsScope = rememberCoroutineScope()
    var standings by remember(event.id) { mutableStateOf<LoadedSportsStandings?>(null) }
    var standingsLoading by remember(event.id) { mutableStateOf(false) }
    var standingsRequested by remember(event.id) { mutableStateOf(false) }
    var extraDetails by remember(event.id) { mutableStateOf<LoadedSportsEventExtraDetails?>(null) }
    var extraDetailsLoading by remember(event.id) { mutableStateOf(false) }
    var extraDetailsRequested by remember(event.id) { mutableStateOf(false) }
    LaunchedEffect(event.id) {
        if (displayBroadcasts.isNotEmpty()) firstChannelFocusRequester.requestFocus()
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false,
    )) {
        Surface(
            modifier = Modifier.padding(24.dp).widthIn(max = 720.dp).fillMaxHeight(0.92f),
            colors = SurfaceDefaults.colors(containerColor = BrowseColors.SurfaceElevated),
            shape = BrowseShapes.Panel,
        ) {
            Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                EventEyebrow(event, event.isLiveAt(nowMillis))
                if (event.usesSportScore) SportScoreLink()
                Text(event.title, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    color = BrowseColors.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(formatEventTime(event, showDate = true), fontSize = 12.sp, color = BrowseColors.TextSecondary)
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.live_sports_channel_matches, event.broadcasts.size),
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = BrowseColors.TextPrimary)
                    val primary = event.preferredLiveBroadcast(nowMillis)
                    if (primary != null && event.withBackups(primary, nowMillis).playbackPlan != null) {
                        Text(stringResource(R.string.live_sports_team_warning), fontSize = 12.sp, color = BrowseColors.TextSecondary)
                    }
                    event.rememberedBroadcast()?.let { broadcast ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.badge_saved), fontSize = 11.sp, color = BrowseColors.Brand)
                            Text(broadcast.channel.name, fontSize = 11.sp, color = BrowseColors.TextSecondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    displayBroadcasts.forEachIndexed { index, broadcast ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SportsChannelButton(
                                channel = broadcast.channel,
                                compact = true,
                                modifier = Modifier.weight(1f).then(
                                    if (index == 0) Modifier.focusRequester(firstChannelFocusRequester) else Modifier),
                                opensGuide = event.guideDestinationFor(broadcast, nowMillis) != null,
                                onClick = { onChooseBroadcast(broadcast) },
                            )
                            broadcast.reminderTarget(nowMillis)?.let { reminderContent(it) }
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(sportsDescriptionForPresentation(event.description).ifBlank { stringResource(R.string.epg_hero_no_program_description) },
                        fontSize = 13.sp, color = BrowseColors.TextSecondary)
                    val teams = event.provenance.teamMetadata?.value.orEmpty()
                    if (teams.isNotEmpty()) {
                        val details = teams.joinToString(" · ") { team ->
                            listOfNotNull(team.shortName?.takeIf(String::isNotBlank), team.country?.takeIf(String::isNotBlank))
                                .joinToString(" · ").ifBlank { team.team.name }
                        }
                        Text(
                            stringResource(R.string.live_sports_team_metadata, details),
                            fontSize = 11.sp,
                            color = BrowseColors.TextSecondary,
                        )
                    }
                    event.provenance.leagueMetadata?.value?.let { league ->
                        val details = listOfNotNull(
                            league.country?.takeIf(String::isNotBlank),
                            league.season?.takeIf(String::isNotBlank),
                        ).joinToString(" · ")
                        if (details.isNotBlank()) Text(
                            stringResource(R.string.live_sports_league_metadata, details),
                            fontSize = 11.sp,
                            color = BrowseColors.TextSecondary,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            stringResource(R.string.live_sports_standings),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = BrowseColors.TextPrimary,
                        )
                        Spacer(Modifier.weight(1f))
                        TvButton(
                            onClick = {
                                if (!standingsLoading) standingsScope.launch {
                                    standingsRequested = true
                                    standingsLoading = true
                                    standings = onLoadStandings(event)
                                    standingsLoading = false
                                }
                            },
                            modifier = Modifier.height(32.dp),
                        ) {
                            Text(stringResource(R.string.live_sports_standings_load), fontSize = 11.sp)
                        }
                    }
                    when {
                        standingsLoading -> Text(
                            stringResource(R.string.live_sports_standings_loading),
                            fontSize = 11.sp,
                            color = BrowseColors.TextSecondary,
                        )
                        standingsRequested && standings == null -> Text(
                            stringResource(R.string.live_sports_standings_unavailable),
                            fontSize = 11.sp,
                            color = BrowseColors.TextSecondary,
                        )
                        standings != null -> SportsStandingsContent(checkNotNull(standings))
                    }
                    if (event.provenance.sources.any { it is com.streamvault.domain.sports.provider.SportsSourceRef.Provider }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                stringResource(R.string.live_sports_extra_details),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = BrowseColors.TextPrimary,
                            )
                            Spacer(Modifier.weight(1f))
                            TvButton(
                                onClick = {
                                    if (!extraDetailsLoading) standingsScope.launch {
                                        extraDetailsRequested = true
                                        extraDetailsLoading = true
                                        extraDetails = onLoadExtraDetails(event)
                                        extraDetailsLoading = false
                                    }
                                },
                                modifier = Modifier.height(32.dp),
                            ) {
                                Text(stringResource(R.string.live_sports_extra_details_load), fontSize = 11.sp)
                            }
                        }
                        when {
                            extraDetailsLoading -> Text(
                                stringResource(R.string.live_sports_extra_details_loading),
                                fontSize = 11.sp,
                                color = BrowseColors.TextSecondary,
                            )
                            extraDetailsRequested && extraDetails == null -> Text(
                                stringResource(R.string.live_sports_extra_details_unavailable),
                                fontSize = 11.sp,
                                color = BrowseColors.TextSecondary,
                            )
                            extraDetails != null -> SportsExtraDetailsContent(checkNotNull(extraDetails))
                        }
                    }
                }
                FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvButton(onClick = onFindAnotherChannel, modifier = Modifier.height(36.dp)) {
                        Text(stringResource(R.string.live_sports_find_another_channel), fontSize = 12.sp)
                    }
                    if (event.rememberedChannelKey != null) {
                        TvButton(onClick = onForgetChoice, modifier = Modifier.height(36.dp)) {
                            Text(stringResource(R.string.live_sports_forget_choice), fontSize = 12.sp)
                        }
                    }
                    TvButton(onClick = onDismiss, modifier = Modifier.height(36.dp)) {
                        Text(stringResource(R.string.hidden_channels_dialog_close), fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SportsExtraDetailsContent(details: LoadedSportsEventExtraDetails) {
    val teamArtwork = details.teamArtwork.distinctBy(LoadedSportsTeamArtwork::teamName)
    if (teamArtwork.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            teamArtwork.forEach { item ->
                ChannelLogoBadge(
                    channelName = item.teamName,
                    logoUrl = item.artwork.uri.toString(),
                    modifier = Modifier.size(46.dp),
                    shape = CircleShape,
                )
            }
        }
    }
    details.statistics?.let { result ->
        if (result.statistics.isNotEmpty()) {
            Text(
                stringResource(R.string.live_sports_statistics),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = BrowseColors.TextPrimary,
            )
            result.statistics.forEach { statistic ->
                val label = statistic.label?.takeIf(String::isNotBlank) ?: statistic.key
                val value = statistic.value?.takeIf(String::isNotBlank) ?: return@forEach
                val teamName = statistic.competitor?.name?.takeIf(String::isNotBlank)
                Text(
                    listOfNotNull(teamName, label, value).joinToString(" · "),
                    fontSize = 11.sp,
                    color = BrowseColors.TextSecondary,
                )
            }
        }
    }
    details.lineups.forEach { lineup ->
        if (lineup.members.isNotEmpty()) {
            Text(
                lineup.team?.name?.takeIf(String::isNotBlank)
                    ?: stringResource(R.string.live_sports_lineups),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = BrowseColors.TextPrimary,
            )
            lineup.members.forEach { member ->
                val detailsText = listOfNotNull(
                    member.position?.takeIf(String::isNotBlank),
                    member.shirtNumber?.takeIf(String::isNotBlank)?.let { "#$it" },
                    if (member.starter == true) stringResource(R.string.live_sports_lineup_starter) else null,
                ).joinToString(" · ")
                Text(
                    listOfNotNull(member.competitor.name, detailsText.takeIf(String::isNotBlank))
                        .joinToString(" · "),
                    fontSize = 11.sp,
                    color = BrowseColors.TextSecondary,
                )
            }
        }
    }
    val attribution = details.attribution
    SportsAttributionLine(
        SportsAttributionCredit(
            sourceName = attribution?.sourceName ?: details.providerName,
            format = attribution?.format ?: ProviderAttributionFormat.SOURCE_NAME,
            sourceUrl = attribution?.sourceUrl,
            licenseUrl = attribution?.licenseUrl,
        ),
        color = BrowseColors.TextSecondary,
    )
}

@Composable
private fun SportsStandingsContent(loaded: LoadedSportsStandings) {
    val standings = loaded.standings
    standings.season?.let { season ->
        Text(
            stringResource(R.string.live_sports_standings_season, season),
            fontSize = 10.sp,
            color = BrowseColors.TextSecondary,
        )
    }
    val groups = standings.groups
    if (groups.isEmpty()) {
        Text(
            stringResource(R.string.live_sports_standings_unavailable),
            fontSize = 11.sp,
            color = BrowseColors.TextSecondary,
        )
    } else {
        groups.forEach { group ->
            group.name?.takeIf(String::isNotBlank)?.let { name ->
                Text(name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = BrowseColors.TextPrimary)
            }
            Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.live_sports_standings_rank),
                        modifier = Modifier.width(30.dp),
                        fontSize = 10.sp,
                        color = BrowseColors.TextSecondary,
                    )
                    Text(
                        stringResource(R.string.live_sports_standings_team),
                        modifier = Modifier.width(152.dp),
                        fontSize = 10.sp,
                        color = BrowseColors.TextSecondary,
                    )
                    group.columns.forEach { column ->
                        Text(
                            localizedTableColumn(column.key) ?: column.label?.takeIf(String::isNotBlank) ?: column.key,
                            modifier = Modifier.width(68.dp),
                            fontSize = 10.sp,
                            color = BrowseColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                group.rows.forEachIndexed { index, row ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            row.rank?.toString() ?: (index + 1).toString(),
                            modifier = Modifier.width(30.dp),
                            fontSize = 11.sp,
                            color = BrowseColors.TextSecondary,
                        )
                        Text(
                            row.competitor.name,
                            modifier = Modifier.width(152.dp),
                            fontSize = 11.sp,
                            color = BrowseColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        group.columns.forEach { column ->
                            Text(
                                row.values[column.key].orEmpty(),
                                modifier = Modifier.width(68.dp),
                                fontSize = 11.sp,
                                color = BrowseColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
    SportsAttributionLine(
        SportsAttributionCredit(
            sourceName = loaded.attribution?.sourceName ?: loaded.providerName,
            format = loaded.attribution?.format ?: ProviderAttributionFormat.SOURCE_NAME,
            sourceUrl = loaded.attribution?.sourceUrl,
            licenseUrl = loaded.attribution?.licenseUrl,
        ),
        color = BrowseColors.TextSecondary.copy(alpha = if (loaded.isStale) 0.65f else 1f),
    )
}

@Composable
private fun localizedTableColumn(key: String): String? = when (key) {
    "intPlayed", "played", "games_played" -> stringResource(R.string.live_sports_table_played)
    "intWin", "won", "wins" -> stringResource(R.string.live_sports_table_won)
    "intDraw", "drawn", "ties" -> stringResource(R.string.live_sports_table_drawn)
    "intLoss", "lost", "losses" -> stringResource(R.string.live_sports_table_lost)
    "intGoalsFor", "goals_for" -> stringResource(R.string.live_sports_table_goals_for)
    "intGoalsAgainst", "goals_against" -> stringResource(R.string.live_sports_table_goals_against)
    "intGoalDifference", "goal_difference" -> stringResource(R.string.live_sports_table_goal_difference)
    "points" -> stringResource(R.string.live_sports_table_points)
    else -> null
}

@Composable
private fun SportsManualChannelPickerDialog(
    event: SportsEvent,
    onDismiss: () -> Unit,
    onSearchChannels: suspend (SportsEvent, String) -> List<SportsBroadcast>,
    onUseForEvent: (SportsBroadcast) -> Unit,
) {
    var query by remember(event.id) { mutableStateOf("") }
    var results by remember(event.id) { mutableStateOf(emptyList<SportsBroadcast>()) }
    var isSearching by remember(event.id) { mutableStateOf(true) }
    var hasRequestedInitialFocus by remember(event.id) { mutableStateOf(false) }
    val searchFocusRequester = remember(event.id) { FocusRequester() }
    val firstResultFocusRequester = remember(event.id) { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(event.id, query) {
        isSearching = true
        if (query.isNotBlank()) delay(200)
        results = onSearchChannels(event, query)
        isSearching = false
    }
    LaunchedEffect(event.id, isSearching, results.size) {
        if (isSearching || hasRequestedInitialFocus) return@LaunchedEffect
        hasRequestedInitialFocus = true
        if (results.isEmpty()) searchFocusRequester.requestFocus()
        else firstResultFocusRequester.requestFocus()
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.68f))
                    .clickable(
                        onClick = onDismiss,
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                    ),
            )
            Surface(
                modifier = Modifier.widthIn(min = 560.dp, max = 900.dp),
                colors = SurfaceDefaults.colors(containerColor = BrowseColors.SurfaceElevated),
                shape = BrowseShapes.Panel,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = stringResource(R.string.live_sports_find_another_channel),
                        style = MaterialTheme.typography.headlineSmall,
                        color = BrowseColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                    if (event.usesSportScore) SportScoreLink()
                    Text(
                        text = event.title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = BrowseColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    SportsProviderCredits(event)
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text(stringResource(R.string.home_search_channels)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(searchFocusRequester)
                            .focusProperties { if (results.isNotEmpty() && !isSearching) down = firstResultFocusRequester }
                            .onPreviewKeyEvent { keyEvent ->
                                if (
                                    keyEvent.type == KeyEventType.KeyDown &&
                                    keyEvent.key == Key.DirectionDown &&
                                    !isSearching && results.isNotEmpty()
                                ) {
                                    keyboardController?.hide()
                                    firstResultFocusRequester.requestFocus()
                                    true
                                } else {
                                    false
                                }
                            },
                    )
                    when {
                        isSearching -> Text(
                            text = stringResource(R.string.home_loading_channels),
                            style = MaterialTheme.typography.bodyMedium,
                            color = BrowseColors.TextSecondary,
                        )
                        results.isEmpty() -> Text(
                            text = stringResource(if (query.isBlank()) R.string.live_sports_no_feed
                                else R.string.live_sports_no_matching_channels),
                            style = MaterialTheme.typography.bodyMedium,
                            color = BrowseColors.TextSecondary,
                        )
                        else -> Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 410.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            results.forEachIndexed { index, broadcast ->
                                TvButton(
                                    onClick = { onUseForEvent(broadcast) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 64.dp)
                                        .then(if (index == 0) Modifier.focusRequester(firstResultFocusRequester) else Modifier),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        ChannelLogoBadge(
                                            channelName = broadcast.channel.name,
                                            logoUrl = broadcast.channel.logoUrl,
                                            modifier = Modifier.size(36.dp),
                                        )
                                        Text(
                                            text = broadcast.channel.name,
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = stringResource(if (broadcast.fallbackMatch?.reasons?.contains(
                                                SportsChannelMatchReason.SUGGESTION) == true) R.string.live_sports_try_station
                                                else R.string.live_sports_use_for_event),
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    TvButton(
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.colors(
                            containerColor = BrowseColors.SurfaceEmphasis,
                            contentColor = BrowseColors.TextPrimary,
                        ),
                    ) {
                        Text(stringResource(R.string.hidden_channels_dialog_close))
                    }
                }
            }
        }
    }
}

@Composable
internal fun LiveBadge() {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color(0xFFD32845))
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(
            text = stringResource(R.string.live_sports_live_badge),
            fontSize = 9.sp,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.7.sp,
        )
    }
}

@Composable
private fun SportsLoadingState() {
    Column(
        modifier = Modifier.fillMaxWidth().heightIn(min = 300.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        CircularProgressIndicator(modifier = Modifier.size(28.dp), color = BrowseColors.Brand, strokeWidth = 2.dp)
        Text(
            text = stringResource(R.string.live_sports_loading),
            style = MaterialTheme.typography.titleLarge,
            color = BrowseColors.TextSecondary,
        )
    }
}

@Composable
private fun SportsEmptyState() {
    Column(
        modifier = Modifier.fillMaxWidth().heightIn(min = 300.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.EmojiEvents,
            contentDescription = null,
            tint = BrowseColors.TextTertiary,
            modifier = Modifier.size(54.dp),
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.live_sports_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            color = BrowseColors.TextPrimary,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.live_sports_empty_message),
            style = MaterialTheme.typography.bodyLarge,
            color = BrowseColors.TextSecondary,
        )
    }
}

@Composable
private fun SportsErrorState(onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().heightIn(min = 300.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.live_sports_error),
            style = MaterialTheme.typography.titleLarge,
            color = BrowseColors.TextPrimary,
        )
        Spacer(Modifier.height(16.dp))
        TvButton(onClick = onRetry) {
            Text(stringResource(R.string.live_sports_retry))
        }
    }
}

@Composable
private fun formatEventTime(event: SportsEvent, showDate: Boolean): String {
    val flags = DateUtils.FORMAT_SHOW_TIME or if (showDate) {
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
    } else {
        0
    }
    if (event.provenance.timing.eventEnd == null && event.provenance.timing.broadcastEnd == null) {
        return DateUtils.formatDateTime(LocalContext.current, event.startTime, flags)
    }
    return DateUtils.formatDateRange(LocalContext.current, event.startTime, event.endTime, flags)
}
