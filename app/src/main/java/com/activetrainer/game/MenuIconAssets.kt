package com.activetrainer.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.activetrainer.ActiveTrainerApp
import java.io.IOException

internal object MenuIconAssets {
    private val FILES = mapOf(
        GameKind.YOGA_TRAINER to "yoga_trainer.webp",
        GameKind.YOGA_FLOW to "yoga_flow.webp",
        GameKind.MORNING_WORKOUT to "morning_workout.webp",
        GameKind.DESK_RELIEF to "desk_relief.webp",
    )
    private var cachedContext: Context? = null
    private var cached: Map<GameKind, Bitmap> = emptyMap()

    fun icon(context: Context?, kind: GameKind): Bitmap? {
        val appCtx = context?.applicationContext ?: return null
        synchronized(this) {
            if (cachedContext !== appCtx) {
                cached = FILES.mapNotNull { (k, name) -> decode(appCtx, name)?.let { k to it } }.toMap()
                cachedContext = appCtx
            }
            return cached[kind]
        }
    }

    private fun decode(context: Context, name: String): Bitmap? {
        val notices = (context as? ActiveTrainerApp)?.notices
        val bitmap = try {
            context.assets.open("menu/$name").use(BitmapFactory::decodeStream)
        } catch (e: IOException) {
            notices?.error(
                "menu-icon-$name",
                "Some menu art could not load. Reinstall Active Trainer to restore it.",
                "menu", "Could not open menu artwork", e, mapOf("asset" to name),
            )
            null
        }
        if (bitmap == null) {
            notices?.fallback(
                "menu-icon-fallback-$name",
                "The menu is using simplified artwork.",
                "menu", "load menu artwork", "missing or invalid bitmap", "vector emblem", mapOf("asset" to name),
            )
        }
        return bitmap
    }
}
