package vn.antcontainer;

public final class OverlayRemovalTest {
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    static class Window { boolean attached, registered; int removals; }
    public static void main(String[] args) {
        Window pendingAttach = new Window(); pendingAttach.registered = true;
        check(OverlayRemoval.remove(pendingAttach, w -> { w.removals++; w.registered = false; }, w -> w.attached));
        check(pendingAttach.removals == 1 && !pendingAttach.registered);
        Window attached = new Window(); attached.attached = true;
        check(OverlayRemoval.remove(attached, w -> w.attached = false, w -> w.attached));
        Window failed = new Window(); failed.attached = true;
        check(!OverlayRemoval.remove(failed, w -> { throw new IllegalStateException(); }, w -> w.attached));
        check(failed.attached);
        check(OverlayRemoval.remove(failed, w -> w.attached = false, w -> w.attached));
        Window deferred = new Window(); deferred.attached = true;
        check(!OverlayRemoval.remove(deferred, w -> {}, w -> w.attached));
        check(!OverlayRemoval.remove(deferred, w -> { throw new IllegalArgumentException(); }, w -> w.attached));
        Window absent = new Window();
        check(OverlayRemoval.remove(absent, w -> { throw new IllegalArgumentException(); }, w -> w.attached));
        System.out.println("PASS: registered-before-attachment, normal close, failed removal retention, retry and deferred detach");
    }
}
