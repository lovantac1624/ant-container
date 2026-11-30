package vn.antcontainer;

import java.security.Provider;
import java.security.Security;

/** Restore the standard JCA provider only when a known ROM replacement is selected. */
final class PlatformKeyStoreRepair {
    private static final String NAME = "AndroidKeyStore";
    private static final String PLATFORM = "android.security.keystore2.AndroidKeyStoreKeyPairGeneratorSpi$";
    interface Registry {
        Provider get(String name);
        Provider[] list();
        void remove(String name);
        int insert(Provider provider, int position);
    }
    interface Factory { Provider create() throws Exception; }
    interface ImplementationVerifier { boolean verify(String className) throws Exception; }
    private static final Registry SYSTEM = new Registry() {
        public Provider get(String name) { return Security.getProvider(name); }
        public Provider[] list() { return Security.getProviders(); }
        public void remove(String name) { Security.removeProvider(name); }
        public int insert(Provider provider, int position) { return Security.insertProviderAt(provider, position); }
    };

    static String repair(int api, String host, String pkg) throws Exception {
        return repair(api, host, pkg, SYSTEM, () -> (Provider) Class.forName(
                "android.security.keystore2.AndroidKeyStoreProvider", true, null)
                .getDeclaredConstructor().newInstance());
    }

    static String serviceClass(Provider provider, String algorithm) {
        if (provider == null) return "absent";
        Provider.Service service = provider.getService("KeyPairGenerator", algorithm);
        return service == null ? "absent" : service.getClassName();
    }

    static synchronized String repair(int api, String host, String pkg, Registry registry, Factory factory) throws Exception {
        return repair(api, host, pkg, registry, factory, name -> {
            Class<?> implementation = Class.forName(name, false, null);
            return implementation.getClassLoader() == String.class.getClassLoader()
                    && java.security.KeyPairGeneratorSpi.class.isAssignableFrom(implementation);
        });
    }

    static synchronized String repair(int api, String host, String pkg, Registry registry, Factory factory,
                                       ImplementationVerifier verifier) throws Exception {
        if (api != 33 || !"vn.antcontainer.experimental".equals(host)
                || !"com.google.android.gms".equals(pkg)) return "out-of-scope";
        Provider previous = registry.get(NAME);
        String ecBefore = serviceClass(previous, "EC"), rsaBefore = serviceClass(previous, "RSA");
        String before = "; ecBefore=" + ecBefore + "; rsaBefore=" + rsaBefore;
        if (!ecBefore.startsWith("com.android.pifix.") && !rsaBefore.startsWith("com.android.pifix.")) {
            return "unchanged" + before;
        }
        Provider platform;
        try { platform = factory.create(); }
        catch (NoSuchMethodException unavailableConstructor) {
            return repairMappings(previous, before, verifier);
        }
        if (platform == null || !NAME.equals(platform.getName())
                || !(PLATFORM + "EC").equals(serviceClass(platform, "EC"))
                || !(PLATFORM + "RSA").equals(serviceClass(platform, "RSA"))) {
            return "platform-provider-not-verified" + before;
        }
        int position = -1;
        Provider[] all = registry.list();
        for (int i = 0; all != null && i < all.length; i++) {
            if (all[i] == previous) { position = i + 1; break; }
        }
        if (position < 0) return "registry-changed" + before;
        // Provider changes are process-local. No aliases, keys, certificates, or files are removed.
        registry.remove(NAME);
        try {
            if (registry.insert(platform, position) < 1 || registry.get(NAME) != platform) {
                throw new IllegalStateException("Platform provider registration failed");
            }
        } catch (RuntimeException failure) {
            try {
                registry.remove(NAME);
                if (registry.insert(previous, position) < 1 || registry.get(NAME) != previous) {
                    throw new IllegalStateException("Provider rollback failed");
                }
            } catch (RuntimeException rollback) { failure.addSuppressed(rollback); }
            throw failure;
        }
        return "platform-restored" + before + "; ecAfter=" + serviceClass(platform, "EC")
                + "; rsaAfter=" + serviceClass(platform, "RSA");
    }

    private static String repairMappings(Provider provider, String before, ImplementationVerifier verifier) throws Exception {
        boolean ec = serviceClass(provider, "EC").startsWith("com.android.pifix.");
        boolean rsa = serviceClass(provider, "RSA").startsWith("com.android.pifix.");
        if ((ec && !verifier.verify(PLATFORM + "EC")) || (rsa && !verifier.verify(PLATFORM + "RSA"))) {
            return "platform-mappings-not-verified" + before;
        }
        String ecKey = "KeyPairGenerator.EC", rsaKey = "KeyPairGenerator.RSA";
        Object ecOld = provider.get(ecKey), rsaOld = provider.get(rsaKey);
        try {
            if (ec) provider.put(ecKey, PLATFORM + "EC");
            if (rsa) provider.put(rsaKey, PLATFORM + "RSA");
            if ((ec && !(PLATFORM + "EC").equals(serviceClass(provider, "EC")))
                    || (rsa && !(PLATFORM + "RSA").equals(serviceClass(provider, "RSA")))) {
                throw new IllegalStateException("Platform mapping registration failed");
            }
        } catch (RuntimeException failure) {
            try {
                if (ec) { if (ecOld == null) provider.remove(ecKey); else provider.put(ecKey, ecOld); }
                if (rsa) { if (rsaOld == null) provider.remove(rsaKey); else provider.put(rsaKey, rsaOld); }
            } catch (RuntimeException rollback) { failure.addSuppressed(rollback); }
            throw failure;
        }
        return "platform-mappings-restored" + before + "; ecAfter=" + serviceClass(provider, "EC")
                + "; rsaAfter=" + serviceClass(provider, "RSA");
    }
}
