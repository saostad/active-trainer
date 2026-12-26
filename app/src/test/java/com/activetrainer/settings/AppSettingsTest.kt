package com.activetrainer.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {
    @Test
    fun defaultsAreValid() {
        assertEquals(emptyList<String>(), AppSettings().validationErrors())
    }

    @Test
    fun outOfRangeValuesAreRejected() {
        assertTrue(AppSettings(maxPlayers = 9).validationErrors().single().contains("Participants at once"))
        assertNotNull(SettingSpecs.poseTolerancePercent.validate(Float.NaN))
        assertNull(SettingSpecs.poseTolerancePercent.validate(30f))
    }

    @Test
    fun defaultsSitInsideTheirRanges() {
        val d = AppSettings()
        SettingSpecs.all.forEach { spec ->
            val v = spec.read(d)
            assertTrue("${spec.key} default $v outside ${spec.min}..${spec.max}", v in spec.min..spec.max)
        }
    }

    @Test
    fun everySpecIsInTheListThatIsSavedAndValidated() {
        // A group left out of `all` shows on the Settings page but forgets what was chosen.
        val groups = SettingSpecs::class.java.declaredMethods.filter { it.name.startsWith("get") && it.parameterCount == 0 }.map { it.invoke(SettingSpecs) }
        val specs = groups.flatMap { if (it is List<*>) it else listOf(it) }.filterIsInstance<NumberSpec>()
        assertTrue(specs.size >= SettingSpecs.all.size)
        assertEquals(emptyList<String>(), (specs - SettingSpecs.all.toSet()).map { it.key }.distinct())
        assertEquals(SettingSpecs.all.size, SettingSpecs.all.map { it.key }.toSet().size)
    }

    @Test
    fun snapRoundsToStepAndClamps() {
        assertEquals(30f, SettingSpecs.poseTolerancePercent.snap(31f), 1e-4f)
        assertEquals(45f, SettingSpecs.poseTolerancePercent.snap(999f), 1e-4f)
        assertEquals(15f, SettingSpecs.poseTolerancePercent.snap(2f), 1e-4f)
    }

    @Test
    fun specWriteRoundTrips() {
        SettingSpecs.all.forEach { spec ->
            val written = spec.write(AppSettings(), spec.max)
            assertEquals(spec.key, spec.max, spec.read(written), 1e-4f)
        }
    }

    @Test
    fun poseBackendAndHeavyModelAndNpuOptionsExist() {
        val defaults = AppSettings()
        assertEquals(PoseBackend.MEDIAPIPE, defaults.poseBackend)
        assertTrue(PoseModel.entries.contains(PoseModel.HEAVY))
        assertTrue(Processor.entries.contains(Processor.NPU))
        assertEquals(
            setOf(PoseBackend.MEDIAPIPE, PoseBackend.YOLO26_LITERT),
            PoseBackend.entries.toSet(),
        )
    }

    @Test
    fun idleAutoCloseDefaultsToTenMinutesAndSupportsOffToThirtyMinutes() {
        val defaults = AppSettings()
        assertEquals(10, defaults.idleAutoCloseMinutes)
        assertEquals("Off", SettingSpecs.idleAutoCloseMinutes.display(0f))
        assertEquals("10 min", SettingSpecs.idleAutoCloseMinutes.display(10f))
        assertNull(SettingSpecs.idleAutoCloseMinutes.validate(0f))
        assertNull(SettingSpecs.idleAutoCloseMinutes.validate(30f))
        assertNotNull(SettingSpecs.idleAutoCloseMinutes.validate(-1f))
        assertNotNull(SettingSpecs.idleAutoCloseMinutes.validate(31f))
    }

    @Test
    fun detectionDepthDefaultsTo65AndMapsToMonotonicTorsoThreshold() {
        val defaults = AppSettings()
        assertEquals(65, defaults.detectionDepthPercent)
        assertEquals(0f, defaults.copy(detectionDepthPercent = 100).minPlayerTorsoHeight, 1e-4f)
        assertTrue(defaults.minPlayerTorsoHeight > 0.10f)
        assertTrue(
            defaults.copy(detectionDepthPercent = 35).minPlayerTorsoHeight >
                defaults.copy(detectionDepthPercent = 80).minPlayerTorsoHeight,
        )
        assertNull(SettingSpecs.detectionDepthPercent.validate(15f))
        assertNull(SettingSpecs.detectionDepthPercent.validate(100f))
        assertNotNull(SettingSpecs.detectionDepthPercent.validate(10f))
        assertNotNull(SettingSpecs.detectionDepthPercent.validate(105f))
    }

    @Test
    fun prioritizeSmallerBodiesDefaultsToTrue() {
        assertTrue(AppSettings().prioritizeSmallerBodies)
    }

    @Test
    fun playZoneGuidesAreActiveByDefaultAndClosestLimitValidatesCorrectly() {
        val defaults = AppSettings()
        assertFalse(defaults.showPlayerDividerLines)
        assertFalse(defaults.showDepthZoneGuides)
        assertEquals(20, defaults.closestDepthPercent)
        assertEquals("Off", SettingSpecs.closestDepthPercent.display(0f))
        assertEquals("20 %", SettingSpecs.closestDepthPercent.display(20f))

        assertEquals(Float.POSITIVE_INFINITY, defaults.copy(closestDepthPercent = 0).maxPlayerTorsoHeight)
        assertTrue(defaults.maxPlayerTorsoHeight > defaults.minPlayerTorsoHeight + 0.05f)
        assertTrue(
            defaults.copy(closestDepthPercent = 40).maxPlayerTorsoHeight <
                defaults.copy(closestDepthPercent = 15).maxPlayerTorsoHeight,
        )

        val extremeTight = defaults.copy(detectionDepthPercent = 15, closestDepthPercent = 50)
        assertTrue(extremeTight.maxPlayerTorsoHeight >= extremeTight.minPlayerTorsoHeight + 0.06f - 1e-4f)

        assertNull(SettingSpecs.closestDepthPercent.validate(0f))
        assertNull(SettingSpecs.closestDepthPercent.validate(50f))
        assertNotNull(SettingSpecs.closestDepthPercent.validate(-5f))
        assertNotNull(SettingSpecs.closestDepthPercent.validate(55f))
    }

    @Test
    fun pauseWhenTooCloseDefaultsToTrue() {
        assertTrue(AppSettings().pauseWhenTooClose)
    }

    @Test
    fun universalDefaultsAreEnabled() {
        val defaults = AppSettings()
        assertTrue(defaults.pauseWhenPlayerLeaves)
        assertTrue(defaults.showSkeleton)
        assertTrue(defaults.showMuscles)
        assertEquals(45, defaults.skeletonOpacityPercent)
    }
}
