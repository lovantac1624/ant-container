package hieu9779.automate.core.ui.components.inputs

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AppShapes
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens

// ============================================================================
// GLASS TEXT FIELD
// ============================================================================

/**
 * Glass-styled text field with frosted background
 * 
 * Features:
 * - Frosted glass background
 * - Animated border on focus
 * - Support for leading/trailing icons
 * - Error state with message
 * - Character counter option
 * 
 * @param value Current text value
 * @param onValueChange Callback when text changes
 * @param modifier Modifier
 * @param label Optional label text
 * @param placeholder Optional placeholder text
 * @param leadingIcon Optional leading icon
 * @param trailingIcon Optional trailing icon (or use onClear)
 * @param onClear Optional callback to clear text (shows clear button)
 * @param isError Whether field is in error state
 * @param errorMessage Error message to show
 * @param enabled Whether field is enabled
 * @param readOnly Whether field is read-only
 * @param singleLine Whether field is single line
 * @param maxLines Maximum lines (if not single line)
 * @param maxCharacters Optional character limit (shows counter)
 * @param keyboardOptions Keyboard options
 * @param keyboardActions Keyboard actions
 */
@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    leadingIcon: ImageVector? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
    isError: Boolean = false,
    errorMessage: String? = null,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    maxCharacters: Int? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None
) {
    val extendedColors = AutoMateTheme.extendedColors
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    
    // Animated colors
    val backgroundColor by animateColorAsState(
        targetValue = when {
            !enabled -> extendedColors.glassSurface.copy(alpha = 0.3f)
            isFocused -> extendedColors.glassSurface.copy(alpha = if (isDarkTheme) 0.7f else 0.8f)
            else -> extendedColors.glassSurface.copy(alpha = if (isDarkTheme) 0.5f else 0.6f)
        },
        animationSpec = tween(durationMillis = AnimationDuration.Fast),
        label = "TextFieldBackground"
    )
    
    val borderColor by animateColorAsState(
        targetValue = when {
            isError -> MaterialTheme.colorScheme.error
            isFocused -> MaterialTheme.colorScheme.primary
            else -> extendedColors.glassBorder.copy(alpha = extendedColors.glassBorderAlpha)
        },
        animationSpec = tween(durationMillis = AnimationDuration.Fast),
        label = "TextFieldBorder"
    )
    
    val borderWidth by animateDpAsState(
        targetValue = if (isFocused || isError) 2.dp else 1.dp,
        animationSpec = tween(durationMillis = AnimationDuration.Fast),
        label = "TextFieldBorderWidth"
    )
    
    val labelColor by animateColorAsState(
        targetValue = when {
            isError -> MaterialTheme.colorScheme.error
            isFocused -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = AnimationDuration.Fast),
        label = "TextFieldLabelColor"
    )
    
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        else -> MaterialTheme.colorScheme.onSurface
    }
    
    val placeholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    
    Column(modifier = modifier) {
        // Label
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = labelColor,
                modifier = Modifier.padding(bottom = Dimens.Spacing.xxs, start = Dimens.Spacing.xxs)
            )
        }
        
        // Text field container
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(AppShapes.TextField)
                .background(backgroundColor)
                .border(
                    width = borderWidth,
                    color = borderColor,
                    shape = AppShapes.TextField
                )
                .padding(horizontal = Dimens.Spacing.md, vertical = Dimens.Spacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Leading icon
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = if (isFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(Dimens.Icon.md)
                    )
                    Spacer(modifier = Modifier.width(Dimens.Spacing.sm))
                }
                
                // Text input
                Box(modifier = Modifier.weight(1f)) {
                    BasicTextField(
                        value = value,
                        onValueChange = { newValue ->
                            if (maxCharacters == null || newValue.length <= maxCharacters) {
                                onValueChange(newValue)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = enabled,
                        readOnly = readOnly,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = contentColor),
                        keyboardOptions = keyboardOptions,
                        keyboardActions = keyboardActions,
                        singleLine = singleLine,
                        maxLines = maxLines,
                        visualTransformation = visualTransformation,
                        interactionSource = interactionSource,
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary)
                    )
                    
                    // Placeholder
                    if (value.isEmpty() && placeholder != null) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyLarge,
                            color = placeholderColor
                        )
                    }
                }
                
                // Trailing icon or clear button
                if (onClear != null && value.isNotEmpty()) {
                    IconButton(
                        onClick = onClear,
                        modifier = Modifier.size(Dimens.Icon.lg)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Clear,
                            contentDescription = "Clear",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(Dimens.Icon.sm)
                        )
                    }
                } else if (trailingIcon != null) {
                    trailingIcon()
                }
            }
        }
        
        // Error message or character counter
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = Dimens.Spacing.xxs, start = Dimens.Spacing.xxs, end = Dimens.Spacing.xxs),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Error message
            if (isError && errorMessage != null) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
            
            // Character counter
            if (maxCharacters != null) {
                Text(
                    text = "${value.length}/$maxCharacters",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (value.length >= maxCharacters) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

// ============================================================================
// SEARCH FIELD
// ============================================================================

/**
 * Glass-styled search field
 */
@Composable
fun GlassSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search...",
    onClear: (() -> Unit)? = null,
    onSearch: ((String) -> Unit)? = null,
    enabled: Boolean = true
) {
    GlassTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        placeholder = placeholder,
        leadingIcon = Icons.Default.Search,
        onClear = onClear,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Text,
            imeAction = ImeAction.Search
        ),
        keyboardActions = KeyboardActions(
            onSearch = { onSearch?.invoke(value) }
        )
    )
}

