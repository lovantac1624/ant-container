package hieu9779.automate.core.domain.model

data class Macro(
    val id: String,
    val name: String,
    val actions: List<MacroAction>,
    val variables: List<MacroVariable> = emptyList(),
    val variableGroupOrder: List<String> = emptyList(), // Order of variable groups
    val loopConfig: LoopConfiguration = LoopConfiguration.DEFAULT,
    val groupId: String? = null,
    val isEnabled: Boolean,
    val createdAt: Long,
    val updatedAt: Long
)
