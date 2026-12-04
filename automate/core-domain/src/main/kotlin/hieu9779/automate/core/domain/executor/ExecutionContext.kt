package hieu9779.automate.core.domain.executor

import hieu9779.automate.core.domain.model.Coordinate
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.TableRow
import hieu9779.automate.core.domain.model.TableSchema
import hieu9779.automate.core.domain.model.VariableType

/**
 * Exception thrown when a variable referenced in text interpolation is not found.
 */
class VariableNotFoundException(val variableName: String) : Exception("Variable not found: $variableName")

/**
 * Cached template match result from condition evaluation.
 * Used to avoid re-detecting when action.redetect = false.
 */
data class TemplateMatchCache(
    val centerX: Int,
    val centerY: Int,
    val confidence: Float,
    val timestamp: Long = System.currentTimeMillis(),
    /**
     * Appearance scale of the cached match (multi-scale template
     * matching). TapOnTemplate multiplies its stored offsetX/offsetY —
     * authored in the template's native frame — by this factor so the
     * tap lands on the corresponding point of the scaled match.
     */
    val scale: Float = 1.0f
)

/**
 * Per-execution detection outcome counters (template/text/color
 * searches performed by ACTIONS — conditions are not counted). The
 * executor records each resolved search; the engine reads the totals
 * once at the end of a run for the `AutoMateVD detect summary` line.
 */
class DetectionStats {
    private val foundCount = java.util.concurrent.atomic.AtomicInteger(0)
    private val missedCount = java.util.concurrent.atomic.AtomicInteger(0)

    fun record(found: Boolean) {
        if (found) foundCount.incrementAndGet() else missedCount.incrementAndGet()
    }

    val found: Int get() = foundCount.get()
    val missed: Int get() = missedCount.get()
    val searches: Int get() = found + missed
}

/**
 * Stores TABLE variable data: schema + rows.
 */
data class TableVariableData(
    val schema: TableSchema,
    val rows: List<TableRow>
) {
    fun rowCount(): Int = rows.size
    fun isEmpty(): Boolean = rows.isEmpty()
}

