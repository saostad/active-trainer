package com.activetrainer.trainer

import com.activetrainer.i18n.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Year

/** Top-level entry state: choose a profile on launch, train as a selected profile, or jump in as Guest. */
sealed interface ProfileSessionState {
    data object Choosing : ProfileSessionState
    data object Guest : ProfileSessionState
    data class Active(val profile: UserProfile) : ProfileSessionState
}

/**
 * Single validated state store for household profiles, active profile selection, and workout logs.
 * Keeps UI, offline coach, and any future external agent reading/writing the exact same durable state.
 */
class TrainerRepository(
    private val persistence: TrainerPersistence = InMemoryTrainerPersistence(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val currentYear: () -> Int = { Year.now().value },
) {
    private val lock = Any()
    private val _profiles = MutableStateFlow(persistence.loadAllProfiles())
    val profiles: StateFlow<List<UserProfile>> = _profiles.asStateFlow()

    /**
     * Always starts at [ProfileSessionState.Choosing] on fresh app launch so every user picks
     * their name first, while remembering [lastProfileId] to highlight the most recent person.
     */
    private val _sessionState = MutableStateFlow<ProfileSessionState>(ProfileSessionState.Choosing)
    val sessionState: StateFlow<ProfileSessionState> = _sessionState.asStateFlow()

    private val _lastProfileId = MutableStateFlow(persistence.loadActiveProfileId())
    val lastProfileId: StateFlow<String?> = _lastProfileId.asStateFlow()

    private val _activeSessions = MutableStateFlow<List<WorkoutSessionRecord>>(emptyList())
    val activeSessions: StateFlow<List<WorkoutSessionRecord>> = _activeSessions.asStateFlow()

    val activeProfile: UserProfile?
        get() = (_sessionState.value as? ProfileSessionState.Active)?.profile

    fun selectProfile(profileId: String): Boolean = synchronized(lock) {
        val existing = _profiles.value.firstOrNull { it.id == profileId } ?: return false
        val touched = existing.copy(lastActiveAtMs = clock())
        if (!persistence.upsertProfile(touched)) return false
        persistence.saveActiveProfileId(touched.id)
        _profiles.value = persistence.loadAllProfiles()
        _lastProfileId.value = touched.id
        _activeSessions.value = persistence.loadSessions(touched.id)
        _sessionState.value = ProfileSessionState.Active(touched)
        true
    }

    fun enterGuestMode() = synchronized(lock) {
        _activeSessions.value = emptyList()
        _sessionState.value = ProfileSessionState.Guest
    }

    fun showProfilePicker() = synchronized(lock) {
        _activeSessions.value = emptyList()
        _sessionState.value = ProfileSessionState.Choosing
    }

    /** Creates or updates a profile after validating every field; returns null on success or an error message. */
    fun saveProfile(profile: UserProfile, selectAfterSave: Boolean = false): String? = synchronized(lock) {
        val normalized = profile.copy(
            name = profile.name.trim(),
            lastActiveAtMs = clock(),
        )
        ProfileValidator.validate(normalized, currentYear())?.let { return it }
        if (!persistence.upsertProfile(normalized)) {
            return tr("Could not save profile to storage.", "ذخیره پروفایل در حافظه ممکن نشد.")
        }
        _profiles.value = persistence.loadAllProfiles()
        val currentActive = (_sessionState.value as? ProfileSessionState.Active)?.profile
        if (selectAfterSave || currentActive?.id == normalized.id) {
            persistence.saveActiveProfileId(normalized.id)
            _lastProfileId.value = normalized.id
            _activeSessions.value = persistence.loadSessions(normalized.id)
            _sessionState.value = ProfileSessionState.Active(normalized)
        }
        null
    }

    fun deleteProfile(profileId: String): Boolean = synchronized(lock) {
        if (!persistence.deleteProfile(profileId)) return false
        explained.remove(profileId)
        _profiles.value = persistence.loadAllProfiles()
        if (_lastProfileId.value == profileId) _lastProfileId.value = null
        if (activeProfile?.id == profileId) {
            _activeSessions.value = emptyList()
            _sessionState.value = ProfileSessionState.Choosing
        }
        true
    }

    fun sessionsFor(profileId: String): List<WorkoutSessionRecord> = synchronized(lock) {
        persistence.loadSessions(profileId)
    }

    private val explained = HashMap<String, MutableMap<String, Int>>()

    private fun explainedTo(profileId: String) = explained.getOrPut(profileId) { persistence.loadExplained(profileId).toMutableMap() }

    /** How often the moves of [family] were explained in full to the active person, or to guests. */
    fun timesExplained(family: String): Int = synchronized(lock) { explainedTo(activeProfile?.id ?: GUEST)[family] ?: 0 }

    fun markExplained(family: String): Unit = synchronized(lock) {
        val id = activeProfile?.id ?: GUEST
        val times = (explainedTo(id)[family] ?: 0) + 1
        explainedTo(id)[family] = times
        persistence.saveExplained(id, family, times)
    }

    fun recordSession(record: WorkoutSessionRecord): Boolean = synchronized(lock) {
        if (!persistence.insertSession(record)) return false
        if (activeProfile?.id == record.profileId) {
            _activeSessions.value = persistence.loadSessions(record.profileId)
        }
        true
    }

    fun updateSessionPain(profileId: String, sessionId: String, before: Int?, after: Int?): Boolean = synchronized(lock) {
        val ok = persistence.updateSessionPain(sessionId, before, after)
        if (ok && activeProfile?.id == profileId) _activeSessions.value = persistence.loadSessions(profileId)
        ok
    }

    fun updateSessionFeedback(
        profileId: String,
        sessionId: String,
        rpe: SessionRpe,
        painAreas: Set<PhysicalLimitation>,
        adaptationNoteEn: String,
        adaptationNoteFa: String,
    ): Boolean = synchronized(lock) {
        val ok = persistence.updateSessionFeedback(sessionId, rpe, painAreas, adaptationNoteEn, adaptationNoteFa)
        if (ok && activeProfile?.id == profileId) {
            _activeSessions.value = persistence.loadSessions(profileId)
        }
        ok
    }

    private companion object {
        /** People without a profile share one memory of what was explained. */
        const val GUEST = ""
    }
}
