import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import top.niunaijun.blackbox.utils.compat.*;

public class GoogleHostCompatibilityTest {
    static int checks;
    static void check(boolean ok) { if (!ok) throw new AssertionError("Check " + (checks + 1)); checks++; }
    static StackTraceElement frame(String cls, String method) {
        return new StackTraceElement(cls, method, "Test.java", 1);
    }
    static class Source { int uid = 10123; String pkg = "com.google.android.gms"; final Object next = new Object(); }
    public static void main(String[] args) throws Throwable {
        AtomicInteger unavailable = new AtomicInteger();
        int[] real = {3, 4};
        check(SubscriptionQueryCompat.readAvailable(() -> real, true, unavailable::incrementAndGet) == real);
        check(unavailable.get() == 0);
        SecurityException denied = new SecurityException("getActiveSubIdList requires android.permission.READ_PRIVILEGED_PHONE_STATE");
        check(SubscriptionQueryCompat.readAvailable(() -> { throw denied; }, true, unavailable::incrementAndGet).length == 0);
        check(unavailable.get() == 1);
        try { SubscriptionQueryCompat.readAvailable(() -> { throw denied; }, false, unavailable::incrementAndGet); throw new AssertionError(); }
        catch (SecurityException error) { check(error == denied); }
        SecurityException other = new SecurityException("UID mismatch");
        try { SubscriptionQueryCompat.readAvailable(() -> { throw other; }, true, unavailable::incrementAndGet); throw new AssertionError(); }
        catch (SecurityException error) { check(error == other); }
        IOException io = new IOException("Service disconnected");
        try { SubscriptionQueryCompat.readAvailable(() -> { throw io; }, true, unavailable::incrementAndGet); throw new AssertionError(); }
        catch (IOException error) { check(error == io); }
        check(unavailable.get() == 1);

        check(!ProviderTransportScope.isActive());
        try (ProviderTransportScope outer = ProviderTransportScope.enter()) {
            check(ProviderTransportScope.isActive());
            try (ProviderTransportScope inner = ProviderTransportScope.enter()) {
                check(ProviderTransportScope.isActive());
            }
            check(ProviderTransportScope.isActive());
            java.util.concurrent.atomic.AtomicBoolean isolated = new java.util.concurrent.atomic.AtomicBoolean();
            Thread otherThread = new Thread(() -> isolated.set(!ProviderTransportScope.isActive()));
            otherThread.start(); otherThread.join();
            check(isolated.get());
        }
        check(!ProviderTransportScope.isActive());
        try (ProviderTransportScope failed = ProviderTransportScope.enter()) {
            throw new IOException("provider failure");
        } catch (IOException expected) { check(!ProviderTransportScope.isActive()); }
        ProviderTransportScope repeated = ProviderTransportScope.enter();
        repeated.close(); repeated.close();
        check(!ProviderTransportScope.isActive());

        Source source = new Source();
        Object extra = new Object();
        Object[] call = {source, "com.google.android.gsf", "getSettings", "android_id", extra};
        Object[] mapped = ProviderCallArguments.forHost(call, "vn.antcontainer.experimental", value -> value instanceof Source,
                value -> { ((Source) value).uid = 10456; ((Source) value).pkg = "vn.antcontainer.experimental"; });
        check(mapped != call && mapped[0] == source);
        check(source.uid == 10456 && source.pkg.equals("vn.antcontainer.experimental"));
        check(mapped[1].equals("com.google.android.gsf") && mapped[2].equals("getSettings") && mapped[3].equals("android_id"));
        check(mapped[4] == extra && source.next != null);
        Object[] query = {"com.google.android.gms", "authority", "selection=?", extra};
        mapped = ProviderCallArguments.forHost(query, "vn.antcontainer.experimental", value -> false, value -> { throw new AssertionError(); });
        check(mapped[0].equals("vn.antcontainer.experimental") && query[0].equals("com.google.android.gms"));
        check(mapped[1].equals("authority") && mapped[2].equals("selection=?") && mapped[3] == extra);
        check(ProviderCallArguments.forHost(null, "host", value -> false, value -> {}) == null);
        System.out.println("PASS: " + checks + " Google host compatibility checks");
    }
}
