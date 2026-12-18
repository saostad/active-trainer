package com.activetrainer.game

import android.content.Context
import android.graphics.Typeface
import com.activetrainer.ActiveTrainerApp
import com.activetrainer.R
import com.activetrainer.i18n.AppLocale

/**
 * The app's type faces for Canvas drawing:
 * - English: Inter (regular, medium, semibold) and Inter Display for large titles and numbers.
 * - Persian: Vazirmatn (regular, semibold, bold).
 * Loads once per process. Until [load] runs (and in JVM unit tests) the system faces stand in.
 */
internal object DisplayFont {
    @Volatile private var interRegular: Typeface? = null
    @Volatile private var interMedium: Typeface? = null
    @Volatile private var interSemiBold: Typeface? = null
    @Volatile private var interDisplay: Typeface? = null
    @Volatile private var persianRegular: Typeface? = null
    @Volatile private var persianSemiBold: Typeface? = null
    @Volatile private var persianBold: Typeface? = null
    @Volatile private var failureReported = false

    /** The display face for the current language, or null before [load] has run (unit tests). */
    val loaded: Typeface?
        get() = if (AppLocale.isPersian) persianBold else interDisplay

    /** Large titles and numbers. */
    val display: Typeface
        get() = if (AppLocale.isPersian) persianBold ?: Typeface.DEFAULT_BOLD else interDisplay ?: Typeface.DEFAULT_BOLD

    /** Emphasised UI text: labels, buttons, values. */
    val uiBold: Typeface
        get() = if (AppLocale.isPersian) persianSemiBold ?: Typeface.DEFAULT_BOLD else interSemiBold ?: Typeface.DEFAULT_BOLD

    /** Secondary emphasis: captions and cues. */
    val uiMedium: Typeface
        get() = if (AppLocale.isPersian) persianSemiBold ?: Typeface.DEFAULT else interMedium ?: Typeface.DEFAULT

    /** Body text. */
    val uiRegular: Typeface
        get() = if (AppLocale.isPersian) persianRegular ?: Typeface.DEFAULT else interRegular ?: Typeface.DEFAULT

    /** Resolves [preferred] for Canvas drawing so Persian always uses a Persian-capable face. */
    fun resolve(preferred: Typeface? = null, display: Boolean = false): Typeface {
        if (display) return this.display
        if (AppLocale.isPersian) {
            return if (preferred === persianRegular || preferred === interRegular) uiRegular else uiBold
        }
        return when {
            preferred == null || preferred === Typeface.DEFAULT_BOLD -> uiBold
            preferred === Typeface.DEFAULT -> uiRegular
            else -> preferred
        }
    }

    fun load(context: Context?): Typeface? {
        val app = context?.applicationContext ?: return loaded
        synchronized(this) {
            val missing = mutableListOf<String>()
            fun font(id: Int, name: String): Typeface? = try {
                app.resources.getFont(id)
            } catch (e: RuntimeException) {
                missing += name
                null
            }
            if (interRegular == null) interRegular = font(R.font.inter_regular, "inter_regular")
            if (interMedium == null) interMedium = font(R.font.inter_medium, "inter_medium")
            if (interSemiBold == null) interSemiBold = font(R.font.inter_semibold, "inter_semibold")
            if (interDisplay == null) interDisplay = font(R.font.inter_display_semibold, "inter_display_semibold")
            if (persianRegular == null) persianRegular = font(R.font.vazirmatn_regular, "vazirmatn_regular")
            if (persianSemiBold == null) persianSemiBold = font(R.font.vazirmatn_semibold, "vazirmatn_semibold")
            if (persianBold == null) persianBold = font(R.font.vazirmatn_bold, "vazirmatn_bold")
            if (missing.isNotEmpty() && !failureReported) {
                failureReported = true
                (app as? ActiveTrainerApp)?.notices?.fallback(
                    key = "display-font",
                    userMessage = com.activetrainer.i18n.tr(
                        "Some text is using the system font. Reinstall Active Trainer to restore the app's lettering.",
                        "بخشی از متن‌ها با فونت سیستم نمایش داده می‌شود. برای بازگردانی فونت برنامه، آن را دوباره نصب کنید.",
                    ),
                    area = "fonts",
                    attempted = "load bundled fonts",
                    reason = "font resources missing",
                    fallback = "system faces",
                    context = mapOf("missing" to missing.joinToString()),
                )
            }
            return loaded
        }
    }
}
