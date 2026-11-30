package com.xepgach.learning

/** Small storage abstraction so the calibration repository can be unit-tested without Android. */
interface PreviewMemoryStore {
    fun contains(key: String): Boolean
    fun getInt(key: String, defaultValue: Int): Int
    fun getLong(key: String, defaultValue: Long): Long
    fun edit(block: Editor.() -> Unit)

    interface Editor {
        fun putInt(key: String, value: Int): Editor
        fun putLong(key: String, value: Long): Editor
        fun remove(key: String): Editor
    }
}
