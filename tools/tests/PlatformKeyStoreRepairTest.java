package vn.antcontainer;

import java.security.Provider;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

public class PlatformKeyStoreRepairTest {
    static int checks;
    static final String HOST = "vn.antcontainer.experimental", GMS = "com.google.android.gms";
    static final String NATIVE = "android.security.keystore2.AndroidKeyStoreKeyPairGeneratorSpi$";
    static void check(boolean ok) { if (!ok) throw new AssertionError("Check " + (checks + 1)); checks++; }
    static class MetadataProvider extends Provider {
        MetadataProvider(String name, String ec, String rsa) {
            super(name, 1.0, "metadata only; never generates keys");
            if (ec != null) put("KeyPairGenerator.EC", ec);
            if (rsa != null) put("KeyPairGenerator.RSA", rsa);
        }
    }
    static Provider nativeProvider() { return new MetadataProvider("AndroidKeyStore", NATIVE + "EC", NATIVE + "RSA"); }
    static Provider brokenProvider() { return new MetadataProvider("AndroidKeyStore",
            "com.android.pifix.FakeKeyStoreKeyPairGeneratorSpi$EC", "com.android.pifix.FakeKeyStoreKeyPairGeneratorSpi$RSA"); }
    static class Registry implements PlatformKeyStoreRepair.Registry {
        final List<Provider> providers = new ArrayList<>();
        boolean rejectNext, throwNext;
        int removals;
        Registry(Provider... initial) { providers.addAll(Arrays.asList(initial)); }
        public Provider get(String name) { return providers.stream().filter(p -> p.getName().equals(name)).findFirst().orElse(null); }
        public Provider[] list() { return providers.toArray(new Provider[0]); }
        public void remove(String name) { removals++; providers.removeIf(p -> p.getName().equals(name)); }
        public int insert(Provider provider, int position) {
            if (throwNext) { throwNext = false; throw new SecurityException("registration denied"); }
            if (rejectNext) { rejectNext = false; return -1; }
            if (get(provider.getName()) != null) return -1;
            providers.add(position - 1, provider); return position;
        }
    }
    static String repair(Registry registry, Provider candidate) throws Exception {
        return PlatformKeyStoreRepair.repair(33, HOST, GMS, registry, () -> candidate);
    }
    public static void main(String[] args) throws Exception {
        check(PlatformKeyStoreRepair.repair(34, HOST, GMS, null, null).equals("out-of-scope"));
        check(PlatformKeyStoreRepair.repair(33, "other.host", GMS, null, null).equals("out-of-scope"));
        check(PlatformKeyStoreRepair.repair(33, HOST, "com.global.antgameru", null, null).equals("out-of-scope"));
        AtomicInteger factoryCalls = new AtomicInteger();
        PlatformKeyStoreRepair.Factory factory = () -> { factoryCalls.incrementAndGet(); return nativeProvider(); };
        Registry absent = new Registry();
        check(PlatformKeyStoreRepair.repair(33, HOST, GMS, absent, factory).startsWith("unchanged"));
        check(factoryCalls.get() == 0 && absent.removals == 0);
        Provider clean = nativeProvider(); Registry normal = new Registry(clean);
        check(PlatformKeyStoreRepair.repair(33, HOST, GMS, normal, factory).startsWith("unchanged"));
        check(normal.get("AndroidKeyStore") == clean && factoryCalls.get() == 0);

        Provider before = brokenProvider(), candidate = nativeProvider();
        Provider first = new MetadataProvider("First", null, null), last = new MetadataProvider("Last", null, null);
        Registry registry = new Registry(first, before, last);
        String result = repair(registry, candidate);
        check(result.startsWith("platform-restored"));
        check(registry.get("AndroidKeyStore") == candidate);
        check(registry.list()[0] == first && registry.list()[1] == candidate && registry.list()[2] == last);
        check(result.contains("com.android.pifix.") && result.contains("ecAfter=" + NATIVE + "EC"));
        check(PlatformKeyStoreRepair.repair(33, HOST, GMS, registry, factory).startsWith("unchanged") && factoryCalls.get() == 0);

        Registry invalid = new Registry(before);
        check(repair(invalid, brokenProvider()).startsWith("platform-provider-not-verified"));
        check(invalid.get("AndroidKeyStore") == before && invalid.removals == 0);
        check(repair(invalid, new MetadataProvider("AndroidKeyStore", NATIVE + "EC", null)).startsWith("platform-provider-not-verified"));
        check(repair(invalid, new MetadataProvider("Other", NATIVE + "EC", NATIVE + "RSA")).startsWith("platform-provider-not-verified"));
        try {
            PlatformKeyStoreRepair.repair(33, HOST, GMS, invalid, () -> { throw new ReflectiveOperationException(); });
            throw new AssertionError("Factory failure must propagate");
        } catch (ReflectiveOperationException expected) { check(invalid.get("AndroidKeyStore") == before && invalid.removals == 0); }
        Registry rejected = new Registry(first, before, last); rejected.rejectNext = true;
        try { repair(rejected, candidate); throw new AssertionError(); }
        catch (IllegalStateException expected) { check(rejected.list()[1] == before && rejected.list()[0] == first && rejected.list()[2] == last); }
        Registry denied = new Registry(before); denied.throwNext = true;
        try { repair(denied, candidate); throw new AssertionError(); }
        catch (SecurityException expected) { check(denied.get("AndroidKeyStore") == before); }
        Registry changed = new Registry(before) { @Override public Provider[] list() { return new Provider[0]; } };
        check(repair(changed, candidate).startsWith("registry-changed") && changed.removals == 0);
        Provider rsaOnly = new MetadataProvider("AndroidKeyStore", NATIVE + "EC", "com.android.pifix.FakeRSA");
        check(repair(new Registry(rsaOnly), candidate).startsWith("platform-restored"));
        PlatformKeyStoreRepair.Factory noConstructor = () -> { throw new NoSuchMethodException(); };
        Provider mappingProvider = brokenProvider(); Registry mappings = new Registry(first, mappingProvider, last);
        mappingProvider.put("KeyGenerator.AES", "platform.unchanged.AES");
        String mapped = PlatformKeyStoreRepair.repair(33, HOST, GMS, mappings, noConstructor, name -> name.startsWith(NATIVE));
        check(mapped.startsWith("platform-mappings-restored"));
        check(mappings.get("AndroidKeyStore") == mappingProvider && mappings.removals == 0);
        check(mappings.list()[0] == first && mappings.list()[2] == last);
        check(PlatformKeyStoreRepair.serviceClass(mappingProvider, "EC").equals(NATIVE + "EC"));
        check(PlatformKeyStoreRepair.serviceClass(mappingProvider, "RSA").equals(NATIVE + "RSA"));
        check(mappingProvider.getProperty("KeyGenerator.AES").equals("platform.unchanged.AES"));
        Provider refused = brokenProvider(); Registry unverified = new Registry(refused);
        check(PlatformKeyStoreRepair.repair(33, HOST, GMS, unverified, noConstructor, name -> false)
                .startsWith("platform-mappings-not-verified"));
        check(PlatformKeyStoreRepair.serviceClass(refused, "EC").startsWith("com.android.pifix."));
        Provider partial = new MetadataProvider("AndroidKeyStore", NATIVE + "EC", "com.android.pifix.FakeRSA");
        check(PlatformKeyStoreRepair.repair(33, HOST, GMS, new Registry(partial), noConstructor, name -> name.equals(NATIVE + "RSA"))
                .startsWith("platform-mappings-restored"));
        MetadataProvider failedMapping = new MetadataProvider("AndroidKeyStore", "com.android.pifix.FakeEC", "com.android.pifix.FakeRSA") {
            boolean reject = true;
            @Override public synchronized Object put(Object key, Object value) {
                if (reject && key.equals("KeyPairGenerator.RSA") && value.equals(NATIVE + "RSA")) {
                    reject = false; throw new SecurityException("mapping denied");
                }
                return super.put(key, value);
            }
        };
        try {
            PlatformKeyStoreRepair.repair(33, HOST, GMS, new Registry(failedMapping), noConstructor, name -> true);
            throw new AssertionError();
        } catch (SecurityException expected) {
            check(PlatformKeyStoreRepair.serviceClass(failedMapping, "EC").equals("com.android.pifix.FakeEC"));
            check(PlatformKeyStoreRepair.serviceClass(failedMapping, "RSA").equals("com.android.pifix.FakeRSA"));
        }
        System.out.println("PASS: " + checks + " provider metadata and rollback checks (no cryptographic operations)");
    }
}
