package vn.antcontainer.automate

import android.content.Context
import android.content.SharedPreferences

/**
 * Per-region macro assignment: each machine (region) has its OWN macro, and a
 * broadcast run starts every region's assigned macro in parallel
 * (Joshua's model, 2026-12-03: "mỗi máy 1 macro riêng, chạy song song").
 *
 * Storage is deliberately simple and durable: SharedPreferences file
 * [PREFS_NAME] in the host app, one key `macro_<regionId>` -> macroId.
 * No Room schema migration. A region with no entry has NO assignment and is
 * skipped by [AutoMateMultiRunner.startAll].
 *
 * The store sits behind the [RegionMacroStore] seam so assignment logic is
 * unit-testable with an in-memory fake.
 */
interface RegionMacroStore {
    fun getMacroId(regionId: Int): String?
    fun putMacroId(regionId: Int, macroId: String?)
    fun allAssignments(): Map<Int, String>
}

/** SharedPreferences-backed store (host app process only). */
class SharedPrefsRegionMacroStore(context: Context) : RegionMacroStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getMacroId(regionId: Int): String? =
        prefs.getString(key(regionId), null)?.takeIf { it.isNotBlank() }

    override fun putMacroId(regionId: Int, macroId: String?) {
        val editor = prefs.edit()
        if (macroId.isNullOrBlank()) {
            editor.remove(key(regionId))
        } else {
            editor.putString(key(regionId), macroId)
        }
        editor.apply()
    }

    override fun allAssignments(): Map<Int, String> {
        val result = mutableMapOf<Int, String>()
        for ((k, v) in prefs.all) {
            val regionId = k.removePrefix(KEY_PREFIX).toIntOrNull() ?: continue
            val macroId = v as? String ?: continue
            if (macroId.isNotBlank()) result[regionId] = macroId
        }
        return result
    }

    companion object {
        const val PREFS_NAME = "automate_region_macros"
        private const val KEY_PREFIX = "macro_"
        fun key(regionId: Int): String = "$KEY_PREFIX$regionId"
    }
}

/** Assignment facade used by the runner and the Studio UI. */
class AutoMateRegionAssignments(private val store: RegionMacroStore) {

    fun assignedMacroId(regionId: Int): String? = store.getMacroId(regionId)

    fun assign(regionId: Int, macroId: String) {
        require(regionId > 0) { "regionId must be > 0" }
        require(macroId.isNotBlank()) { "macroId must not be blank" }
        store.putMacroId(regionId, macroId)
    }

    fun clear(regionId: Int) {
        store.putMacroId(regionId, null)
    }

    fun snapshot(): Map<Int, String> = store.allAssignments()

    companion object {
        @Volatile
        private var shared: AutoMateRegionAssignments? = null

        /** Process-wide instance backed by SharedPreferences; bound in AutoMateHostBridge. */
        fun shared(context: Context): AutoMateRegionAssignments {
            return shared ?: synchronized(this) {
                shared ?: AutoMateRegionAssignments(SharedPrefsRegionMacroStore(context))
                    .also { shared = it }
            }
        }
    }
}
