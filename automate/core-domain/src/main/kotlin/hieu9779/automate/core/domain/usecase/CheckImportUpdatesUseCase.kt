package hieu9779.automate.core.domain.usecase

import hieu9779.automate.core.domain.model.GroupUpdateInfo
import hieu9779.automate.core.domain.repository.GalleryRepository
import hieu9779.automate.core.domain.repository.MacroGroupRepository
import kotlinx.coroutines.flow.first
import timber.log.Timber

/**
 * Checks if any imported (linked) groups OR own-published groups have updates
 * available on the server.
 *
 * Two sources of "available update":
 *  1. Foreign imports (`source_group_id` set) — original author published a new version
 *  2. Own-published groups (`published_id` set, `source_group_id` null) — the SAME user
 *     published a newer version from another device; applying the update will OVERWRITE
 *     local edits (UI must confirm before triggering [UpdateImportedGroupUseCase]).
 *
 * Result map is keyed by:
 *  - `sourceGroupId` for foreign imports (lookup via local `source_group_id`)
 *  - `publishedId`   for own-published   (lookup via local `published_id`)
 *
 * The `GroupUpdateInfo.isOwnPublished` flag distinguishes the two so callers can
 * surface a different UX (e.g. "newer version from your other device — will overwrite
 * local edits").
 */
class CheckImportUpdatesUseCase(
    private val macroGroupRepository: MacroGroupRepository,
    private val galleryRepository: GalleryRepository
) {
    suspend operator fun invoke(): Map<String, GroupUpdateInfo> {
        return try {
            // (1) Foreign imports
            val importedGroups = macroGroupRepository.getImportedGroups().first()
                .filter { it.canReceiveUpdates }
            val importedVersionMap = importedGroups.associate { group ->
                group.sourceGroupId!! to group.lastSyncedVersion
            }
            val ownPublishedKeys = mutableSetOf<String>()

            // (2) Own-published (cross-device sync for author)
            val ownPublished = macroGroupRepository.getOwnPublishedGroups()
            val ownVersionMap = ownPublished.mapNotNull { group ->
                val pid = group.publishedId ?: return@mapNotNull null
                ownPublishedKeys += pid
                pid to group.lastSyncedVersion
            }.toMap()

            val combinedVersionMap = importedVersionMap + ownVersionMap
            if (combinedVersionMap.isEmpty()) return emptyMap()

            Timber.d(
                "Checking updates: %d imported + %d own-published",
                importedVersionMap.size,
                ownVersionMap.size
            )

            val result = galleryRepository.checkGroupUpdates(combinedVersionMap)

            result.getOrNull()
                ?.filter { it.hasUpdate }
                ?.map { info ->
                    if (info.sourceGroupId in ownPublishedKeys) {
                        info.copy(isOwnPublished = true)
                    } else info
                }
                ?.associateBy { it.sourceGroupId }
                ?: emptyMap()
        } catch (e: Exception) {
            Timber.d(e, "Import update check failed (non-critical)")
            emptyMap()
        }
    }
}
