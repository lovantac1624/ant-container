import top.niunaijun.blackbox.utils.compat.AntGoogleServicesRoute;
public final class AntGoogleServicesRouteTest {
    public static void main(String[] args) {
        for (String game : new String[]{"com.global.antgame", "com.global.antgameru"}) {
            if (!AntGoogleServicesRoute.requiresGoogle(game)) throw new AssertionError(game);
            if (!AntGoogleServicesRoute.requiresRegionalService(game,"com.google.android.gms")) throw new AssertionError(game);
            if (AntGoogleServicesRoute.requiresRegionalService(game,"com.android.vending")) throw new AssertionError();
            if (AntGoogleServicesRoute.requiresRegionalService(game,null)) throw new AssertionError();
        }
        for (String game : new String[]{null,"","com.global.antgame.fake","com.google.android.gms","vn.antcontainer.experimental"}) {
            if (AntGoogleServicesRoute.requiresGoogle(game) || AntGoogleServicesRoute.requiresRegionalService(game,"com.google.android.gms")) throw new AssertionError(game);
        }
        System.out.println("Regional Google routing scope: PASS");
    }
}
