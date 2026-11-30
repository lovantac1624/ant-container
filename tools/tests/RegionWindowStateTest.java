package vn.antcontainer;

public final class RegionWindowStateTest {
    private static void check(boolean result) { if (!result) throw new AssertionError(); }
    public static void main(String[] args) {
        RegionWindowState state = new RegionWindowState();
        state.beginOpen(1, 100);
        long opening = state.revision(1);
        check(!state.canRemove(1, opening, 101));
        state.registered(1, 70);
        check(!state.canRemove(1, opening, 102));
        long running = state.revision(1);
        check(state.canRemove(1, running, 103));
        state.close(1, 70);
        check(!state.accept(1, 70) && !state.accept(1, 71));
        check(state.accept(2, 80));
        state.beginOpen(1, 200);
        check(!state.accept(1, 70) && state.accept(1, 71));
        check(!state.canRemove(1, running, 200));
        long reopened = state.revision(1);
        check(!state.canRemove(1, reopened, 201));
        state.registered(1, 71);
        check(!state.canRemove(1, reopened, 202));
        check(state.canRemove(1, state.revision(1), 203));
        state.close(1, 71);
        state.cancelClose(1, 71);
        check(state.accept(1, 71) && !state.accept(1, 70));
        state.beginOpen(3, 300);
        check(state.canRemove(3, state.revision(3), 10_300));
        state.close(3, -1);
        check(!state.accept(3, -1) && !state.accept(3, 90));
        state.beginOpen(3, 10_400);
        check(state.accept(3, 90));
        System.out.println("PASS: late close events, reopen task isolation, stale process queries, launch grace, and failed-stop recovery");
    }
}
