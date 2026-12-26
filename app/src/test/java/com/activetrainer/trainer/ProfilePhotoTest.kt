package com.activetrainer.trainer

import com.activetrainer.settings.AppSettings
import com.activetrainer.ui.PhotoCrop
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A person's picture is stored with them, replaced with it, and gone with them. */
class ProfilePhotoTest {
    private val people = TrainerRepository()
    private val service = TrainerService(people)
    private val unused = mutableListOf<String>().also { list -> people.onPhotoUnused = { list += it } }
    private val person = UserProfile(id = "p", name = "Test")

    @Test
    fun `a new picture replaces the old one, which is thrown away, and so is that of a deleted person`() {
        assertNull(service.saveProfile(person, storePhoto = { "one" }))
        assertEquals("one", people.activeProfile?.photo)
        assertNull(service.saveProfile(people.activeProfile!!.copy(name = "Renamed")))
        assertEquals("Another change keeps the picture", "one" to emptyList<String>(), people.activeProfile?.photo to unused)
        assertNull(service.saveProfile(people.activeProfile!!, storePhoto = { "two" }))
        assertEquals(listOf("one"), unused)
        people.deleteProfile("p")
        assertEquals(listOf("one", "two"), unused)
    }

    @Test
    fun `nothing is stored for a profile that cannot be saved, and no profile without the picture asked for`() {
        assertNotNull(service.saveProfile(person.copy(name = " "), storePhoto = { throw AssertionError("stored") }))
        assertNotNull(service.saveProfile(person, storePhoto = { null }))
        assertTrue(people.profiles.value.isEmpty())
    }

    @Test
    fun `an emergency number and a month of surgery are checked`() {
        val now = YearMonth.now()
        assertNull(service.saveProfile(person.copy(emergencyPhone = "+15551234567", heartSurgery = now)))
        assertNotNull(service.saveProfile(person.copy(emergencyPhone = "call me")))
        assertNotNull(service.saveProfile(person.copy(heartSurgery = now.plusMonths(2))))
    }

    @Test
    fun `answers after a session do not undo changes made to the profile meanwhile`() {
        val heart = person.copy(limitations = setOf(PhysicalLimitation.HEART), doctorApproved = true, heartSurgery = YearMonth.now().minusMonths(6))
        service.saveProfile(heart)
        val record = WorkoutSessionRecord(
            profileId = "p", startedAtMs = 0L, completedAtMs = 1L, sessionTitle = "", mode = TrainerSessionMode.DAILY_PLAN,
            totalReps = 0, goodFormPercent = null, durationMs = 900_000L, provenance = PlanProvenance(engineId = HeartPlan.ENGINE),
        )
        service.onPersonalSessionCompleted(record, AppSettings())
        service.saveProfile(heart.copy(doctorApproved = false, emergencyPhone = "115"))
        service.dismissCheckIn()
        assertEquals(true to "115", people.activeProfile?.needsDoctor to people.activeProfile?.emergencyPhone)
    }

    @Test
    fun `the cut-out never leaves the picture`() {
        val whole = PhotoCrop.around(null, null, 0f, 1000, 600)
        assertEquals(PhotoCrop(500f, 300f, 600f), whole)
        assertEquals("Head and shoulders of the face", PhotoCrop(400f, 300f, 220f), PhotoCrop.around(400f, 300f, 100f, 1000, 600))
        assertEquals(PhotoCrop(100f, 500f, 200f), PhotoCrop(-50f, 900f, 200f).within(1000, 600))
        assertEquals("Not too small to look sharp", 160f, PhotoCrop(500f, 300f, 5f).within(1000, 600).side)
        assertEquals("A tiny picture is used whole", PhotoCrop(50f, 40f, 80f), PhotoCrop(50f, 40f, 5f).within(100, 80))
    }
}
