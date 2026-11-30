package vn.antcontainer;

public class AuthenticatorTraceTest {
    private static int checks;
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Check " + (checks + 1));
        checks++;
    }
    public static void main(String[] args) {
        String raw = "W/AccountAuthenticator( 123): addAccount(com.google)\n"
                + "W/AccountAuthenticator( 123): java.lang.SecurityException: user@example.com token=SECRET\n"
                + "W/AccountAuthenticator( 123): \tat com.google.auth.Login.add(Login.java:42)\n"
                + "W/AccountAuthenticator( 123): Caused by: java.lang.NullPointerException: private data\n"
                + "W/AccountAuthenticator( 123): \tat ab.cd.a(:com.google.android.gms@260400:12)\n"
                + "W/AccountAuthenticator( 123): \tat java.lang.Thread.run(Native Method)\n"
                + "W/AccountAuthenticator( 123): user@example.com\n"
                + "W/AccountAuthenticator( 123): eyFake.token.value\n"
                + "I/AccountAuthenticator( 123): java.lang.Error: verbose account info\n"
                + "W/OtherTag( 123): java.lang.Error: unrelated\n";
        String safe = AuthenticatorTrace.sanitize(raw);
        check(safe.contains("addAccount(com.google)"));
        check(safe.contains("pid=123 exception=java.lang.SecurityException"));
        check(safe.contains("at com.google.auth.Login.add:42"));
        check(safe.contains("Caused by: java.lang.NullPointerException"));
        check(safe.contains("at ab.cd.a:12"));
        check(safe.contains("at java.lang.Thread.run"));
        check(!safe.contains("example.com"));
        check(!safe.contains("SECRET"));
        check(!safe.contains("private data"));
        check(!safe.contains("eyFake"));
        check(!safe.contains("java.lang.Error"));
        check(!safe.contains("Login.java"));
        check(!safe.contains("@260400"));
        check(AuthenticatorTrace.sanitize("").startsWith("No AccountAuthenticator"));
        check(AuthenticatorTrace.sanitize("logcat: permission denied").startsWith("No AccountAuthenticator"));
        check(AuthenticatorTrace.sanitize(raw.replace("\n", "\r\n")).equals(safe));
        String huge = "W/AccountAuthenticator(1): java.lang.RuntimeException: secret\n".repeat(500);
        check(AuthenticatorTrace.sanitize(huge).lines().count() == 160);
        check(!AuthenticatorTrace.sanitize(huge).contains("secret"));
        String warnings = "W/GLSUser  ( 456): java.io.IOException: user@example.com token=SECRET\n"
                + "W/GLSUser  ( 456): Caused by: java.net.UnknownHostException: secret.host\n"
                + "E/GoogleAuth( 456): \tat com.google.auth.Checkin.start(Checkin.java:37)\n"
                + "W/GoogleAuth( 456): eyFake.token.value\n";
        String uiSafe = AuthenticatorTrace.sanitizeWarnings(warnings);
        check(uiSafe.contains("java.io.IOException"));
        check(uiSafe.contains("Caused by: java.net.UnknownHostException"));
        check(uiSafe.contains("at com.google.auth.Checkin.start:37"));
        check(!uiSafe.contains("example.com") && !uiSafe.contains("SECRET"));
        check(!uiSafe.contains("secret.host") && !uiSafe.contains("eyFake"));
        check(AuthenticatorTrace.sanitize(warnings).startsWith("No AccountAuthenticator"));
        String noisy = "W/GLSUser(7): status=NO_CONNECTION user@example.com\n"
                + "W/GLSUser(7): failed: javax.net.ssl.SSLHandshakeException: SECRET\n"
                + "W/GLSUser(7): \tat com.google.auth.Preflight.check(Preflight.java:3)\n".repeat(50);
        String filtered = AuthenticatorTrace.sanitizeWarnings(noisy);
        check(filtered.contains("status=NO_CONNECTION"));
        check(filtered.contains("exception=javax.net.ssl.SSLHandshakeException"));
        check(filtered.lines().filter(line -> line.contains(" at ")).count() == 8);
        check(!filtered.contains("example.com") && !filtered.contains("SECRET"));
        check(!AuthenticatorTrace.sanitizeWarnings("W/GLSUser(7): xNO_CONNECTIONx").contains("status="));
        check(!AuthenticatorTrace.sanitizeWarnings("W/GLSUser(7): \tat com.google.auth.Old.call(Old.java:1)").contains("Old.call"));
        check(AuthenticatorTrace.sanitizeWarnings("I/GLSUser(7): status=SERVICE_UNAVAILABLE secret").contains("status=SERVICE_UNAVAILABLE"));
        check(!AuthenticatorTrace.sanitizeWarnings("W/GLSUser(7): \tat android.os.Parcel.readException(Parcel.java:3)")
                .contains("exception=android.os.Parcel.readException"));
        System.out.println("PASS: " + checks + " authenticator trace checks");
    }
}
