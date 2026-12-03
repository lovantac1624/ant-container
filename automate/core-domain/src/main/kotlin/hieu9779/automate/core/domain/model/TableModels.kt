package hieu9779.automate.core.domain.model

import kotlinx.serialization.Serializable

/**
 * Type of a column in TABLE variable.
 */
@Serializable
enum class TableColumnType {
    TEXT,       // Free text input
    DROPDOWN    // Select from predefined options
}

/**
 * Defines a single column in a TABLE schema.
 */
@Serializable
data class TableColumn(
    val id: String,                             // Unique column ID
    val name: String,                           // Column display name/header
    val type: TableColumnType = TableColumnType.TEXT,
    val options: List<String> = emptyList()     // For DROPDOWN type only
) {
    fun isValid(): Boolean = id.isNotBlank() && name.isNotBlank()
}

/**
 * Schema defining the structure of a TABLE variable.
 */
@Serializable
data class TableSchema(
    val columns: List<TableColumn> = emptyList()
) {
    companion object {
        val EMPTY = TableSchema(emptyList())
    }
    
    fun isEmpty(): Boolean = columns.isEmpty()
    
    fun isNotEmpty(): Boolean = columns.isNotEmpty()
    
    fun getColumnNames(): List<String> = columns.map { it.name }
    
    fun getColumnIds(): List<String> = columns.map { it.id }
    
    fun getColumn(id: String): TableColumn? = columns.find { it.id == id }
    
    fun getColumnByName(name: String): TableColumn? = columns.find { it.name == name }
    
    fun hasColumn(id: String): Boolean = columns.any { it.id == id }
    
    fun columnCount(): Int = columns.size
}

/**
 * A single row of data in a TABLE.
 */
@Serializable
data class TableRow(
    val id: String = "",                          // Row ID
    val values: Map<String, String> = emptyMap()  // columnId -> value
) {
    companion object {
        val EMPTY = TableRow(id = "", values = emptyMap())
    }
    
    fun getValue(columnId: String): String = values[columnId] ?: ""
    
    fun withValue(columnId: String, value: String): TableRow =
        copy(values = values + (columnId to value))
    
    fun isEmpty(): Boolean = values.isEmpty() || values.values.all { it.isBlank() }
    
    /**
     * Creates a new row with only the columns that exist in the schema.
     * Useful when schema changes and we need to clean up orphan values.
     */
    fun filterBySchema(schema: TableSchema): TableRow {
        val validColumnIds = schema.getColumnIds().toSet()
        return copy(values = values.filterKeys { it in validColumnIds })
    }
}
