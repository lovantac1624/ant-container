package vn.antcontainer;

public final class MenuGestureStateTest {
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) {
        MenuGestureState state = new MenuGestureState();
        check(!state.consumeDismissedTap(100));
        state.outsideDismissed(200);
        check(state.consumeDismissedTap(200));
        check(!state.consumeDismissedTap(201));
        state.outsideDismissed(300);
        check(!state.consumeDismissedTap(400));
        check(!state.consumeDismissedTap(300));
        state.outsideDismissed(500);
        state.outsideDismissed(501);
        check(state.consumeDismissedTap(501));
        System.out.println("PASS: outside/bubble same-tap suppression without blocking later gestures");
    }
}
