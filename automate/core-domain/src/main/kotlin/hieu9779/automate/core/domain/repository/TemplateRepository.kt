package hieu9779.automate.core.domain.repository

import hieu9779.automate.core.domain.model.Template
import kotlinx.coroutines.flow.Flow

interface TemplateRepository {
    fun getAllTemplates(): Flow<List<Template>>
    suspend fun getTemplateById(id: String): Template?
    suspend fun getTemplateCount(): Int
    fun searchTemplates(query: String): Flow<List<Template>>
    fun getTemplatesByGroup(groupId: String): Flow<List<Template>>
    fun getUngroupedTemplates(): Flow<List<Template>>
    suspend fun insertTemplate(template: Template)
    suspend fun deleteTemplate(template: Template)
    suspend fun deleteByGroupId(groupId: String)
}
