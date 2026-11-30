package vn.antcontainer;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * Container dạng lưới (grid) 2 cột nhẹ dùng cho danh sách vùng/màn ảo bên trong {@link FloatingMenuView}.
 *
 * <p>Đảm bảo mọi cột có bề rộng bằng nhau tuyệt đối, mọi thẻ trên cùng một hàng có chiều cao bằng
 * nhau, không lỗi spec khi gỡ/thêm lại child lúc kéo thả 2 chiều, và tắt cắt biên để thẻ đang được
 * nhấc lên hiển thị trọn viền sáng.</p>
 */
final class RegionGridLayout extends ViewGroup {

    private final int columnCount;
    private final int horizontalGapPx;
    private final int verticalGapPx;
    private int[] rowHeights = new int[0];

    RegionGridLayout(Context context, int columnCount, int horizontalGapPx, int verticalGapPx) {
        super(context);
        this.columnCount = Math.max(1, columnCount);
        this.horizontalGapPx = Math.max(0, horizontalGapPx);
        this.verticalGapPx = Math.max(0, verticalGapPx);
        setClipChildren(false);
        setClipToPadding(false);
    }

    int getColumnCount() {
        return columnCount;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int padLeft = getPaddingLeft();
        int padRight = getPaddingRight();
        int padTop = getPaddingTop();
        int padBottom = getPaddingBottom();

        int availableWidth = Math.max(0, MeasureSpec.getSize(widthMeasureSpec) - padLeft - padRight);
        int cellWidth = computeCellWidth(availableWidth, columnCount, horizontalGapPx);
        int cellWidthSpec = MeasureSpec.makeMeasureSpec(cellWidth, MeasureSpec.EXACTLY);
        int unspecHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);

        int visibleCount = 0;
        int childCount = getChildCount();
        for (int i = 0; i < childCount; i++) {
            if (getChildAt(i).getVisibility() != GONE) {
                visibleCount++;
            }
        }

        int rows = visibleCount == 0 ? 0 : (visibleCount + columnCount - 1) / columnCount;
        if (rowHeights.length < rows) {
            rowHeights = new int[rows];
        }
        for (int r = 0; r < rows; r++) {
            rowHeights[r] = 0;
        }

        int visibleIndex = 0;
        for (int i = 0; i < childCount; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            child.measure(cellWidthSpec, unspecHeight);
            int row = visibleIndex / columnCount;
            if (child.getMeasuredHeight() > rowHeights[row]) {
                rowHeights[row] = child.getMeasuredHeight();
            }
            visibleIndex++;
        }

        // Đo lại các thẻ thấp hơn trong cùng hàng để mép dưới hai cột luôn phẳng đều nhau.
        visibleIndex = 0;
        for (int i = 0; i < childCount; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int row = visibleIndex / columnCount;
            int targetHeight = rowHeights[row];
            if (child.getMeasuredHeight() != targetHeight) {
                child.measure(cellWidthSpec, MeasureSpec.makeMeasureSpec(targetHeight, MeasureSpec.EXACTLY));
            }
            visibleIndex++;
        }

        int totalHeight = padTop + padBottom;
        for (int r = 0; r < rows; r++) {
            totalHeight += rowHeights[r];
            if (r > 0) {
                totalHeight += verticalGapPx;
            }
        }
        setMeasuredDimension(
                resolveSize(availableWidth + padLeft + padRight, widthMeasureSpec),
                resolveSize(totalHeight, heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int padLeft = getPaddingLeft();
        int padTop = getPaddingTop();
        int availableWidth = Math.max(0, (r - l) - padLeft - getPaddingRight());
        int cellWidth = computeCellWidth(availableWidth, columnCount, horizontalGapPx);

        int childCount = getChildCount();
        int visibleIndex = 0;
        int currentRow = -1;
        int currentTop = padTop;

        for (int i = 0; i < childCount; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int row = visibleIndex / columnCount;
            int col = visibleIndex % columnCount;
            if (row != currentRow) {
                if (currentRow >= 0 && currentRow < rowHeights.length) {
                    currentTop += rowHeights[currentRow] + verticalGapPx;
                }
                currentRow = row;
            }
            int cellLeft = padLeft + col * (cellWidth + horizontalGapPx);
            int cellHeight = row < rowHeights.length ? rowHeights[row] : child.getMeasuredHeight();
            child.layout(cellLeft, currentTop, cellLeft + cellWidth, currentTop + cellHeight);
            visibleIndex++;
        }
    }

    static int computeCellWidth(int availableWidth, int columnCount, int horizontalGapPx) {
        int cols = Math.max(1, columnCount);
        int gap = Math.max(0, horizontalGapPx);
        return Math.max(1, (availableWidth - gap * (cols - 1)) / cols);
    }

    static int computeUnopenedColumns(int availableWidthDp) {
        return availableWidthDp >= 336 ? 4 : 3;
    }
}
