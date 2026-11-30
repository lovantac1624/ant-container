package top.niunaijun.blackbox.utils.compat;

import android.content.pm.PackageInfo;
import top.niunaijun.blackbox.utils.Slog;
import android.content.pm.Signature;
import java.security.MessageDigest;
import java.util.Arrays;

/** Verifies signing certificates for virtual packages on API 28+. */
public final class SigningCertificateCompat {
    public static final int CERT_INPUT_RAW_X509 = 0;
    public static final int CERT_INPUT_SHA256 = 1;

    private SigningCertificateCompat() { }

    public static boolean hasSigningCertificate(PackageInfo packageInfo, byte[] certificate, int type) {
        if (packageInfo == null || certificate == null) return false;
        if (packageInfo.signatures != null) {
            if (check(packageInfo.signatures, certificate, type)) return true;
        }
        return false;
    }

    public static boolean check(Signature[] signatures, byte[] certificate, int type) {
        if (signatures == null || certificate == null) return false;
        for (Signature sig : signatures) {
            if (sig == null) continue;
            byte[] raw = sig.toByteArray();
            if (type == CERT_INPUT_RAW_X509) {
                if (Arrays.equals(raw, certificate)) return true;
            } else if (type == CERT_INPUT_SHA256) {
                try {
                    MessageDigest md = MessageDigest.getInstance("SHA-256");
                    byte[] sha256 = md.digest(raw);
                    if (Arrays.equals(sha256, certificate)) return true;
                } catch (Exception error) {
                    Slog.d("SigningCertCompat", "Certificate digest comparison failed: " + error.getMessage());
                }
            }
        }
        return false;
    }
}
