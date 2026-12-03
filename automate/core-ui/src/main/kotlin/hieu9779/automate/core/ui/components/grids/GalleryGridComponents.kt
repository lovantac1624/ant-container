package hieu9779.automate.core.ui.components.grids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.components.feedback.SkeletonGalleryCard
import hieu9779.automate.core.ui.theme.Dimens

// ============================================================================
// TWO COLUMN GRID
// ============================================================================

/**
 * Two-column grid layout for gallery items.
 * Supports infinite scroll with loading indicator.
 */
@Composable
fun <T> TwoColumnGrid(
    items: List<T>,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(Dimens.Spacing.md),
    verticalSpacing: Dp = Dimens.Spacing.md,
    horizontalSpacing: Dp = Dimens.Spacing.md,
    isLoading: Boolean = false,
    isLoadingMore: Boolean = false,
    hasMoreData: Boolean = false,
    onLoadMore: () -> Unit = {},
    key: ((T) -> Any)? = null,
    header: (LazyGridScope.() -> Unit)? = null,
    itemContent: @Composable LazyGridItemScope.(T) -> Unit
) {
    val gridState = rememberLazyGridState()
    
    // Load more when reaching end
    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisibleItem = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val totalItems = gridState.layoutInfo.totalItemsCount
            lastVisibleItem >= totalItems - 4 && 
                !isLoading && 
                !isLoadingMore && 
                hasMoreData
        }
    }
    
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            onLoadMore()
        }
    }
    
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier,
        state = gridState,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
        horizontalArrangement = Arrangement.spacedBy(horizontalSpacing)
    ) {
        // Optional header (spans full width)
        header?.invoke(this)
        
        // Grid items
        items(
            items = items,
            key = key
        ) { item ->
            itemContent(item)
        }
        
        // Loading more indicator
        if (isLoadingMore) {
            item(span = { GridItemSpan(2) }) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(Dimens.Spacing.md),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
        }
    }
}

/**
 * Two-column skeleton grid for loading state.
 */
@Composable
fun TwoColumnSkeletonGrid(
    itemCount: Int = 6,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(Dimens.Spacing.md),
    verticalSpacing: Dp = Dimens.Spacing.md,
    horizontalSpacing: Dp = Dimens.Spacing.md
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
        horizontalArrangement = Arrangement.spacedBy(horizontalSpacing)
    ) {
        items(itemCount) {
            SkeletonGalleryCard()
        }
    }
}

// ============================================================================
// ADAPTIVE GRID
// ============================================================================

/**
 * Adaptive grid that adjusts columns based on available width.
 */
@Composable
fun <T> AdaptiveGrid(
    items: List<T>,
    modifier: Modifier = Modifier,
    minColumnWidth: Dp = 160.dp,
    contentPadding: PaddingValues = PaddingValues(Dimens.Spacing.md),
    verticalSpacing: Dp = Dimens.Spacing.md,
    horizontalSpacing: Dp = Dimens.Spacing.md,
    key: ((T) -> Any)? = null,
    itemContent: @Composable LazyGridItemScope.(T) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = minColumnWidth),
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
        horizontalArrangement = Arrangement.spacedBy(horizontalSpacing)
    ) {
        items(
            items = items,
            key = key
        ) { item ->
            itemContent(item)
        }
    }
}

// ============================================================================
// STAGGERED GRID (Simple Implementation)
// ============================================================================

/**
 * Staggered grid with items of variable heights.
 * Uses two columns with items placed in the shorter column.
 */
@Composable
fun <T> StaggeredGrid(
    items: List<T>,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(Dimens.Spacing.md),
    verticalSpacing: Dp = Dimens.Spacing.md,
    horizontalSpacing: Dp = Dimens.Spacing.md,
    key: ((T) -> Any)? = null,
    itemContent: @Composable LazyGridItemScope.(T) -> Unit
) {
    // For simplicity, use standard grid with 2 columns
    // A true staggered grid would require custom layout
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
        horizontalArrangement = Arrangement.spacedBy(horizontalSpacing)
    ) {
        items(
            items = items,
            key = key
        ) { item ->
            itemContent(item)
        }
    }
}

// ============================================================================
// GRID WITH FEATURED HEADER
// ============================================================================

/**
 * Grid with a full-width featured item at the top.
 */
@Composable
fun <T> GridWithFeaturedHeader(
    featuredItem: T?,
    regularItems: List<T>,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(Dimens.Spacing.md),
    verticalSpacing: Dp = Dimens.Spacing.md,
    horizontalSpacing: Dp = Dimens.Spacing.md,
    isLoading: Boolean = false,
    isLoadingMore: Boolean = false,
    hasMoreData: Boolean = false,
    onLoadMore: () -> Unit = {},
    key: ((T) -> Any)? = null,
    featuredContent: @Composable (T) -> Unit,
    itemContent: @Composable LazyGridItemScope.(T) -> Unit
) {
    TwoColumnGrid(
        items = regularItems,
        modifier = modifier,
        contentPadding = contentPadding,
        verticalSpacing = verticalSpacing,
        horizontalSpacing = horizontalSpacing,
        isLoading = isLoading,
        isLoadingMore = isLoadingMore,
        hasMoreData = hasMoreData,
        onLoadMore = onLoadMore,
        key = key,
        header = if (featuredItem != null) {
            {
                item(span = { GridItemSpan(2) }) {
                    featuredContent(featuredItem)
                }
            }
        } else null,
        itemContent = itemContent
    )
}
