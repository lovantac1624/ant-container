package hieu9779.automate.feature.macro.list.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.ui.theme.Dimens

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MacroList(
    macros: List<Macro>,
    onMacroClick: (Macro) -> Unit,
    onMacroDelete: (Macro) -> Unit,
    onMacroMoveToGroup: (Macro) -> Unit,
    onToggleEnabled: (String, Boolean) -> Unit,
    onRunMacro: (Macro) -> Unit,
    onDuplicateMacro: (Macro) -> Unit = {}
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dimens.Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing.xs)
    ) {
        items(
            items = macros,
            key = { it.id }
        ) { macro ->
            GlassMacroItem(
                macro = macro,
                onClick = { onMacroClick(macro) },
                onDelete = { onMacroDelete(macro) },
                onMoveToGroup = { onMacroMoveToGroup(macro) },
                onToggleEnabled = { enabled -> onToggleEnabled(macro.id, enabled) },
                onRun = { onRunMacro(macro) },
                onDuplicate = { onDuplicateMacro(macro) }
            )
        }
    }
}