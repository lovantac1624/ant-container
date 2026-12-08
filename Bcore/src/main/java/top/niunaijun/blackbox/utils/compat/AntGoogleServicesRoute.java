package top.niunaijun.blackbox.utils.compat;

/** Only the two known Ant Legion distributions require this regional Google route. */
public final class AntGoogleServicesRoute {
    private AntGoogleServicesRoute() {}
    public static boolean requiresGoogle(String game) {
        return GamePackages.isAntLegion(game);
    }
    public static boolean requiresRegionalService(String game, String servicePackage) {
        return requiresGoogle(game) && "com.google.android.gms".equals(servicePackage);
    }
}
