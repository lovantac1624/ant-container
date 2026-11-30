package com.xepgach.learning

import android.content.Context
import android.content.SharedPreferences

/** Android SharedPreferences adapter for [PreviewMemoryStore]. */
class SharedPreferencesPreviewMemoryStore(
    context: Context,
    prefsName: String
) : PreviewMemoryStore {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    override fun contains(key: String): Boolean = prefs.contains(key)

    override fun getInt(key: String, defaultValue: Int): Int =
        prefs.getInt(key, defaultValue)

    override fun getLong(key: String, defaultValue: Long): Long =
        prefs.getLong(key, defaultValue)

    override fun edit(block: PreviewMemoryStore.Editor.() -> Unit) {
        val androidEditor = prefs.edit()
        val adapter = object : PreviewMemoryStore.Editor {
            override fun putInt(key: String, value: Int): PreviewMemoryStore.Editor {
                androidEditor.putInt(key, value)
                return this
            }

            override fun putLong(key: String, value: Long): PreviewMemoryStore.Editor {
                androidEditor.putLong(key, value)
                return this
            }

            override fun remove(key: String): PreviewMemoryStore.Editor {
                androidEditor.remove(key)
                return this
            }
        }
        adapter.block()
        androidEditor.apply()
    }
}
