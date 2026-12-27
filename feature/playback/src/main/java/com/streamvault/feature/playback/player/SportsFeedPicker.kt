package com.streamvault.feature.playback.player

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.streamvault.core.ui.design.BrowseColors
import com.streamvault.core.ui.design.contentOnColor
import com.streamvault.core.ui.interaction.TvButton
import com.streamvault.feature.playback.R

@Composable
internal fun SportsFeedPicker(
    session: SportsFeedSession,
    focus: FocusRequester,
    onInteraction: () -> Unit,
    dismiss: () -> Unit,
) {
    val active = session.activeId ?: return
    val choices = session.choices(System.currentTimeMillis())
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(session.plan.matchTitle, modifier = Modifier.weight(1f), color = BrowseColors.TextPrimary,
                fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.player_channel_list_title, choices.size),
                color = BrowseColors.TextSecondary, fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            choices.forEachIndexed { index, feed ->
                val current = feed.id == active
                TvButton(
                    onClick = {
                        if (!current) session.requests.trySend(feed.id)
                        dismiss()
                    },
                    modifier = Modifier.then(if (current) Modifier.focusRequester(focus) else Modifier)
                        .onFocusChanged { if (it.isFocused) onInteraction() }
                        .semantics { selected = current }
                        .height(36.dp).widthIn(max = 295.dp),
                    colors = ButtonDefaults.colors(
                        containerColor = if (current) BrowseColors.BrandMuted else BrowseColors.SurfaceEmphasis,
                        contentColor = BrowseColors.TextPrimary,
                        focusedContainerColor = BrowseColors.BrandStrong,
                        focusedContentColor = contentOnColor(BrowseColors.BrandStrong),
                    ),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 5.dp),
                ) {
                    if (current) Icon(Icons.Default.Check, null, Modifier.size(16.dp))
                    else Text((index + 1).toString(), fontSize = 12.sp)
                    Spacer(Modifier.width(7.dp))
                    Text(feed.name, fontSize = 12.sp, maxLines = 1, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.basicMarquee())
                }
            }
        }
    }
}
