package hieu9779.automate.core.domain.executor

import hieu9779.automate.core.domain.model.Macro

/**
 * Process-wide handoff for the Builder's Quick Test macro.
 *
 * Quick Test must run the macro AS EDITED in the Builder — the current
 * in-editor buffer, including unsaved changes — but the execution
 * overlay service that hosts a run's floating control loads its macro
 * BY ID from the MacroRepository. Persisting the editor buffer just to
 * satisfy that load would pollute the saved-macro list with a
 * "Test Macro" row (and leak it there permanently if the process died
 * mid-run), so the buffer is staged here instead: the host stages the
 * exact [Macro] the Builder built, starts the service with
 * [QUICK_TEST_MACRO_ID], and the service resolves that id from this
 * store before falling back to the repository.
 *
 * The id is the same well-known id the Builder's own direct-engine
 * test path has always used ("temp_test_macro"), so the two paths
 * stay interchangeable. The store is deliberately ephemeral: it holds
 * at most one macro, is overwritten by the next Quick Test, and is
 * cleared when a quick-test session ends. If the process dies the
 * staged macro simply vanishes — exactly right for an unsaved buffer.
 */
object QuickTestMacroStore {

    /** Well-known id of the Builder's temporary Quick Test macro. */
    const val QUICK_TEST_MACRO_ID = "temp_test_macro"

    @Volatile
    private var stagedMacro: Macro? = null

    /** Stages [macro] as the buffer the next quick-test start must run. */
    fun stage(macro: Macro) {
        stagedMacro = macro
    }

    /** The staged macro, or null when nothing (valid) is staged. */
    fun staged(): Macro? = stagedMacro?.takeIf { it.id == QUICK_TEST_MACRO_ID }

    /** Drops the staged macro (quick-test session over). */
    fun clear() {
        stagedMacro = null
    }
}
