package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.repository.AuthRepository
import hieu9779.automate.core.domain.repository.MacroGroupRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * One-time / idempotent migration: convert any imported groups whose
 * [MacroGroup.sourceAuthorId] matches the current logged-in user into
 * editable, locally-owned groups linked back to their published version.
 *
 * Rationale: previously the [ImportGroupUseCase] always marked imported
 * groups as read-only via `sourceGroupId`, even when the importer was the
 * original publisher. After uninstall+reinstall, authors had to import
 * their own published group as read-only and could not continue to build
 * on it.
 *
 * Running this on every app start (when logged in) heals existing installs
 * without requiring users to delete and re-import. Safe to run repeatedly:
 * groups already converted (no `sourceGroupId`) are skipped.
 *
 * @return number of groups converted (0 if none / not logged in)
 */
class ConvertOwnImportedGroupsUseCase(
    private val authRepository: AuthRepository,
    private val macroGroupRepository: MacroGroupRepository
) {
    suspend operator fun invoke(): Int = withContext(Dispatchers.IO) {
        val currentUserId = authRepository.getCurrentUserId() ?: return@withContext 0

        val imported = macroGroupRepository.getImportedGroups().first()
        var converted = 0
        for (group in imported) {
            if (group.sourceAuthorId == null || group.sourceAuthorId != currentUserId) continue

            val publishedId = group.sourceGroupId ?: continue
            val converted_group = group.copy(
                sourceGroupId = null,
                sourceAuthorId = null,
                sourceAuthorName = null,
                isPublished = true,
                publishedId = publishedId,
                isLinked = false,
                autoUpdate = false,
                updatedAt = System.currentTimeMillis()
            )
            macroGroupRepository.updateGroup(converted_group)
            converted++
            Timber.i("Converted own imported group '%s' (%s) to editable", group.name, group.id)
        }
        converted
    }
}
