package com.activetrainer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.activetrainer.game.Studio
import com.activetrainer.game.peopleLabel

/** How many people can take part in a session, up to [limit], as on the TV's session cards. */
@Composable
internal fun PeopleBadge(limit: Int, modifier: Modifier = Modifier) {
    val color = if (limit <= 1) Studio.CALM else Studio.ACCENT
    Row(
        modifier
            .background(Color(color).copy(alpha = 0.18f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Canvas(Modifier.size(width = Studio.peopleWidth(limit, ICON_DP).dp, height = ICON_DP.dp)) {
            drawIntoCanvas { Studio.people(it.nativeCanvas, limit, 0f, 0f, size.height, color) }
        }
        Text(peopleLabel(limit), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

private const val ICON_DP = 14f
