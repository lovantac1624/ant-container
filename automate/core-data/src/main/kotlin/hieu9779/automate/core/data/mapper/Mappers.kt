package hieu9779.automate.core.data.mapper

import hieu9779.automate.core.data.local.entity.ExecutionRecordEntity
import hieu9779.automate.core.data.local.entity.MacroEntity
import hieu9779.automate.core.data.local.entity.MacroGroupEntity
import hieu9779.automate.core.data.local.entity.TemplateEntity
import hieu9779.automate.core.data.util.JsonProvider
import hieu9779.automate.core.domain.model.ExecutionRecord
import hieu9779.automate.core.domain.model.LoopConfiguration
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.Template
import kotlinx.serialization.encodeToString

private val json = JsonProvider.instance

// MacroGroupEntity ↔ MacroGroup
fun MacroGroupEntity.toDomain(): MacroGroup = MacroGroup(
    id = id,
    name = name,
    icon = icon,
    color = color,
    description = description,
    order = order,
    isPublished = isPublished,
    publishedId = publishedId,
    sourceGroupId = sourceGroupId,
    sourceAuthorId = sourceAuthorId,
    sourceAuthorName = sourceAuthorName,
    isLinked = isLinked,
    lastSyncedVersion = lastSyncedVersion,
    autoUpdate = autoUpdate,
    mainMacroId = mainMacroId,
    customThreshold = customThreshold,
    extraPostDelayEnabled = extraPostDelayEnabled,
    extraPostDelay = extraPostDelay,
    sourceScreenWidth = sourceScreenWidth,
    sourceScreenHeight = sourceScreenHeight,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun MacroGroup.toEntity(): MacroGroupEntity = MacroGroupEntity(
    id = id,
    name = name,
    icon = icon,
    color = color,
    description = description,
    order = order,
    isPublished = isPublished,
    publishedId = publishedId,
    sourceGroupId = sourceGroupId,
    sourceAuthorId = sourceAuthorId,
    sourceAuthorName = sourceAuthorName,
    isLinked = isLinked,
    lastSyncedVersion = lastSyncedVersion,
    autoUpdate = autoUpdate,
    mainMacroId = mainMacroId,
    customThreshold = customThreshold,
    extraPostDelayEnabled = extraPostDelayEnabled,
    extraPostDelay = extraPostDelay,
    sourceScreenWidth = sourceScreenWidth,
    sourceScreenHeight = sourceScreenHeight,
    createdAt = createdAt,
    updatedAt = updatedAt
)

// MacroEntity ↔ Macro
fun MacroEntity.toDomain(): Macro {
    val actionList = try {
        json.decodeFromString<List<MacroAction>>(actions)
    } catch (e: Exception) {
        emptyList()
    }
    
    val loopConfiguration = try {
        json.decodeFromString<LoopConfiguration>(loopConfig)
    } catch (e: Exception) {
        LoopConfiguration.DEFAULT
    }
    
    val variableList = try {
        json.decodeFromString<List<MacroVariable>>(variables)
    } catch (e: Exception) {
        emptyList()
    }
    
    val groupOrderList = try {
        json.decodeFromString<List<String>>(variableGroupOrder)
    } catch (e: Exception) {
        emptyList()
    }
    
    return Macro(
        id = id,
        name = name,
        actions = actionList,
        variables = variableList,
        variableGroupOrder = groupOrderList,
        loopConfig = loopConfiguration,
        groupId = groupId,
        isEnabled = isEnabled,
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}

fun Macro.toEntity(): MacroEntity {
    return MacroEntity(
        id = id,
        name = name,
        description = "",
        actions = json.encodeToString(actions),
        variables = json.encodeToString(variables),
        variableGroupOrder = json.encodeToString(variableGroupOrder),
        loopConfig = json.encodeToString(loopConfig),
        groupId = groupId,
        isEnabled = isEnabled,
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}

// TemplateEntity ↔ Template
fun TemplateEntity.toDomain(): Template = Template(
    id = id,
    name = name,
    imagePath = imagePath,
    width = width,
    height = height,
    threshold = threshold,
    roiX = roiX,
    roiY = roiY,
    roiWidth = roiWidth,
    roiHeight = roiHeight,
    groupId = groupId,
    createdAt = createdAt
)

fun Template.toEntity(): TemplateEntity = TemplateEntity(
    id = id,
    name = name,
    imagePath = imagePath,
    width = width,
    height = height,
    threshold = threshold,
    roiX = roiX,
    roiY = roiY,
    roiWidth = roiWidth,
    roiHeight = roiHeight,
    groupId = groupId,
    createdAt = createdAt
)

// ExecutionRecordEntity ↔ ExecutionRecord
fun ExecutionRecordEntity.toDomain(): ExecutionRecord = ExecutionRecord(
    id = id,
    macroId = macroId,
    macroName = macroName,
    success = success,
    totalActions = totalActions,
    executedActions = executedActions,
    successfulActions = successfulActions,
    failedActions = failedActions,
    executionTimeMs = executionTimeMs,
    actionResults = actionResults,
    errorMessage = errorMessage,
    timestamp = timestamp,
    deviceModel = deviceModel,
    androidVersion = androidVersion
)

fun ExecutionRecord.toEntity(): ExecutionRecordEntity = ExecutionRecordEntity(
    id = id,
    macroId = macroId,
    macroName = macroName,
    success = success,
    totalActions = totalActions,
    executedActions = executedActions,
    successfulActions = successfulActions,
    failedActions = failedActions,
    executionTimeMs = executionTimeMs,
    actionResults = actionResults,
    errorMessage = errorMessage,
    timestamp = timestamp,
    deviceModel = deviceModel,
    androidVersion = androidVersion
)