class ExecutionContext(
    initialVariables: List<MacroVariable>,
    /** Source screen width where macro was created (for cross-device coordinate scaling) */
    val sourceScreenWidth: Int? = null,
    /** Source screen height where macro was created (for cross-device coordinate scaling) */
    val sourceScreenHeight: Int? = null,
    /**
     * Ant Container Virtual Display region this execution is bound to
     * (multi-instance runs), or null for Main Display / unbound runs.
     */
    val regionId: Int? = null
) {
    private val variables = mutableMapOf<String, Any>()
    private val variableTypes = mutableMapOf<String, VariableType>()

    /** Detection outcome counters for this execution (see [DetectionStats]). */
    val detectionStats = DetectionStats()
    
    // Template match cache: templateId -> cached result
    private val templateMatchCache = mutableMapOf<String, TemplateMatchCache>()
    
    // TABLE variable data: variableName -> TableVariableData
    private val tableData = mutableMapOf<String, TableVariableData>()
    
    // Current row for each TABLE during loop iteration: variableName -> TableRow
    private val currentTableRows = mutableMapOf<String, TableRow>()

    init {
        initialVariables.forEach { variable ->
            variableTypes[variable.name] = variable.type
            when (variable.type) {
                VariableType.TABLE -> {
                    // Store table data separately
                    val data = TableVariableData(
                        schema = variable.tableSchema ?: TableSchema.EMPTY,
                        rows = variable.tableRows
                    )
                    tableData[variable.name] = data
                    variables[variable.name] = data // Also store reference for type checking
                }
                else -> {
                    variables[variable.name] = parseValue(variable.initialValue, variable.type)
                }
            }
        }
        // Auto-managed system variables for HttpRequest action results.
        // Always present so condition evaluators can reference them safely.
        registerSystemIfAbsent("__lastHttpOk", VariableType.BOOLEAN, false)
        registerSystemIfAbsent("__lastHttpStatus", VariableType.NUMBER, 0.0)
        registerSystemIfAbsent("__lastHttpError", VariableType.STRING, "")
    }

    private fun registerSystemIfAbsent(name: String, type: VariableType, defaultValue: Any) {
        if (variableTypes.containsKey(name)) return
        variableTypes[name] = type
        variables[name] = defaultValue
    }

    fun getVariable(name: String): Any? = variables[name]
    
    fun getVariableType(name: String): VariableType? = variableTypes[name]
    
    /**
     * Type-safe getter for COORDINATE variables.
     * @return Coordinate value or null if variable doesn't exist or is wrong type
     */
    fun getCoordinate(name: String): Coordinate? {
        val value = variables[name] ?: return null
        return value as? Coordinate
    }

    fun setVariable(name: String, value: Any) {
        variables[name] = value
    }
    
    // ==================== TABLE Variable Support ====================
    
    /**
     * Gets TABLE variable data (schema + rows).
     */
    fun getTableData(name: String): TableVariableData? = tableData[name]
    
    /**
     * Updates TABLE variable rows (e.g., from runtime input).
     */
    fun updateTableRows(name: String, rows: List<TableRow>) {
        val existing = tableData[name] ?: return
        tableData[name] = existing.copy(rows = rows)
    }

    /**
     * Sets TABLE variable data (schema + rows), creating or replacing the entire table.
     * Used by FindAllTemplates to populate results into a TABLE variable at runtime.
     */
    fun setTableData(name: String, data: TableVariableData) {
        tableData[name] = data
        variables[name] = data
    }
    
    /**
     * Sets the current row for a TABLE during loop iteration.
     * This enables ${tableName.columnName} syntax to resolve to current row values.
     */
    fun setCurrentTableRow(tableName: String, row: TableRow) {
        currentTableRows[tableName] = row
    }
    
    /**
     * Gets the current row for a TABLE during loop iteration.
     */
    fun getCurrentTableRow(tableName: String): TableRow? = currentTableRows[tableName]
    
    /**
     * Clears the current row for a TABLE after loop ends.
     */
    fun clearCurrentTableRow(tableName: String) {
        currentTableRows.remove(tableName)
    }
    
    /**
     * Clears all rows from a TABLE variable while preserving its schema.
     * Used by ClearTable action to reset table data.
     */
    fun clearTableData(tableName: String) {
        val existing = tableData[tableName] ?: return
        val cleared = existing.copy(rows = emptyList())
        tableData[tableName] = cleared
        variables[tableName] = cleared
    }
    
    /**
     * Resolves variable interpolation in a string.
     * Replaces all occurrences of ${variableName} with actual variable values.
     * 
     * Supports:
     * - ${variableName} - regular variable
     * - ${tableName.columnName} - current row's column value during loop
     * 
     * @param text The text containing variable placeholders like ${varName}
     * @return Result.success with resolved string, or Result.failure with the name of missing variable
     * 
     * Example:
     * - Input: "Hello ${username}!" with username="John"
     * - Output: Result.success("Hello John!")
     * - Input: "User: ${accounts.username}" during loop iteration
     * - Output: Result.success("User: john_doe")
     */
    fun resolveVariables(text: String): Result<String> {
        val pattern = Regex("""\$\{([^}]+)\}""")
        var result = text
        
        val matches = pattern.findAll(text)
        for (match in matches) {
            val varPath = match.groupValues[1]
            
            val value: Any? = if (varPath.contains(".")) {
                // Table column access: tableName.columnName
                val parts = varPath.split(".", limit = 2)
                val tableName = parts[0]
                val columnName = parts[1]
                
                val currentRow = currentTableRows[tableName]
                if (currentRow == null) {
                    return Result.failure(VariableNotFoundException("$tableName (no current row - are you inside a LoopTable?)"))
                }
                
                // Get schema to map column name to column ID
                val tableVarData = tableData[tableName]
                if (tableVarData == null) {
                    return Result.failure(VariableNotFoundException("$tableName (table schema not found)"))
                }
                
                // Find column by name to get its ID
                val column = tableVarData.schema.getColumnByName(columnName)
                if (column == null) {
                    return Result.failure(VariableNotFoundException("$tableName.$columnName (column not found in schema)"))
                }
                
                // Use column ID to get the value from the row
                currentRow.getValue(column.id)
            } else {
                // Regular variable
                variables[varPath]
            }
            
            if (value == null) {
                return Result.failure(VariableNotFoundException(varPath))
            }
            
            // Convert any type to string representation
            val stringValue = valueToString(value)
            result = result.replace(match.value, stringValue)
        }
        
        return Result.success(result)
    }
    
    private fun valueToString(value: Any): String = when (value) {
        is Coordinate -> if (value == Coordinate.EMPTY) "EMPTY" else "${value.x},${value.y}"
        is Double -> if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
        is TableVariableData -> "[TABLE: ${value.rowCount()} rows]"
        else -> value.toString()
    }
    
    /**
     * Checks if a string contains any variable placeholders.
     */
    fun containsVariables(text: String): Boolean {
        return text.contains(Regex("""\$\{[^}]+\}"""))
    }

    // ==================== Template Match Cache ====================
    
    /**
     * Caches a template match result for later reuse.
     * Used when condition evaluates TemplateVisible and finds a match.
     * TapOnTemplate can reuse this cached position when redetect=false.
     */
    fun cacheTemplateMatch(
        templateId: String,
        centerX: Int,
        centerY: Int,
        confidence: Float,
        scale: Float = 1.0f
    ) {
        templateMatchCache[templateId] = TemplateMatchCache(
            centerX = centerX,
            centerY = centerY,
            confidence = confidence,
            scale = scale
        )
    }
    
    /**
     * Gets cached template match result.
     * @return Cached match or null if not found
     */
    fun getCachedTemplateMatch(templateId: String): TemplateMatchCache? {
        return templateMatchCache[templateId]
    }
    
    /**
     * Clears all cached template matches.
     * Should be called at start of each loop iteration to ensure fresh detection.
     */
    fun clearTemplateCache() {
        templateMatchCache.clear()
    }
    
    // ==================== Parse Helpers ====================
    
    private fun parseValue(value: String, type: VariableType): Any {
        return try {
            when (type) {
                VariableType.STRING -> value
                VariableType.NUMBER -> value.toDoubleOrNull() ?: 0.0
                VariableType.BOOLEAN -> value.toBoolean()
                VariableType.DROPDOWN -> value
                VariableType.COORDINATE -> parseCoordinate(value)
                VariableType.TABLE -> value // TABLE is handled separately
                VariableType.OBJECT -> value // OBJECT stored as JSON string
            }
        } catch (e: Exception) {
            when (type) {
                VariableType.STRING -> ""
                VariableType.NUMBER -> 0.0
                VariableType.BOOLEAN -> false
                VariableType.DROPDOWN -> ""
                VariableType.COORDINATE -> Coordinate.EMPTY
                VariableType.TABLE -> ""
                VariableType.OBJECT -> ""
            }
        }
    }
    
    private fun parseCoordinate(value: String): Coordinate {
        if (value.isBlank() || value.equals("EMPTY", ignoreCase = true)) {
            return Coordinate.EMPTY
        }
        // Try to parse "x,y" format
        val parts = value.split(",")
        if (parts.size == 2) {
            val x = parts[0].trim().toIntOrNull()
            val y = parts[1].trim().toIntOrNull()
            if (x != null && y != null) {
                return Coordinate(x, y)
            }
        }
        return Coordinate.EMPTY
    }
}
