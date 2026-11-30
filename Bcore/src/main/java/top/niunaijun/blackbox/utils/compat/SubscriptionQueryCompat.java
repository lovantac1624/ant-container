package top.niunaijun.blackbox.utils.compat;

public final class SubscriptionQueryCompat {
    private SubscriptionQueryCompat() { }
    public interface Query { int[] read() throws Throwable; }
    public static int[] readAvailable(Query query, boolean regionGoogle, Runnable unavailable) throws Throwable {
        try { return query.read(); }
        catch (SecurityException denied) {
            String message = denied.getMessage();
            if (!regionGoogle || message == null
                    || !message.contains("android.permission.READ_PRIVILEGED_PHONE_STATE")) throw denied;
            // The host cannot access privileged SIM metadata; expose no subscriptions.
            unavailable.run();
            return new int[0];
        }
    }
}
