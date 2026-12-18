package com.activetrainer

import android.app.Application
import android.content.Context
import com.activetrainer.audio.SoundFx
import com.activetrainer.core.NoticeCenter
import com.activetrainer.game.DisplayFont
import com.activetrainer.game.GameEngine
import com.activetrainer.game.GameProgressRepository
import com.activetrainer.game.MenuPreviewAssets
import com.activetrainer.settings.PlayStatsRepository
import com.activetrainer.settings.SettingsRepository

class ActiveTrainerApp : Application() {
    internal val menuPreviews by lazy { MenuPreviewAssets(this) }
    lateinit var notices: NoticeCenter
        private set
    lateinit var settings: SettingsRepository
        private set
    lateinit var progress: GameProgressRepository
        private set
    lateinit var playStats: PlayStatsRepository
        private set
    lateinit var sound: SoundFx
        private set
    lateinit var engine: GameEngine
        private set

    override fun onCreate() {
        super.onCreate()
        notices = NoticeCenter()
        DisplayFont.load(this)
        settings = SettingsRepository(this, notices)
        progress = GameProgressRepository(this)
        playStats = PlayStatsRepository(this)
        sound = SoundFx(this, notices)
        engine = GameEngine(settings, sound, notices, progress, this, playStats)
    }
}

val Context.app: ActiveTrainerApp get() = applicationContext as ActiveTrainerApp
