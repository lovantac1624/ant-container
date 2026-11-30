import top.niunaijun.blackbox.utils.compat.RegionUserType;

public class RegionUserTypeTest {
    private static int count;
    private static void check(Object expected, int region, Object... args) {
        Object actual = RegionUserType.query(region, 0, args);
        if (!java.util.Objects.equals(expected, actual)) throw new AssertionError(
                "Expected " + expected + ", got " + actual);
        count++;
    }
    public static void main(String[] args) {
        check(true, 3, 3, "android.os.usertype.full.SECONDARY");
        check(false, 3, 3, "android.os.usertype.profile.MANAGED");
        check(false, 3, 3, "android.os.usertype.full.GUEST");
        check(false, 3, 3, "android.os.usertype.full.SYSTEM");
        check(true, 0, 0, "android.os.usertype.full.SYSTEM");
        check(true, 3, -2, "android.os.usertype.full.SECONDARY");
        check(false, 3, 0, "android.os.usertype.full.SYSTEM");
        check(true, 3, 0, "android.os.usertype.full.SECONDARY");
        check(null, 3, 4, "android.os.usertype.full.SECONDARY");
        check(null, -1, -1, "android.os.usertype.full.SECONDARY");
        check(null, 3, "3", "android.os.usertype.full.SECONDARY");
        check(false, 3, 3, null);
        check(null, 3, 3);
        System.out.println(count + " checks passed");
    }
}
