package com.activetrainer.trainer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.activetrainer.core.NoticeCenter
import com.activetrainer.i18n.tr
import java.io.File
import java.io.IOException
import java.util.UUID

/** The pictures of the people with a profile, square, in the app's own [folder]; they never leave this device. */
class ProfilePhotos(private val folder: File, private val notices: NoticeCenter) {
    private val cache = LruCache<String, Bitmap>(CACHED)
    private val broken = HashSet<String>()

    /** The picture stored as [name]; null, with a notice, when it cannot be read, so the initials are shown. */
    @Synchronized
    fun load(name: String?): Bitmap? {
        if (name == null || name in broken) return null
        cache.get(name)?.let { return it }
        val picture = BitmapFactory.decodeFile(File(folder, name).path)
        if (picture != null) return picture.also { cache.put(name, it) }
        broken += name
        notices.fallback(
            "profile-photo", tr("A profile photo could not be read, so the initials are shown.", "یک عکس پروفایل خوانده نشد؛ حرف اول نام نشان داده می‌شود."),
            "profile", "read profile photo", "missing or damaged file", "initials",
        )
        return null
    }

    /** Stores [picture] and returns its name, or null, with a notice, when it could not be stored. */
    fun save(picture: Bitmap): String? {
        val name = "${UUID.randomUUID()}.jpg"
        val file = File(folder, name)
        try {
            if (!folder.isDirectory && !folder.mkdirs()) throw IOException("cannot create ${folder.name}")
            file.outputStream().use { if (!picture.compress(Bitmap.CompressFormat.JPEG, QUALITY, it)) throw IOException("JPEG encoder failed") }
        } catch (e: IOException) {
            file.delete()
            notices.error("profile-photo", tr("The photo could not be saved.", "ذخیرهٔ عکس ممکن نشد."), "profile", "photo save failed", e)
            return null
        }
        cache.put(name, picture)
        return name
    }

    fun delete(name: String) {
        cache.remove(name)
        val file = File(folder, name)
        if (file.exists() && !file.delete()) {
            notices.error("profile-photo", tr("An old photo could not be deleted.", "حذف عکس قبلی ممکن نشد."), "profile", "photo delete failed")
        }
    }

    companion object {
        /** The side of a stored picture, sharp enough for the TV. */
        const val SIDE = 640
        private const val QUALITY = 90
        private const val CACHED = 8
    }
}
