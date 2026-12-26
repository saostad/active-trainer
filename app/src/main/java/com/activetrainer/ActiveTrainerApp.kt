package com.activetrainer

import android.app.Application
import android.content.Context
import com.activetrainer.audio.SoundFx
import com.activetrainer.core.NoticeCenter
import com.activetrainer.game.DisplayFont
import com.activetrainer.game.figure.DemoFigure
import com.activetrainer.game.GameEngine
import com.activetrainer.game.GameProgressRepository
import com.activetrainer.settings.PlayStatsRepository
import com.activetrainer.settings.SettingsRepository
import com.activetrainer.trainer.SqliteTrainerPersistence
import com.activetrainer.trainer.TrainerRepository
import com.activetrainer.trainer.TrainerService

class ActiveTrainerApp : Application() {
    lateinit var notices: NoticeCenter
        private set
    lateinit var settings: SettingsRepository
        private set
    lateinit var progress: GameProgressRepository
        private set
    lateinit var playStats: PlayStatsRepository
        private set
    lateinit var trainer: TrainerService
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
        DemoFigure.load(this, notices, settings.settings.value.coach)
        progress = GameProgressRepository(this)
        playStats = PlayStatsRepository(this, notices)
        trainer = TrainerService(TrainerRepository(SqliteTrainerPersistence(this, notices)))
        sound = SoundFx(this, notices)
        engine = GameEngine(settings, sound, notices, progress, playStats, trainer)
    }
}

val Context.app: ActiveTrainerApp get() = applicationContext as ActiveTrainerApp
