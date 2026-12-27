package com.streamvault.feature.live.sports

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Text
import com.streamvault.core.ui.image.ChannelLogoBadge
import com.streamvault.core.ui.interaction.TvClickableSurface

private val mosaicShape = RoundedCornerShape(12.dp)
private val night = Color(0xFF101626)
private val secondaryInk = Color(0xFFE2E9F5)

private fun Modifier.arena(left: Color, right: Color) = drawWithCache {
    val w = size.width
    val h = size.height
    val fill = Brush.horizontalGradient(listOf(lerp(night, left, .52f), night, lerp(night, right, .50f)))
    val shade = Brush.verticalGradient(listOf(night.copy(.34f), Color.Transparent, night.copy(.6f)))
    val rim = Color.White.copy(alpha = .11f)
    val thin = Stroke(1.dp.toPx())
    onDrawBehind {
        drawRect(fill)
        // Grandstand and pitch lines stay behind the score and never require a background download.
        repeat(3) { tier ->
            drawArc(rim, 0f, 180f, false, Offset(-w * .12f, h * (-.44f + tier * .055f)),
                Size(w * 1.24f, h), style = thin)
        }
        drawLine(rim, Offset(0f, h * .69f), Offset(w, h * .69f), thin.width)
        drawOval(rim, Offset(w * .41f, h * .76f), Size(w * .18f, h * .17f), style = thin)
        drawLine(rim, Offset(w / 2, h * .69f), Offset(w / 2, h), thin.width)
        drawRect(shade)
    }
}

@Composable
private fun RowScope.MosaicTeam(team: SportsCompetitor, mark: TeamMark?) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        ChannelLogoBadge(
            channelName = team.displayName,
            logoUrl = team.logoUrl?.takeIf(String::isNotBlank) ?: mark?.url,
            modifier = Modifier.size(46.dp),
            shape = CircleShape,
            contentPadding = PaddingValues(4.dp),
            backgroundColor = Color(0xFFF6F8FD),
            textColor = night,
            textStyle = TextStyle(fontSize = 15.sp),
        )
        Text(team.displayName, color = Color.White, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, fontSize = 14.sp, lineHeight = 16.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun SportsMosaicCard(
    sport: SportType,
    first: SportsCompetitor,
    second: SportsCompetitor,
    league: String,
    isLive: Boolean,
    timing: String,
    score: String?,
    hint: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    credits: @Composable () -> Unit = {},
) {
    val left = remember(sport, first.displayName) { SportsTeamMarks.find(sport, first.displayName) }
    val right = remember(sport, second.displayName) { SportsTeamMarks.find(sport, second.displayName) }
    val leftColor = left?.let { Color(it.rgb or 0xFF000000.toInt()) } ?: Color(0xFF375DA6)
    val rightColor = right?.let { Color(it.rgb or 0xFF000000.toInt()) } ?: Color(0xFF0D8588)
    TvClickableSurface(
        onClick = onClick, onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(mosaicShape),
        border = sportsCardBorder(mosaicShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
    ) {
        Column(Modifier.fillMaxWidth().clip(mosaicShape).arena(leftColor, rightColor)
            .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 19.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                if (isLive) LiveBadge()
                Text(league, modifier = Modifier.weight(1f), color = secondaryInk, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (timing.isNotBlank()) Text(timing, modifier = Modifier.widthIn(max = 155.dp),
                    color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                MosaicTeam(first, left)
                Text(score ?: "–", modifier = Modifier.widthIn(min = 38.dp, max = 122.dp).padding(bottom = 18.dp),
                    color = Color.White, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold,
                    fontSize = if ((score?.length ?: 0) > 9) 15.sp else 25.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                MosaicTeam(second, right)
            }
            Text(hint, color = secondaryInk, fontSize = 11.sp, lineHeight = 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            credits()
        }
    }
}
