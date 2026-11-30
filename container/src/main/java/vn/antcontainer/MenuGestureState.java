package vn.antcontainer;

/** An outside DOWN and the bubble's UP can belong to the same physical tap. */
final class MenuGestureState {
    private long dismissedDownTime = Long.MIN_VALUE;
    void outsideDismissed(long downTime) { dismissedDownTime = downTime; }
    boolean consumeDismissedTap(long downTime) {
        boolean same = downTime == dismissedDownTime;
        dismissedDownTime = Long.MIN_VALUE;
        return same;
    }
}
