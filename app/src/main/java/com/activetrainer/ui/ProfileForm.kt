package com.activetrainer.ui

import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.activetrainer.i18n.tr

/** Only full-screen phones should rotate. A null request leaves the window under system control. */
internal fun profileOrientation(smallestWidthDp: Int, inMultiWindow: Boolean): Int? =
    if (smallestWidthDp < 600 && !inMultiWindow) ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT else null

/** The wizard and editor share one temporary orientation and keep the actions outside the scrolling content. */
@Composable
internal fun ProfileForm(
    onBack: () -> Unit,
    action: String,
    onAction: () -> Unit,
    error: String?,
    enabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onBack)
    val activity = requireNotNull(LocalActivity.current)
    val orientation = profileOrientation(LocalConfiguration.current.smallestScreenWidthDp, activity.isInMultiWindowMode)
    if (orientation != null) {
        DisposableEffect(activity, orientation) {
            val previous = activity.requestedOrientation
            activity.requestedOrientation = orientation
            onDispose { activity.requestedOrientation = previous }
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            content()
            // Keep validation visible even when the keyboard has scrolled a field off screen.
            AnimatedVisibility(visible = error != null) {
                Text(
                    error.orEmpty(), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
            }
            Row(
                Modifier.widthIn(max = 640.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val padding = PaddingValues(horizontal = 8.dp, vertical = 12.dp)
                OutlinedButton(onClick = onBack, modifier = Modifier.weight(2f).heightIn(min = 52.dp), contentPadding = padding) {
                    Text(tr("Back", "بازگشت"), maxLines = 1)
                }
                Button(onClick = onAction, enabled = enabled, modifier = Modifier.weight(3f).heightIn(min = 52.dp), contentPadding = padding) {
                    Text(action, maxLines = 1)
                }
            }
        }
    }
}
