package com.activetrainer.settings

import android.content.SharedPreferences
import com.activetrainer.core.NoticeCenter
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The app speaks Persian until someone picks English themselves. */
class LanguageDefaultTest {
    private val stored = FakePreferences()

    private fun open() = SettingsRepository(stored, NoticeCenter())

    @After
    fun restoreEnglish() = AppLocale.set(AppLanguage.ENGLISH)

    @Test
    fun `a new install is Persian, also after other settings change`() {
        val settings = open()
        assertEquals(AppLanguage.PERSIAN, settings.settings.value.language)
        assertEquals(AppLanguage.PERSIAN, AppLocale.current)
        assertNull(settings.update { it.copy(soundOn = false) })
        assertEquals(AppLanguage.PERSIAN, open().settings.value.language)
    }

    @Test
    fun `English an older version took from the device does not count as a choice`() {
        stored.edit().putString("language", "ENGLISH").commit()
        assertEquals(AppLanguage.PERSIAN, open().settings.value.language)
    }

    @Test
    fun `picking English lasts, through other changes and a reset`() {
        assertNull(open().update { it.copy(language = AppLanguage.ENGLISH) })
        val settings = open()
        assertEquals(AppLanguage.ENGLISH, settings.settings.value.language)
        settings.update { it.copy(soundOn = false) }
        settings.resetToDefaults()
        assertEquals(AppLanguage.ENGLISH, open().settings.value.language)
    }
}

/** Preferences in memory; like the real ones, they refuse to read a value as another type. */
internal class FakePreferences : SharedPreferences {
    private val values = HashMap<String, Any?>()

    override fun getAll(): Map<String, *> = values.toMap()
    override fun contains(key: String) = key in values
    override fun getString(key: String, default: String?) = if (key in values) values[key] as String? else default

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, default: Set<String>?) = if (key in values) values[key] as Set<String>? else default
    override fun getInt(key: String, default: Int) = if (key in values) values[key] as Int else default
    override fun getLong(key: String, default: Long) = if (key in values) values[key] as Long else default
    override fun getFloat(key: String, default: Float) = if (key in values) values[key] as Float else default
    override fun getBoolean(key: String, default: Boolean) = if (key in values) values[key] as Boolean else default
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val changes = HashMap<String, Any?>()
        private val removed = HashSet<String>()
        private var clear = false

        private fun put(key: String, value: Any?) = apply { if (value == null) removed += key else changes[key] = value }
        override fun putString(key: String, value: String?) = put(key, value)
        override fun putStringSet(key: String, value: Set<String>?) = put(key, value)
        override fun putInt(key: String, value: Int) = put(key, value)
        override fun putLong(key: String, value: Long) = put(key, value)
        override fun putFloat(key: String, value: Float) = put(key, value)
        override fun putBoolean(key: String, value: Boolean) = put(key, value)
        override fun remove(key: String) = apply { removed += key }
        override fun clear() = apply { clear = true }
        override fun commit(): Boolean {
            if (clear) values.clear()
            values -= removed
            values += changes
            return true
        }

        override fun apply() {
            commit()
        }
    }
}
