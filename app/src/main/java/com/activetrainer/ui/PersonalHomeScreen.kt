package com.activetrainer.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.activetrainer.app
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.trainer.AdaptationOutcome
import com.activetrainer.trainer.PlannedWorkout
import com.activetrainer.trainer.UserProfile

/** The start page for someone who likes it big and simple: who they are, what is planned, and one button to start. */
@Composable
internal fun PersonalHomeScreen(
    profile: UserProfile,
    todayPlan: PlannedWorkout,
    daysThisWeek: Int,
    lastAdaptation: AdaptationOutcome?,
    onStart: () -> Unit,
    onSessions: () -> Unit,
    onDetails: () -> Unit,
    onEditProfile: () -> Unit,
    onSwitchProfile: () -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Row(
            Modifier.fillMaxSize().displayCutoutPadding().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.width(200.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ProfileAvatar(profile, 180.dp)
                Text(
                    tr("This week: $daysThisWeek of ${profile.daysPerWeek}", "این هفته: ${AppLocale.num(daysThisWeek)} از ${AppLocale.num(profile.daysPerWeek)}"),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                )
                OutlinedButton(onClick = onSwitchProfile) { Text(tr("Someone else", "نفر دیگر"), maxLines = 1) }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    tr("Hello ${profile.name}", "سلام ${profile.name}"),
                    style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                lastAdaptation?.adaptationNote?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (profile.needsDoctor) {
                    Text(needsDoctorText(), style = MaterialTheme.typography.titleLarge, color = WarningColor)
                    BigButton(tr("Open profile", "باز کردن پروفایل"), onEditProfile)
                } else {
                    Text(
                        tr("Today: about ${todayPlan.estimatedMinutes} min", "تمرین امروز: حدود ${AppLocale.num(todayPlan.estimatedMinutes)} دقیقه"),
                        style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold,
                    )
                    todayPlan.coachNotes.forEach { Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    BigButton(tr("Start", "شروع"), onStart)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for ((label, action) in listOf(tr("Other sessions", "تمرین‌های دیگر") to onSessions, tr("Progress", "پیشرفت من") to onDetails)) {
                        OutlinedButton(onClick = action, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                            Text(label, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

internal fun needsDoctorText() = tr(
    "The heart programme starts once a doctor allows it. Record that in the profile.",
    "برنامهٔ قلب بعد از اجازهٔ پزشک شروع می‌شود. این اجازه را در پروفایل ثبت کنید.",
)

@Composable
private fun BigButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp),
        shape = RoundedCornerShape(24.dp),
        contentPadding = PaddingValues(16.dp),
    ) { Text(label, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 1) }
}

/** Opens the phone's dialler with [number]; the person presses call there. */
@Composable
internal fun EmergencyCallButton(number: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Button(
        onClick = { dial(context, number) },
        modifier = modifier.heightIn(min = 72.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onPrimary),
    ) {
        Text(
            tr("Call $number", "تماس با ${AppLocale.digits(number)}"),
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1, textAlign = TextAlign.Center,
        )
    }
}

private fun dial(context: Context, number: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
    } catch (e: ActivityNotFoundException) {
        context.app.notices.error(
            "dial", tr("This device cannot make calls. Call $number from another phone.", "این دستگاه تماس نمی‌گیرد. با گوشی دیگری به ${AppLocale.digits(number)} زنگ بزنید."),
            "emergency", "no dialler", e,
        )
    }
}
