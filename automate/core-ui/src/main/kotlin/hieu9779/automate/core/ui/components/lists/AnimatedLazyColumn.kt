package hieu9779.automate.core.ui.components.lists

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.Dimens
import kotlinx.coroutines.delay

/**
 * AnimatedLazyColumn - A LazyColumn with staggered item animations
 * 
 * Features:
 * - Staggered fade-in animation for items
 * - Slide-up animation for new items
 * - Configurable animation delays and durations
 * - Support for item enter/exit animations
 * 
 * @param modifier Modifier for the column
 * @param state LazyListState for scroll control
 * @param contentPadding Padding around the content
 * @param verticalArrangement Vertical arrangement of items
 * @param staggerDelayMs Delay between each item animation
 * @param content Content lambda using AnimatedLazyListScope
 */
@Composable
fun AnimatedLazyColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(Dimens.Spacing.sm),
    staggerDelayMs: Int = AnimationDuration.Stagger,
    content: LazyListScope.() -> Unit
) {
    LazyColumn(
        modifier = modifier,
        state = state,
        contentPadding = contentPadding,
        verticalArrangement = verticalArrangement,
        content = content
    )
}

/**
 * Extension function to add animated items to LazyColumn
 */
inline fun <T> LazyListScope.animatedItems(
    items: List<T>,
    noinline key: ((item: T) -> Any)? = null,
    staggerDelayMs: Int = AnimationDuration.Stagger,
    crossinline itemContent: @Composable LazyItemScope.(index: Int, item: T) -> Unit
) {
    itemsIndexed(
        items = items,
        key = key?.let { keyFn -> { _, item -> keyFn(item) } }
    ) { index, item ->
        AnimatedListItem(
            index = index,
            staggerDelayMs = staggerDelayMs
        ) {
            itemContent(index, item)
        }
    }
}

/**
 * Animated wrapper for list items with staggered entry animation
 */
@Composable
fun LazyItemScope.AnimatedListItem(
    index: Int,
    staggerDelayMs: Int = AnimationDuration.Stagger,
    content: @Composable () -> Unit
) {
    val visibleState = remember {
        MutableTransitionState(false).apply {
            targetState = false
        }
    }
    
    LaunchedEffect(Unit) {
        delay((index * staggerDelayMs).toLong())
        visibleState.targetState = true
    }
    
    AnimatedVisibility(
        visibleState = visibleState,
        enter = fadeIn(
            animationSpec = tween(durationMillis = AnimationDuration.Normal)
        ) + slideInVertically(
            initialOffsetY = { it / 4 },
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            )
        ),
        exit = fadeOut(
            animationSpec = tween(durationMillis = AnimationDuration.Fast)
        ) + slideOutVertically(
            targetOffsetY = { -it / 4 },
            animationSpec = tween(durationMillis = AnimationDuration.Fast)
        )
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

/**
 * Animated item with scale effect for emphasized entry
 */
@Composable
fun LazyItemScope.ScaleAnimatedListItem(
    index: Int,
    staggerDelayMs: Int = AnimationDuration.Stagger,
    content: @Composable () -> Unit
) {
    val visibleState = remember {
        MutableTransitionState(false).apply {
            targetState = false
        }
    }
    
    LaunchedEffect(Unit) {
        delay((index * staggerDelayMs).toLong())
        visibleState.targetState = true
    }
    
    AnimatedVisibility(
        visibleState = visibleState,
        enter = fadeIn(
            animationSpec = tween(durationMillis = AnimationDuration.Normal)
        ) + scaleIn(
            initialScale = 0.9f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            )
        ),
        exit = fadeOut(
            animationSpec = tween(durationMillis = AnimationDuration.Fast)
        ) + scaleOut(
            targetScale = 0.9f,
            animationSpec = tween(durationMillis = AnimationDuration.Fast)
        )
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

/**
 * Simple fade-in animated item (no slide)
 */
@Composable
fun LazyItemScope.FadeAnimatedListItem(
    index: Int,
    staggerDelayMs: Int = AnimationDuration.Stagger,
    content: @Composable () -> Unit
) {
    val visibleState = remember {
        MutableTransitionState(false).apply {
            targetState = false
        }
    }
    
    LaunchedEffect(Unit) {
        delay((index * staggerDelayMs).toLong())
        visibleState.targetState = true
    }
    
    AnimatedVisibility(
        visibleState = visibleState,
        enter = fadeIn(
            animationSpec = tween(durationMillis = AnimationDuration.Normal)
        ),
        exit = fadeOut(
            animationSpec = tween(durationMillis = AnimationDuration.Fast)
        )
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

/**
 * Animated item with item key for compose stability
 * Use this when items can be reordered or filtered
 */
@Composable
fun AnimatedItemContainer(
    key: Any,
    visible: Boolean = true,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(
            animationSpec = tween(durationMillis = AnimationDuration.Normal)
        ) + slideInVertically(
            initialOffsetY = { it / 2 },
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            )
        ),
        exit = fadeOut(
            animationSpec = tween(durationMillis = AnimationDuration.Fast)
        ) + slideOutVertically(
            targetOffsetY = { -it / 2 },
            animationSpec = tween(durationMillis = AnimationDuration.Fast)
        )
    ) {
        content()
    }
}

/**
 * Expandable section with animated content
 * Used for group expand/collapse animations
 */
@Composable
fun ExpandableSection(
    expanded: Boolean,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = expanded,
        enter = fadeIn(
            animationSpec = tween(durationMillis = AnimationDuration.Normal)
        ) + slideInVertically(
            initialOffsetY = { -it / 4 },
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium
            )
        ),
        exit = fadeOut(
            animationSpec = tween(durationMillis = AnimationDuration.Fast)
        ) + slideOutVertically(
            targetOffsetY = { -it / 4 },
            animationSpec = tween(durationMillis = AnimationDuration.Fast)
        )
    ) {
        content()
    }
}
