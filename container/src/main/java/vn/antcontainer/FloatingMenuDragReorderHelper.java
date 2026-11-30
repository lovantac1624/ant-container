package vn.antcontainer;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Hỗ trợ nhấn giữ trên lưới {@link RegionGridLayout} của {@link FloatingMenuView}:
 *
 * <ul>
 *   <li>Chạm nhanh hoặc vuốt cuộn tức thì vẫn chuyển nguyên sự kiện cho nút bấm, đổi tên inline và
 *       {@link ScrollView} cuộn bình thường.</li>
 *   <li>Nhấn giữ (~350ms) rồi kéo đi (>= ngưỡng kéo) sẽ nhấc thẻ lên và dồn dịch 2 chiều theo X/Y
 *       để đổi vị trí, kèm tự cuộn dọc ở mép trên/dưới.</li>
 *   <li>Với nhóm {@link #SECTION_UNOPENED}: nhấn giữ rồi thả tay tại chỗ (hoặc giữ yên thêm
 *       ~500ms mà không kéo, hoặc khi nhóm chỉ có 1 thẻ) sẽ gọi
 *       {@link Callback#onLongPressAction(int, View, int)} để hiện nhanh nút Shortcut và Xóa mà
 *       không làm phình chiều cao danh sách khi dùng thường ngày.</li>
 * </ul>
 */
final class FloatingMenuDragReorderHelper {

    static final int SECTION_RUNNING = 1;
    static final int SECTION_UNOPENED = 2;

    private static final long MIN_LONG_PRESS_MS = 250L;
    private static final long MAX_LONG_PRESS_MS = 350L;
    private static final long HOLD_ACTION_EXTRA_MS = 500L;
    private static final long SWAP_ANIM_DURATION_MS = 150L;
    private static final float DRAG_CONFIRM_MIN_DP = 12f;
    private static final float EDGE_ZONE_DP = 56f;
    private static final float MAX_AUTO_SCROLL_DP_PER_SEC = 520f;
    private static final float DRAG_ELEVATION_DP = 12f;
    private static final float HIT_INSET_FRACTION = 0.12f;
    private static final float MAX_HIT_INSET_PX = 16f;
    private static final DecelerateInterpolator SWAP_INTERPOLATOR = new DecelerateInterpolator();

    interface SuperTouchDispatcher {
        boolean dispatch(MotionEvent event);
    }

    interface Callback {
        void onSectionReordered(int section, List<Integer> orderedRegionIds);
        void onLongPressAction(int regionId, View cell, int section);
        void onDragEnded();
    }

    static final class RowMeta {
        final int regionId;
        final int section;
        final int normalBackgroundResId;
        final int dragBackgroundResId;

        RowMeta(int regionId, int section, int normalBackgroundResId, int dragBackgroundResId) {
            this.regionId = regionId;
            this.section = section;
            this.normalBackgroundResId = normalBackgroundResId;
            this.dragBackgroundResId = dragBackgroundResId;
        }
    }

    static void bindRow(View card, int regionId, int section,
                        int normalBackgroundResId, int dragBackgroundResId) {
        card.setTag(R.id.tag_region_row_meta,
                new RowMeta(regionId, section, normalBackgroundResId, dragBackgroundResId));
    }

    private static RowMeta getRowMeta(View view) {
        if (view == null) return null;
        Object tag = view.getTag(R.id.tag_region_row_meta);
        return tag instanceof RowMeta ? (RowMeta) tag : null;
    }

    private final ScrollView scrollView;
    private final LinearLayout listContainer;
    private final float density;
    private final int touchSlop;
    private final float dragConfirmSlopPx;
    private final long longPressDelayMs;
    private final Callback callback;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final int[] locationBuf = new int[2];

    private SuperTouchDispatcher lastSuperDispatcher;
    private RegionGridLayout pendingGrid;
    private View pendingCell;
    private int activePointerId = MotionEvent.INVALID_POINTER_ID;
    private long downTimeMs;
    private float downRawX;
    private float downRawY;
    private float lastRawX;
    private float lastRawY;
    private float lastLocalX;
    private float lastLocalY;

    private boolean consumeRemainingGesture;
    private boolean dragging;
    private boolean dragMoved;
    private float dragStartRawX;
    private float dragStartRawY;
    private RegionGridLayout activeGrid;
    private View draggedView;
    private RowMeta draggedMeta;
    private int initialLogicalIndex = -1;
    private int currentLogicalIndex = -1;
    private float grabOffsetX;
    private float grabOffsetY;
    private float draggedWidth;
    private float draggedHeight;
    private float dragMinLeft;
    private float dragMaxLeft;
    private float dragMinTop;
    private float dragMaxTop;

    private final List<View> logicalViews = new ArrayList<>();
    private final Map<View, Float> originalBaseLeft = new IdentityHashMap<>();
    private final Map<View, Float> originalBaseTop = new IdentityHashMap<>();
    private float[] slotLefts = new float[0];
    private float[] slotTops = new float[0];
    private float[] slotWidths = new float[0];
    private float[] slotHeights = new float[0];

    private boolean autoScrollRunning;
    private long lastAutoScrollFrameMs;
    private float autoScrollRemainderPx;

    private final Runnable longPressRunnable = this::beginDragFromPending;
    private final Runnable holdActionRunnable = this::triggerHoldActionWhileDown;
    private final Runnable autoScrollRunnable = this::stepAutoScroll;

    FloatingMenuDragReorderHelper(ScrollView scrollView, LinearLayout listContainer,
                                  float density, Callback callback) {
        this.scrollView = scrollView;
        this.listContainer = listContainer;
        this.density = density;
        this.callback = callback;
        ViewConfiguration vc = ViewConfiguration.get(scrollView.getContext());
        this.touchSlop = Math.max(8, vc.getScaledTouchSlop());
        this.dragConfirmSlopPx = Math.max(this.touchSlop, DRAG_CONFIRM_MIN_DP * density);
        long systemTimeout = ViewConfiguration.getLongPressTimeout();
        this.longPressDelayMs = Math.min(MAX_LONG_PRESS_MS,
                Math.max(MIN_LONG_PRESS_MS, systemTimeout - 50L));
    }

    boolean isDragging() {
        return dragging;
    }

    /**
     * Gọi từ {@code card.dispatchTouchEvent}. Trả về {@code true} khi helper đã tiêu thụ hoàn toàn
     * sự kiện (đang kéo thả hoặc đã kích hoạt tùy chọn giữ yên và đang nuốt phần cử chỉ còn lại).
     */
    boolean onDispatchTouchEvent(MotionEvent event, SuperTouchDispatcher superDispatcher) {
        lastSuperDispatcher = superDispatcher;
        int action = event.getActionMasked();

        if (consumeRemainingGesture) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                consumeRemainingGesture = false;
                activePointerId = MotionEvent.INVALID_POINTER_ID;
            }
            return true;
        }

        if (dragging) {
            handleActiveDragEvent(event, action);
            return true;
        }

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                cancelPendingLongPress();
                if (!containsEditText(listContainer)) {
                    armPendingCellAt(event);
                }
                break;

            case MotionEvent.ACTION_POINTER_DOWN:
                cancelPendingLongPress();
                break;

            case MotionEvent.ACTION_MOVE:
                if (pendingCell != null) {
                    int idx = event.findPointerIndex(activePointerId);
                    if (idx < 0) {
                        cancelPendingLongPress();
                    } else {
                        lastRawX = readRawX(event, idx);
                        lastRawY = readRawY(event, idx);
                        lastLocalX = event.getX(idx);
                        lastLocalY = event.getY(idx);
                        float dx = Math.abs(lastRawX - downRawX);
                        float dy = Math.abs(lastRawY - downRawY);
                        if (dx > touchSlop || dy > touchSlop) {
                            cancelPendingLongPress();
                        }
                    }
                }
                break;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                cancelPendingLongPress();
                break;

            default:
                break;
        }
        return false;
    }

    void cancel() {
        cancelPendingLongPress();
        handler.removeCallbacks(holdActionRunnable);
        consumeRemainingGesture = false;
        if (dragging) {
            finishDrag(false, false);
        }
    }

    private void cancelPendingLongPress() {
        handler.removeCallbacks(longPressRunnable);
        pendingGrid = null;
        pendingCell = null;
        if (!dragging) {
            activePointerId = MotionEvent.INVALID_POINTER_ID;
        }
    }

    private void armPendingCellAt(MotionEvent event) {
        if (!scrollView.isAttachedToWindow()) return;
        float rawX = event.getRawX();
        float rawY = event.getRawY();
        scrollView.getLocationOnScreen(locationBuf);
        int svLeft = locationBuf[0];
        int svTop = locationBuf[1];
        if (rawX < svLeft || rawX > svLeft + scrollView.getWidth()
                || rawY < svTop || rawY > svTop + scrollView.getHeight()) {
            return;
        }
        int sectionCount = listContainer.getChildCount();
        for (int s = 0; s < sectionCount; s++) {
            View child = listContainer.getChildAt(s);
            if (!(child instanceof RegionGridLayout)) continue;
            RegionGridLayout grid = (RegionGridLayout) child;
            for (int i = 0; i < grid.getChildCount(); i++) {
                View cell = grid.getChildAt(i);
                RowMeta meta = getRowMeta(cell);
                if (meta == null || cell.getVisibility() != View.VISIBLE) continue;
                boolean canReorder = grid.getChildCount() >= 2;
                boolean hasHoldAction = meta.section == SECTION_UNOPENED;
                if (!canReorder && !hasHoldAction) continue;

                cell.getLocationOnScreen(locationBuf);
                int left = locationBuf[0];
                int top = locationBuf[1];
                if (rawX >= left && rawX <= left + cell.getWidth()
                        && rawY >= top && rawY <= top + cell.getHeight()) {
                    pendingGrid = grid;
                    pendingCell = cell;
                    activePointerId = event.getPointerId(0);
                    downTimeMs = event.getDownTime();
                    downRawX = rawX;
                    downRawY = rawY;
                    lastRawX = rawX;
                    lastRawY = rawY;
                    lastLocalX = event.getX();
                    lastLocalY = event.getY();
                    handler.postDelayed(longPressRunnable, longPressDelayMs);
                    return;
                }
            }
        }
    }

    private static boolean containsEditText(View root) {
        if (root instanceof EditText) {
            return root.getVisibility() == View.VISIBLE;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsEditText(group.getChildAt(i))) {
                    return true;
                }
            }
        }
        return false;
    }

    private void dispatchSyntheticCancelToHost() {
        if (lastSuperDispatcher == null) return;
        long now = SystemClock.uptimeMillis();
        MotionEvent cancelEvent = MotionEvent.obtain(
                downTimeMs, now, MotionEvent.ACTION_CANCEL, lastLocalX, lastLocalY, 0);
        try {
            lastSuperDispatcher.dispatch(cancelEvent);
        } finally {
            cancelEvent.recycle();
        }
    }

    private void beginDragFromPending() {
        RegionGridLayout grid = pendingGrid;
        View target = pendingCell;
        pendingGrid = null;
        pendingCell = null;
        if (grid == null || target == null || dragging
                || !scrollView.isAttachedToWindow()
                || target.getParent() != grid
                || containsEditText(listContainer)) {
            return;
        }
        RowMeta meta = getRowMeta(target);
        if (meta == null) return;

        int count = grid.getChildCount();
        // Nếu nhóm chưa mở chỉ có 1 thẻ thì không cần kéo thả -> mở ngay dải nút Shortcut/Xóa.
        if (count < 2) {
            if (meta.section == SECTION_UNOPENED) {
                dispatchSyntheticCancelToHost();
                target.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                consumeRemainingGesture = true;
                if (callback != null) {
                    callback.onLongPressAction(meta.regionId, target, meta.section);
                }
            }
            return;
        }

        logicalViews.clear();
        originalBaseLeft.clear();
        originalBaseTop.clear();
        slotLefts = new float[count];
        slotTops = new float[count];
        slotWidths = new float[count];
        slotHeights = new float[count];

        int startLogical = -1;
        for (int i = 0; i < count; i++) {
            View cell = grid.getChildAt(i);
            if (getRowMeta(cell) == null) {
                logicalViews.clear();
                return;
            }
            if (cell == target) {
                startLogical = i;
            }
            logicalViews.add(cell);
            float left = cell.getLeft();
            float top = cell.getTop();
            originalBaseLeft.put(cell, left);
            originalBaseTop.put(cell, top);
            slotLefts[i] = left;
            slotTops[i] = top;
            slotWidths[i] = cell.getWidth();
            slotHeights[i] = cell.getHeight();
        }
        if (startLogical < 0) {
            logicalViews.clear();
            return;
        }

        activeGrid = grid;
        draggedView = target;
        draggedMeta = meta;
        initialLogicalIndex = startLogical;
        currentLogicalIndex = startLogical;
        dragMoved = false;
        dragStartRawX = lastRawX;
        dragStartRawY = lastRawY;
        draggedWidth = target.getWidth();
        draggedHeight = target.getHeight();

        dragMinLeft = grid.getPaddingLeft();
        dragMaxLeft = Math.max(dragMinLeft, grid.getWidth() - grid.getPaddingRight() - draggedWidth);
        dragMinTop = grid.getPaddingTop();
        dragMaxTop = Math.max(dragMinTop, grid.getHeight() - grid.getPaddingBottom() - draggedHeight);

        scrollView.getLocationOnScreen(locationBuf);
        float fingerGridX = lastRawX - (locationBuf[0] + listContainer.getLeft() + grid.getLeft());
        float fingerGridY = (lastRawY - locationBuf[1]) + scrollView.getScrollY()
                - listContainer.getTop() - grid.getTop();
        grabOffsetX = clamp(fingerGridX - target.getLeft(), 0f, Math.max(1f, draggedWidth));
        grabOffsetY = clamp(fingerGridY - target.getTop(), 0f, Math.max(1f, draggedHeight));

        dragging = true;

        dispatchSyntheticCancelToHost();
        scrollView.requestDisallowInterceptTouchEvent(true);

        draggedView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        draggedView.setBackgroundResource(meta.dragBackgroundResId);
        draggedView.animate().cancel();
        draggedView.setTranslationZ(DRAG_ELEVATION_DP * density);
        draggedView.animate()
                .scaleX(1.04f)
                .scaleY(1.04f)
                .alpha(0.94f)
                .setDuration(110L)
                .start();

        if (meta.section == SECTION_UNOPENED) {
            handler.removeCallbacks(holdActionRunnable);
            handler.postDelayed(holdActionRunnable, HOLD_ACTION_EXTRA_MS);
        }

        updateDragPosition();
        ensureAutoScrollLoop();
    }

    private void triggerHoldActionWhileDown() {
        if (!dragging || dragMoved || draggedView == null || draggedMeta == null
                || draggedMeta.section != SECTION_UNOPENED) {
            return;
        }
        performSwapHaptic();
        consumeRemainingGesture = true;
        finishDrag(false, true);
    }

    private void handleActiveDragEvent(MotionEvent event, int action) {
        switch (action) {
            case MotionEvent.ACTION_MOVE:
                int ptrIndex = event.findPointerIndex(activePointerId);
                if (ptrIndex >= 0) {
                    lastRawX = readRawX(event, ptrIndex);
                    lastRawY = readRawY(event, ptrIndex);
                    if (!dragMoved && hasExceededDragThreshold(
                            lastRawX - dragStartRawX, lastRawY - dragStartRawY, dragConfirmSlopPx)) {
                        dragMoved = true;
                        handler.removeCallbacks(holdActionRunnable);
                    }
                    updateDragPosition();
                    ensureAutoScrollLoop();
                }
                break;

            case MotionEvent.ACTION_POINTER_UP:
                int liftedIndex = event.getActionIndex();
                if (event.getPointerId(liftedIndex) == activePointerId) {
                    boolean triggerAction = !dragMoved
                            && draggedMeta != null
                            && draggedMeta.section == SECTION_UNOPENED;
                    finishDrag(!triggerAction, triggerAction);
                }
                break;

            case MotionEvent.ACTION_UP: {
                boolean triggerAction = !dragMoved
                        && draggedMeta != null
                        && draggedMeta.section == SECTION_UNOPENED;
                finishDrag(!triggerAction, triggerAction);
                break;
            }

            case MotionEvent.ACTION_CANCEL:
                finishDrag(false, false);
                break;

            default:
                break;
        }
    }

    private void updateDragPosition() {
        if (!dragging || draggedView == null || activeGrid == null) return;
        scrollView.getLocationOnScreen(locationBuf);
        float fingerGridX = lastRawX - (locationBuf[0] + listContainer.getLeft() + activeGrid.getLeft());
        float fingerGridY = (lastRawY - locationBuf[1]) + scrollView.getScrollY()
                - listContainer.getTop() - activeGrid.getTop();
        float desiredLeft = clamp(fingerGridX - grabOffsetX, dragMinLeft, dragMaxLeft);
        float desiredTop = clamp(fingerGridY - grabOffsetY, dragMinTop, dragMaxTop);

        draggedView.setTranslationX(desiredLeft - safeFloat(originalBaseLeft.get(draggedView)));
        draggedView.setTranslationY(desiredTop - safeFloat(originalBaseTop.get(draggedView)));

        float centerX = desiredLeft + (draggedWidth * 0.5f);
        float centerY = desiredTop + (draggedHeight * 0.5f);
        int targetIndex = computeGridTargetIndex(
                centerX, centerY, slotLefts, slotTops, slotWidths, slotHeights, currentLogicalIndex);
        if (targetIndex != currentLogicalIndex
                && targetIndex >= 0 && targetIndex < logicalViews.size()) {
            dragMoved = true;
            handler.removeCallbacks(holdActionRunnable);
            View moved = logicalViews.remove(currentLogicalIndex);
            logicalViews.add(targetIndex, moved);
            currentLogicalIndex = targetIndex;
            animateDisplacedSiblings();
            performSwapHaptic();
        }
    }

    private void animateDisplacedSiblings() {
        int count = logicalViews.size();
        for (int i = 0; i < count; i++) {
            View v = logicalViews.get(i);
            if (v == draggedView) continue;
            float targetTx = slotLefts[i] - safeFloat(originalBaseLeft.get(v));
            float targetTy = slotTops[i] - safeFloat(originalBaseTop.get(v));
            if (Math.abs(v.getTranslationX() - targetTx) > 0.5f
                    || Math.abs(v.getTranslationY() - targetTy) > 0.5f) {
                v.animate().cancel();
                v.animate()
                        .translationX(targetTx)
                        .translationY(targetTy)
                        .setDuration(SWAP_ANIM_DURATION_MS)
                        .setInterpolator(SWAP_INTERPOLATOR)
                        .start();
            }
        }
    }

    private void performSwapHaptic() {
        if (draggedView == null) return;
        int feedback = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1
                ? HapticFeedbackConstants.TEXT_HANDLE_MOVE
                : HapticFeedbackConstants.CLOCK_TICK;
        draggedView.performHapticFeedback(feedback);
    }

    private void ensureAutoScrollLoop() {
        if (!dragging || !dragMoved || autoScrollRunning) return;
        float velocity = currentAutoScrollVelocity();
        if (velocity == 0f) return;
        autoScrollRunning = true;
        lastAutoScrollFrameMs = SystemClock.uptimeMillis();
        autoScrollRemainderPx = 0f;
        scrollView.postOnAnimation(autoScrollRunnable);
    }

    private float currentAutoScrollVelocity() {
        if (!dragging || !dragMoved || !scrollView.isAttachedToWindow()) return 0f;
        int viewportHeight = scrollView.getHeight();
        if (viewportHeight <= 0) return 0f;
        scrollView.getLocationOnScreen(locationBuf);
        float relY = lastRawY - locationBuf[1];
        float edgeZone = Math.min(EDGE_ZONE_DP * density, viewportHeight / 3f);
        float velocity = computeAutoScrollVelocity(
                relY, viewportHeight, edgeZone, MAX_AUTO_SCROLL_DP_PER_SEC * density);
        if (velocity < 0f && !scrollView.canScrollVertically(-1)) {
            return 0f;
        }
        if (velocity > 0f && !scrollView.canScrollVertically(1)) {
            return 0f;
        }
        return velocity;
    }

    private void stepAutoScroll() {
        if (!dragging) {
            autoScrollRunning = false;
            return;
        }
        float velocity = currentAutoScrollVelocity();
        if (velocity == 0f) {
            autoScrollRunning = false;
            autoScrollRemainderPx = 0f;
            return;
        }
        long now = SystemClock.uptimeMillis();
        long elapsedMs = Math.max(1L, Math.min(50L, now - lastAutoScrollFrameMs));
        lastAutoScrollFrameMs = now;

        float delta = (velocity * (elapsedMs / 1000f)) + autoScrollRemainderPx;
        int stepPx = Math.round(delta);
        autoScrollRemainderPx = delta - stepPx;

        if (stepPx != 0) {
            int before = scrollView.getScrollY();
            scrollView.scrollBy(0, stepPx);
            if (scrollView.getScrollY() != before) {
                updateDragPosition();
            }
        }
        if (dragging && currentAutoScrollVelocity() != 0f) {
            scrollView.postOnAnimation(autoScrollRunnable);
        } else {
            autoScrollRunning = false;
            autoScrollRemainderPx = 0f;
        }
    }

    private void finishDrag(boolean commitReorder, boolean triggerHoldAction) {
        handler.removeCallbacks(holdActionRunnable);
        scrollView.removeCallbacks(autoScrollRunnable);
        autoScrollRunning = false;
        autoScrollRemainderPx = 0f;

        RegionGridLayout grid = activeGrid;
        View targetView = draggedView;
        RowMeta targetMeta = draggedMeta;
        boolean orderChanged = commitReorder
                && grid != null
                && currentLogicalIndex != initialLogicalIndex
                && logicalViews.size() == grid.getChildCount();

        int committedSection = targetMeta != null ? targetMeta.section : 0;
        List<View> orderedViewsCopy = new ArrayList<>(logicalViews);
        List<Integer> orderedIds = null;

        for (View v : orderedViewsCopy) {
            v.animate().cancel();
            v.setTranslationX(0f);
            v.setTranslationY(0f);
            v.setTranslationZ(0f);
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setAlpha(1f);
        }
        if (targetView != null && targetMeta != null) {
            targetView.setBackgroundResource(targetMeta.normalBackgroundResId);
        }

        scrollView.requestDisallowInterceptTouchEvent(false);

        if (orderChanged) {
            orderedIds = new ArrayList<>(orderedViewsCopy.size());
            grid.removeAllViews();
            for (View v : orderedViewsCopy) {
                grid.addView(v);
                RowMeta meta = getRowMeta(v);
                if (meta != null) {
                    orderedIds.add(meta.regionId);
                }
            }
        }

        dragging = false;
        dragMoved = false;
        activeGrid = null;
        draggedView = null;
        draggedMeta = null;
        if (!consumeRemainingGesture) {
            activePointerId = MotionEvent.INVALID_POINTER_ID;
        }
        initialLogicalIndex = -1;
        currentLogicalIndex = -1;
        logicalViews.clear();
        originalBaseLeft.clear();
        originalBaseTop.clear();
        slotLefts = new float[0];
        slotTops = new float[0];
        slotWidths = new float[0];
        slotHeights = new float[0];

        if (orderChanged && orderedIds != null && orderedIds.size() >= 2 && callback != null) {
            callback.onSectionReordered(committedSection, orderedIds);
        } else if (triggerHoldAction && targetView != null && targetMeta != null && callback != null) {
            callback.onLongPressAction(targetMeta.regionId, targetView, targetMeta.section);
        }
        if (callback != null) {
            callback.onDragEnded();
        }
    }

    /**
     * Phân biệt cử chỉ giữ yên (để hiện tùy chọn Shortcut/Xóa) với cử chỉ bắt đầu kéo đổi vị trí.
     */
    static boolean hasExceededDragThreshold(float dx, float dy, float thresholdPx) {
        if (thresholdPx <= 0f) {
            return dx != 0f || dy != 0f;
        }
        return (dx * dx) + (dy * dy) >= (thresholdPx * thresholdPx);
    }

    /**
     * Xác định chỉ số ô lưới đích dựa vào tọa độ tâm của thẻ đang kéo.
     */
    static int computeGridTargetIndex(float draggedCenterX, float draggedCenterY,
                                      float[] slotLefts, float[] slotTops,
                                      float[] slotWidths, float[] slotHeights,
                                      int currentIndex) {
        if (slotLefts == null || slotTops == null || slotWidths == null || slotHeights == null) {
            return currentIndex;
        }
        int count = slotLefts.length;
        if (count == 0 || slotTops.length != count
                || slotWidths.length != count || slotHeights.length != count
                || currentIndex < 0 || currentIndex >= count) {
            return currentIndex;
        }
        if (draggedCenterX >= slotLefts[currentIndex]
                && draggedCenterX <= slotLefts[currentIndex] + slotWidths[currentIndex]
                && draggedCenterY >= slotTops[currentIndex]
                && draggedCenterY <= slotTops[currentIndex] + slotHeights[currentIndex]) {
            return currentIndex;
        }
        for (int i = 0; i < count; i++) {
            if (i == currentIndex) continue;
            float insetX = Math.min(slotWidths[i] * HIT_INSET_FRACTION, MAX_HIT_INSET_PX);
            float insetY = Math.min(slotHeights[i] * HIT_INSET_FRACTION, MAX_HIT_INSET_PX);
            if (draggedCenterX >= slotLefts[i] + insetX
                    && draggedCenterX <= slotLefts[i] + slotWidths[i] - insetX
                    && draggedCenterY >= slotTops[i] + insetY
                    && draggedCenterY <= slotTops[i] + slotHeights[i] - insetY) {
                return i;
            }
        }
        int last = count - 1;
        float lastInsetY = Math.min(slotHeights[last] * HIT_INSET_FRACTION, MAX_HIT_INSET_PX);
        if (currentIndex != last
                && draggedCenterY >= slotTops[last] + lastInsetY
                && draggedCenterX > slotLefts[last] + slotWidths[last]) {
            return last;
        }
        return currentIndex;
    }

    /**
     * Tính vận tốc tự động cuộn dọc (px/giây) khi ngón tay tiến vào vùng biên trên/dưới của ScrollView.
     */
    static float computeAutoScrollVelocity(float fingerRelY, float viewportHeight,
                                           float edgeZonePx, float maxSpeedPxPerSec) {
        if (viewportHeight <= 0f || edgeZonePx <= 0f || maxSpeedPxPerSec <= 0f) {
            return 0f;
        }
        if (fingerRelY < edgeZonePx) {
            float ratio = clamp((edgeZonePx - fingerRelY) / edgeZonePx, 0f, 1f);
            return -maxSpeedPxPerSec * (0.25f + 0.75f * ratio * ratio);
        }
        float bottomThreshold = viewportHeight - edgeZonePx;
        if (fingerRelY > bottomThreshold) {
            float ratio = clamp((fingerRelY - bottomThreshold) / edgeZonePx, 0f, 1f);
            return maxSpeedPxPerSec * (0.25f + 0.75f * ratio * ratio);
        }
        return 0f;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float safeFloat(Float value) {
        return value != null ? value : 0f;
    }

    private static float readRawX(MotionEvent event, int pointerIndex) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return event.getRawX(pointerIndex);
        }
        return event.getRawX();
    }

    private static float readRawY(MotionEvent event, int pointerIndex) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return event.getRawY(pointerIndex);
        }
        return event.getRawY();
    }
}
