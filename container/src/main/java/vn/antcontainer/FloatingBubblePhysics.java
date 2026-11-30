package vn.antcontainer;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;

/**
 * Xử lý kéo thả, quán tính hít mép (fling snap) và tự động thu gọn vào cạnh màn hình
 * cho nút nổi dùng chung của FloatingBubbleManager.
 */
final class FloatingBubblePhysics {

    interface Host {
        void removeIdleDockCallback();
        void resetIdleTimer();
        void onDismissMenu(Context context);
        void onShowMenu(Context context);
        void onToggleMenu(Context context, long downTime);
        void onUpdateBadge();
        boolean isMenuAttached();
    }

    private boolean isDocked = false;
    private boolean isSnappedLeft = true;
    private ValueAnimator snapAnimator;
    private ValueAnimator dockAnimator;

    boolean isDocked() {
        return isDocked;
    }

    void reset() {
        cancelAnimations();
        isSnappedLeft = true;
        isDocked = false;
    }

    void cancelAnimations() {
        if (snapAnimator != null && snapAnimator.isRunning()) {
            snapAnimator.cancel();
        }
        if (dockAnimator != null && dockAnimator.isRunning()) {
            dockAnimator.cancel();
        }
    }

    void attachTouchListener(Context context, WindowManager wm, View bubble,
                             WindowManager.LayoutParams params,
                             View dockIndicator, View iconView, View badgeView,
                             Host host) {
        bubble.setOnTouchListener(new View.OnTouchListener() {
            private int initialX;
            private int initialY;
            private float downRawX;
            private float downRawY;
            private boolean isDrag;
            private boolean touchStartedWhileDocked;
            private VelocityTracker velocityTracker;
            private final int touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        host.removeIdleDockCallback();
                        cancelAnimations();

                        touchStartedWhileDocked = isDocked;
                        initialX = params.x;
                        initialY = params.y;
                        downRawX = event.getRawX();
                        downRawY = event.getRawY();
                        isDrag = false;
                        if (velocityTracker == null) {
                            velocityTracker = VelocityTracker.obtain();
                        } else {
                            velocityTracker.clear();
                        }
                        velocityTracker.addMovement(event);
                        bubble.animate().scaleX(0.90f).scaleY(0.90f).alpha(1.0f).setDuration(80).start();
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        if (velocityTracker != null) {
                            velocityTracker.addMovement(event);
                        }
                        float dx = event.getRawX() - downRawX;
                        float dy = event.getRawY() - downRawY;
                        if (!isDrag && Math.hypot(dx, dy) > touchSlop) {
                            isDrag = true;
                            if (touchStartedWhileDocked) {
                                undock(context, wm, bubble, params, dockIndicator, iconView, badgeView, host::onUpdateBadge);
                            }
                            host.onDismissMenu(context);
                        }
                        if (isDrag) {
                            params.x = (int) (initialX + dx);
                            params.y = (int) (initialY + dy);
                            try {
                                wm.updateViewLayout(bubble, params);
                            } catch (Throwable error) {
                                LaunchDiagnostics.record("Bubble layout update skipped: " + error.getClass().getSimpleName());
                            }
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        bubble.animate().scaleX(1.0f).scaleY(1.0f).setDuration(150)
                                .setInterpolator(new OvershootInterpolator(1.2f)).start();

                        float vx = 0;
                        float vy = 0;
                        if (velocityTracker != null) {
                            velocityTracker.addMovement(event);
                            velocityTracker.computeCurrentVelocity(1000);
                            vx = velocityTracker.getXVelocity();
                            vy = velocityTracker.getYVelocity();
                            velocityTracker.recycle();
                            velocityTracker = null;
                        }

                        if (!isDrag && event.getActionMasked() == MotionEvent.ACTION_UP) {
                            if (touchStartedWhileDocked) {
                                undock(context, wm, bubble, params, dockIndicator, iconView, badgeView, host::onUpdateBadge);
                                host.onShowMenu(context);
                            } else {
                                host.onToggleMenu(context, event.getDownTime());
                            }
                            host.resetIdleTimer();
                        } else if (isDrag) {
                            snapToEdge(context, wm, bubble, params, vx, vy, host::resetIdleTimer);
                        } else {
                            host.resetIdleTimer();
                        }
                        return true;
                }
                return false;
            }
        });
    }

    /**
     * Thuật toán hít mép có tính quán tính vật lý (TorryDo style)
     */
    void snapToEdge(Context context, WindowManager wm, View bubble, WindowManager.LayoutParams params,
                    float vx, float vy, Runnable onFinished) {
        cancelAnimations();

        DisplayMetrics dm = OverlayDisplayContext.getDisplayMetrics(context);
        float density = dm.density;
        int screenWidth = dm.widthPixels;
        int bubbleSize = bubble.getWidth() > 0 ? bubble.getWidth() : Math.round(56 * density);
        int margin = Math.round(6 * density);

        int targetX;
        if (Math.abs(vx) > 750) {
            targetX = (vx < 0) ? margin : (screenWidth - bubbleSize - margin);
        } else {
            targetX = (params.x + bubbleSize / 2 < screenWidth / 2)
                    ? margin
                    : (screenWidth - bubbleSize - margin);
        }

        isSnappedLeft = (targetX <= margin);
        isDocked = false;

        int minY = Math.round(40 * density);
        int maxY = dm.heightPixels - bubbleSize - Math.round(50 * density);

        int targetY = Math.round(params.y + vy * 0.10f);
        targetY = Math.max(minY, Math.min(targetY, maxY));

        int startX = params.x;
        int startY = params.y;

        snapAnimator = ValueAnimator.ofFloat(0f, 1f);
        snapAnimator.setDuration(240);
        snapAnimator.setInterpolator(new DecelerateInterpolator(2.0f));
        int finalTargetY = targetY;
        snapAnimator.addUpdateListener(animation -> {
            if (bubble.isAttachedToWindow()) {
                float f = animation.getAnimatedFraction();
                params.x = (int) (startX + (targetX - startX) * f);
                params.y = (int) (startY + (finalTargetY - startY) * f);
                updateBubbleLayout(wm, bubble, params, "bubble_snap");
            }
        });
        snapAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (onFinished != null) onFinished.run();
            }
        });
        snapAnimator.start();
    }

    /**
     * Tự động thu gọn / ẩn vào thanh bên mép màn hình khi không tương tác
     */
    void dockToEdge(Context context, View bubble, WindowManager.LayoutParams params,
                    View dockIndicator, View iconView, View badgeView, boolean menuAttached) {
        if (bubble == null || !bubble.isAttachedToWindow() || params == null) return;
        if (isDocked || menuAttached) return;

        WindowManager wm = OverlayDisplayContext.getWindowManager(context);
        if (wm == null) return;

        if (dockAnimator != null && dockAnimator.isRunning()) {
            dockAnimator.cancel();
        }

        DisplayMetrics dm = OverlayDisplayContext.getDisplayMetrics(context);
        float density = dm.density;
        int screenWidth = dm.widthPixels;
        int bubbleSize = bubble.getWidth() > 0 ? bubble.getWidth() : Math.round(56 * density);
        int visibleTabWidth = Math.round(28 * density);

        int targetDockedX = isSnappedLeft
                ? -(bubbleSize - visibleTabWidth)
                : (screenWidth - visibleTabWidth);

        if (dockIndicator != null) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dockIndicator.getLayoutParams();
            if (lp != null) {
                lp.width = Math.round(4.5f * density);
                lp.height = Math.round(28 * density);
                if (isSnappedLeft) {
                    lp.gravity = Gravity.CENTER_VERTICAL | Gravity.END;
                    lp.setMargins(0, 0, Math.round(6 * density), 0);
                } else {
                    lp.gravity = Gravity.CENTER_VERTICAL | Gravity.START;
                    lp.setMargins(Math.round(6 * density), 0, 0, 0);
                }
                dockIndicator.setLayoutParams(lp);
            }
        }

        isDocked = true;

        int startX = params.x;
        dockAnimator = ValueAnimator.ofFloat(0f, 1f);
        dockAnimator.setDuration(260);
        dockAnimator.setInterpolator(new DecelerateInterpolator(2.0f));
        dockAnimator.addUpdateListener(animation -> {
            if (bubble.isAttachedToWindow()) {
                float f = animation.getAnimatedFraction();
                params.x = (int) (startX + (targetDockedX - startX) * f);
                updateBubbleLayout(wm, bubble, params, "bubble_dock");
            }
        });
        dockAnimator.start();

        if (iconView != null) iconView.animate().alpha(0.0f).setDuration(160).start();
        if (badgeView != null) badgeView.animate().alpha(0.0f).setDuration(160).start();
        if (dockIndicator != null) {
            dockIndicator.setVisibility(View.VISIBLE);
            dockIndicator.setAlpha(0.0f);
            dockIndicator.animate().alpha(0.95f).setDuration(220).start();
        }
        bubble.animate().alpha(0.35f).setDuration(260).start();
    }

    /**
     * Bung nút nổi ra khỏi thanh bên khi người dùng chạm vào
     */
    void undock(Context context, WindowManager wm, View bubble, WindowManager.LayoutParams params,
                View dockIndicator, View iconView, View badgeView, Runnable onBadgeUpdate) {
        if (!isDocked || bubble == null || params == null) return;

        if (dockAnimator != null && dockAnimator.isRunning()) {
            dockAnimator.cancel();
        }

        DisplayMetrics dm = OverlayDisplayContext.getDisplayMetrics(context);
        float density = dm.density;
        int screenWidth = dm.widthPixels;
        int bubbleSize = bubble.getWidth() > 0 ? bubble.getWidth() : Math.round(56 * density);
        int margin = Math.round(6 * density);

        int targetNormalX = isSnappedLeft ? margin : (screenWidth - bubbleSize - margin);
        int startX = params.x;

        isDocked = false;

        dockAnimator = ValueAnimator.ofFloat(0f, 1f);
        dockAnimator.setDuration(180);
        dockAnimator.setInterpolator(new OvershootInterpolator(1.1f));
        dockAnimator.addUpdateListener(animation -> {
            if (bubble.isAttachedToWindow()) {
                float f = animation.getAnimatedFraction();
                params.x = (int) (startX + (targetNormalX - startX) * f);
                updateBubbleLayout(wm, bubble, params, "bubble_undock");
            }
        });
        dockAnimator.start();

        bubble.animate().alpha(1.0f).setDuration(120).start();
        if (iconView != null) iconView.animate().alpha(1.0f).setDuration(150).start();
        if (badgeView != null) {
            badgeView.animate().alpha(1.0f).setDuration(150).start();
            if (onBadgeUpdate != null) onBadgeUpdate.run();
        }
        if (dockIndicator != null) {
            dockIndicator.setVisibility(View.GONE);
        }
    }

    private static void updateBubbleLayout(WindowManager wm, View bubble,
                                           WindowManager.LayoutParams params, String diagKey) {
        try {
            wm.updateViewLayout(bubble, params);
        } catch (Throwable t) {
            LaunchDiagnostics.recordThrottled(
                    diagKey,
                    "Bubble animation updateViewLayout failed (" + diagKey + "): " + t.getClass().getSimpleName(),
                    10_000L);
        }
    }
}
