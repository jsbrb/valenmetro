package com.gosplan.valenmetro.testing

import android.content.SharedPreferences

/**
 * In-memory fake [SharedPreferences] for unit testing cache-layer code without
 * Robolectric or a real Android runtime.
 *
 * Stores all values in a [MutableMap] — call [edit] and chain put/remove calls
 * exactly like the real API. Data persists across the test lifetime.
 */
class FakeSharedPreferences : SharedPreferences {

    private val data = mutableMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = data.toMap().toMutableMap()

    @Suppress("UNCHECKED_CAST")
    override fun getString(key: String, defValue: String?): String? =
        data[key] as? String ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
        data[key] as? Set<String> ?: defValues

    override fun getInt(key: String, defValue: Int): Int = data[key] as? Int ?: defValue
    override fun getLong(key: String, defValue: Long): Long = data[key] as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = data[key] as? Float ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        data[key] as? Boolean ?: defValue

    override fun contains(key: String): Boolean = data.containsKey(key)
    override fun edit(): SharedPreferences.Editor = Editor()

    inner class Editor : SharedPreferences.Editor {
        override fun putString(key: String, value: String?): SharedPreferences.Editor =
            apply { data[key] = value }

        override fun putStringSet(key: String, value: Set<String>?): SharedPreferences.Editor =
            apply { data[key] = value }

        override fun putInt(key: String, value: Int): SharedPreferences.Editor =
            apply { data[key] = value }

        override fun putLong(key: String, value: Long): SharedPreferences.Editor =
            apply { data[key] = value }

        override fun putFloat(key: String, value: Float): SharedPreferences.Editor =
            apply { data[key] = value }

        override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor =
            apply { data[key] = value }

        override fun remove(key: String): SharedPreferences.Editor = apply { data.remove(key) }
        override fun clear(): SharedPreferences.Editor = apply { data.clear() }
        override fun commit(): Boolean = true
        override fun apply() {}
    }

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?
    ) {}

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?
    ) {}
}
