package com.activetrainer.game.figure

import com.activetrainer.settings.DemoCoach
import java.io.File

/** The coaches as the app ships them, each file read once for all the tests. */
internal object Coaches {
    private val whole = HashMap<DemoCoach, FigureAsset>()
    private val dressed = HashMap<Pair<DemoCoach, Outfit>, FigureAsset>()

    fun file(coach: DemoCoach) = File("src/main/assets/${DemoFigure.assetOf(coach)}")
    fun whole(coach: DemoCoach) = whole.getOrPut(coach) { file(coach).inputStream().use(FigureAsset::read) }
    fun wearing(coach: DemoCoach, outfit: Outfit = Outfit.BAREFOOT) = dressed.getOrPut(coach to outfit) { whole(coach).wearing(outfit) }
}
