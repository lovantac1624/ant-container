package top.niunaijun.blackbox.utils.compat;

/** The two known Ant Legion distributions (regional and global builds). */
public final class GamePackages {
    public static final String REGIONAL = "com.global.antgameru";
    public static final String GLOBAL = "com.global.antgame";

    private GamePackages() { }

    public static boolean isAntLegion(String pkg) {
        return REGIONAL.equals(pkg) || GLOBAL.equals(pkg);
    }
}