// ============================================================================
// PASSWORD FIELD
// ============================================================================

/**
 * Glass-styled password field with visibility toggle
 */
@Composable
fun GlassPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = "Enter password",
    isError: Boolean = false,
    errorMessage: String? = null,
    enabled: Boolean = true
) {
    var passwordVisible by remember { mutableStateOf(false) }
    
    GlassTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = label,
        placeholder = placeholder,
        isError = isError,
        errorMessage = errorMessage,
        enabled = enabled,
        visualTransformation = if (passwordVisible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done
        ),
        trailingIcon = {
            IconButton(
                onClick = { passwordVisible = !passwordVisible },
                modifier = Modifier.size(Dimens.Icon.lg)
            ) {
                Icon(
                    imageVector = if (passwordVisible) {
                        Icons.Default.VisibilityOff
                    } else {
                        Icons.Default.Visibility
                    },
                    contentDescription = if (passwordVisible) "Hide password" else "Show password",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(Dimens.Icon.sm)
                )
            }
        }
    )
}

// ============================================================================
// MULTILINE TEXT FIELD
// ============================================================================

/**
 * Glass-styled multiline text area
 */
@Composable
fun GlassTextArea(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    isError: Boolean = false,
    errorMessage: String? = null,
    enabled: Boolean = true,
    minLines: Int = 3,
    maxLines: Int = 6,
    maxCharacters: Int? = null
) {
    val extendedColors = AutoMateTheme.extendedColors
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    
    val backgroundColor by animateColorAsState(
        targetValue = when {
            !enabled -> extendedColors.glassSurface.copy(alpha = 0.3f)
            isFocused -> extendedColors.glassSurface.copy(alpha = if (isDarkTheme) 0.7f else 0.8f)
            else -> extendedColors.glassSurface.copy(alpha = if (isDarkTheme) 0.5f else 0.6f)
        },
        animationSpec = tween(durationMillis = AnimationDuration.Fast),
        label = "TextAreaBackground"
    )
    
    val borderColor by animateColorAsState(
        targetValue = when {
            isError -> MaterialTheme.colorScheme.error
            isFocused -> MaterialTheme.colorScheme.primary
            else -> extendedColors.glassBorder.copy(alpha = extendedColors.glassBorderAlpha)
        },
        animationSpec = tween(durationMillis = AnimationDuration.Fast),
        label = "TextAreaBorder"
    )
    
    val borderWidth by animateDpAsState(
        targetValue = if (isFocused || isError) 2.dp else 1.dp,
        animationSpec = tween(durationMillis = AnimationDuration.Fast),
        label = "TextAreaBorderWidth"
    )
    
    val labelColor by animateColorAsState(
        targetValue = when {
            isError -> MaterialTheme.colorScheme.error
            isFocused -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = AnimationDuration.Fast),
        label = "TextAreaLabelColor"
    )
    
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        else -> MaterialTheme.colorScheme.onSurface
    }
    
    val placeholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    
    // Calculate min height based on minLines
    val minHeight = (minLines * 24 + 32).dp
    
    Column(modifier = modifier) {
        // Label
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = labelColor,
                modifier = Modifier.padding(bottom = Dimens.Spacing.xxs, start = Dimens.Spacing.xxs)
            )
        }
        
        // Text area container
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(minHeight)
                .clip(AppShapes.TextField)
                .background(backgroundColor)
                .border(
                    width = borderWidth,
                    color = borderColor,
                    shape = AppShapes.TextField
                )
                .padding(Dimens.Spacing.md)
        ) {
            BasicTextField(
                value = value,
                onValueChange = { newValue ->
                    if (maxCharacters == null || newValue.length <= maxCharacters) {
                        onValueChange(newValue)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = contentColor),
                singleLine = false,
                maxLines = maxLines,
                interactionSource = interactionSource,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                decorationBox = { innerTextField ->
                    Box {
                        if (value.isEmpty() && placeholder != null) {
                            Text(
                                text = placeholder,
                                style = MaterialTheme.typography.bodyLarge,
                                color = placeholderColor
                            )
                        }
                        innerTextField()
                    }
                }
            )
        }
        
        // Error message or character counter
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = Dimens.Spacing.xxs, start = Dimens.Spacing.xxs, end = Dimens.Spacing.xxs),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (isError && errorMessage != null) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
            
            if (maxCharacters != null) {
                Text(
                    text = "${value.length}/$maxCharacters",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (value.length >= maxCharacters) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}
