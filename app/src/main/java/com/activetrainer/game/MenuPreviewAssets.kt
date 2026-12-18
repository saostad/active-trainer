package com.activetrainer.game

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.activetrainer.ActiveTrainerApp
import java.io.IOException

internal class MenuPreviewAssets(private val app: ActiveTrainerApp) {
    private val thumbs = mutableMapOf<GameKind, Bitmap?>()
    private val figures = mutableMapOf<GameKind, Bitmap?>()
    private var fullKind: GameKind? = null
    private var full: Bitmap? = null

    fun thumb(kind: GameKind): Bitmap? {
        if (kind !in thumbs) thumbs[kind] = decode(kind, sampleSize = 2)
        return thumbs[kind]
    }

    fun figure(kind: GameKind): Bitmap? {
        if (kind !in figures) figures[kind] = loadFigure(kind)
        return figures[kind]
    }

    private fun loadFigure(kind: GameKind): Bitmap? {
        val path = "menu/${kind.name.lowercase()}.webp"
        val bitmap = try {
            app.assets.open(path).use(BitmapFactory::decodeStream)
        } catch (e: IOException) {
            app.notices.error(
                "menu-figure-io-${kind.name}", "Could not load the figure for ${kind.title}.",
                "menu", "open preview figure", e, mapOf("session" to kind.name),
            )
            null
        }
        if (bitmap == null) {
            app.notices.fallback(
                "menu-figure-${kind.name}",
                "${kind.title} is showing a flat preview.", "menu", "load preview figure",
                "missing or invalid bitmap", "preview image only", mapOf("session" to kind.name),
            )
        }
        return bitmap
    }

    fun full(kind: GameKind): Bitmap? {
        if (fullKind != kind) {
            full = decode(kind, sampleSize = 1)
            fullKind = kind
        }
        return full
    }

    private fun decode(kind: GameKind, sampleSize: Int): Bitmap? {
        val name = "${kind.name.lowercase()}.webp"
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bitmap = try {
            app.assets.open("menu_previews/$name").use { BitmapFactory.decodeStream(it, null, options) }
        } catch (e: IOException) {
            app.notices.error(
                "menu-preview-io-$name", "Could not load the ${kind.title} preview.",
                "menu", "open session preview", e, mapOf("asset" to name),
            )
            null
        }
        if (bitmap == null) {
            app.notices.fallback(
                "menu-preview-$name", "Some cards are showing their emblem instead of a preview.",
                "menu", "load session preview", "missing or invalid bitmap", "emblem art", mapOf("asset" to name),
            )
        }
        return bitmap
    }
}
