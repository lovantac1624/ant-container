package vn.antcontainer;

/** Retain the latest requested destination without building a backlog of game launches. */
final class RegionLaunchQueue {
    static final class Request {
        final int target;
        final int source;
        final boolean windowed;
        Request(int target, int source, boolean windowed) { this.target = target; this.source = source; this.windowed = windowed; }
    }
    private Request pending;
    synchronized void offer(int target, int source) { offer(target, source, false); }
    synchronized void offer(int target, int source, boolean windowed) { pending = new Request(target, source, windowed); }
    synchronized void clear() { pending = null; }
    synchronized Request poll() {
        Request request = pending;
        pending = null;
        return request;
    }
}
