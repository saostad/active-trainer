package com.activetrainer.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.activetrainer.app
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr

internal fun needsDoctorText() = tr(
    "The heart programme starts once a doctor allows it. Record that in the profile.",
    "برنامهٔ قلب بعد از اجازهٔ پزشک شروع می‌شود. این اجازه را در پروفایل ثبت کنید.",
)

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
