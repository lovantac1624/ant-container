package hieu9779.automate.core.data.repository

import hieu9779.automate.core.data.local.dao.TemplateDao
import hieu9779.automate.core.data.mapper.toDomain
import hieu9779.automate.core.data.mapper.toEntity
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.repository.TemplateRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class TemplateRepositoryImpl(
    private val templateDao: TemplateDao
) : TemplateRepository {
    
    override fun getAllTemplates(): Flow<List<Template>> {
        return templateDao.getAllTemplates().map { entities ->
            entities.map { it.toDomain() }
        }
    }
    
    override suspend fun getTemplateById(id: String): Template? {
        return templateDao.getTemplateById(id)?.toDomain()
    }
    
    override suspend fun getTemplateCount(): Int {
        return templateDao.getTemplateCount()
    }
    
    override fun searchTemplates(query: String): Flow<List<Template>> {
        return templateDao.searchTemplates(query).map { entities ->
            entities.map { it.toDomain() }
        }
    }
    
    override fun getTemplatesByGroup(groupId: String): Flow<List<Template>> {
        return templateDao.getTemplatesByGroup(groupId).map { entities ->
            entities.map { it.toDomain() }
        }
    }
    
    override fun getUngroupedTemplates(): Flow<List<Template>> {
        return templateDao.getUngroupedTemplates().map { entities ->
            entities.map { it.toDomain() }
        }
    }
    
    override suspend fun insertTemplate(template: Template) {
        templateDao.insertTemplate(template.toEntity())
    }
    
    override suspend fun deleteTemplate(template: Template) {
        // Delete image file from storage
        try {
            val file = java.io.File(template.imagePath)
            if (file.exists()) {
                file.delete()
            }
        } catch (e: Exception) {
            // Log error but proceed with DB deletion
            timber.log.Timber.e(e, "Failed to delete template image: ${template.imagePath}")
        }
        
        // Delete from database
        templateDao.deleteTemplate(template.toEntity())
    }
    
    override suspend fun deleteByGroupId(groupId: String) {
        // Delete template image files first
        val templates = templateDao.getTemplatesByGroupIdSync(groupId)
        templates.forEach { template ->
            try {
                val file = java.io.File(template.imagePath)
                if (file.exists()) {
                    file.delete()
                }
            } catch (e: Exception) {
                timber.log.Timber.e(e, "Failed to delete template image: ${template.imagePath}")
            }
        }
        // Delete from database
        templateDao.deleteByGroupId(groupId)
    }
}
