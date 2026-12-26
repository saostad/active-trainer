package com.activetrainer.ui

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.activetrainer.app
import com.activetrainer.i18n.tr
import com.activetrainer.trainer.ProfilePhotos
import com.activetrainer.trainer.UserProfile
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facedetector.FaceDetector
import kotlin.math.max
import kotlin.math.min

/** The person's photo in a round frame, or their initials; [picture] is one that was just picked. */
@Composable
internal fun ProfileAvatar(profile: UserProfile, size: Dp, modifier: Modifier = Modifier, picture: Bitmap? = null) {
    val photos = LocalContext.current.app.photos
    val photo = picture ?: remember(profile.photo) { photos.load(profile.photo) }
    val accent = Color(profile.avatarColor)
    Box(
        modifier.size(size).clip(CircleShape).background(accent.copy(alpha = 0.22f)).border(2.dp, accent, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (photo != null) {
            Image(remember(photo) { photo.asImageBitmap() }, profile.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            val initials = with(LocalDensity.current) { (size * 0.38f).toSp() }
            Text(profile.initials, color = accent, fontWeight = FontWeight.Bold, fontSize = initials, maxLines = 1)
        }
    }
}

/** The square cut out of a [width] × [height] picture: its middle and its side, in the picture's pixels. */
internal data class PhotoCrop(val x: Float, val y: Float, val side: Float) {
    /** The same square, no larger than the picture, not too small to look sharp, and all within the picture. */
    fun within(width: Int, height: Int): PhotoCrop {
        val largest = min(width, height).toFloat()
        val side = side.coerceIn(min(MIN_SIDE, largest), largest)
        return PhotoCrop(x.coerceIn(side / 2f, width - side / 2f), y.coerceIn(side / 2f, height - side / 2f), side)
    }

    companion object {
        private const val MIN_SIDE = 160f

        /** Around a face [size] wide with its middle at [x], [y], with the head and shoulders in it; the whole width without a face. */
        fun around(x: Float?, y: Float?, size: Float, width: Int, height: Int): PhotoCrop =
            (if (x == null || y == null) PhotoCrop(width / 2f, height / 2f, min(width, height).toFloat()) else PhotoCrop(x, y, size * 2.2f)).within(width, height)
    }
}

/** Reads the picture at [uri], upright and small enough to work with. Throws when it cannot be read. */
internal fun readPicture(resolver: ContentResolver, uri: Uri): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = MAX_PICTURE.toFloat() / max(info.size.width, info.size.height)
        if (scale < 1f) decoder.setTargetSize(max(1, (info.size.width * scale).toInt()), max(1, (info.size.height * scale).toInt()))
    }

/** Finds the largest face, on this device, to start the cut-out there; without one it starts in the middle. */
internal fun faceCrop(context: Context, picture: Bitmap): PhotoCrop {
    val face = try {
        FaceDetector.createFromOptions(
            context,
            FaceDetector.FaceDetectorOptions.builder().setBaseOptions(BaseOptions.builder().setModelAssetPath("blaze_face_short_range.tflite").build())
                .setRunningMode(RunningMode.IMAGE).build(),
        ).use { it.detect(BitmapImageBuilder(picture).build()) }.detections().map { it.boundingBox() }.maxByOrNull { it.width() }
    } catch (e: RuntimeException) {
        context.app.notices.fallback(
            "face-finder", tr("The face was not found by itself. Move the photo into place.", "چهره خودکار پیدا نشد. عکس را خودتان جابه‌جا کنید."),
            "profile", "find the face in a profile photo", e.message ?: e.javaClass.simpleName, "start in the middle",
        )
        null
    }
    return PhotoCrop.around(face?.centerX(), face?.centerY(), face?.width() ?: 0f, picture.width, picture.height)
}

private fun cutOut(picture: Bitmap, crop: PhotoCrop): Bitmap {
    val out = Bitmap.createBitmap(ProfilePhotos.SIDE, ProfilePhotos.SIDE, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(out).drawBitmap(picture, crop.onto(ProfilePhotos.SIDE.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
    return out
}

/** Places the picture so that the crop fills a square with this [side]. */
private fun PhotoCrop.onto(side: Float) = Matrix().apply {
    val scale = side / this@onto.side
    setScale(scale, scale)
    postTranslate(side / 2f - x * scale, side / 2f - y * scale)
}

/** Lets the person move and enlarge [picture] in the round frame it will be shown in. */
@Composable
internal fun PhotoCropDialog(picture: Bitmap, start: PhotoCrop, onDone: (Bitmap) -> Unit, onCancel: () -> Unit) {
    var crop by remember(picture) { mutableStateOf(start) }
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    Dialog(onDismissRequest = onCancel) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(tr("Move and zoom the photo", "عکس را جابه‌جا و بزرگ کنید"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Canvas(
                    Modifier.size(230.dp).clip(CircleShape).background(Color.Black).pointerInput(picture) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val perPixel = crop.side / size.width
                            crop = PhotoCrop(crop.x - pan.x * perPixel, crop.y - pan.y * perPixel, crop.side / zoom).within(picture.width, picture.height)
                        }
                    },
                ) {
                    drawIntoCanvas { it.nativeCanvas.drawBitmap(picture, crop.onto(size.width), paint) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onCancel) { Text(tr("Cancel", "انصراف"), maxLines = 1) }
                    Button(onClick = { onDone(cutOut(picture, crop)) }) { Text(tr("Use photo", "همین خوب است"), maxLines = 1) }
                }
            }
        }
    }
}

private const val MAX_PICTURE = 1600
