import top.niunaijun.blackbox.utils.compat.SigningCertificateCompat;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import java.security.MessageDigest;
import java.util.Arrays;

public final class SigningCertificateCompatTest {
    private static int checks;
    private static void check(boolean value) {
        checks++;
        if (!value) throw new AssertionError("Check " + checks + " failed");
    }

    public static void main(String[] args) throws Exception {
        byte[] fakeCert1 = new byte[]{1, 2, 3, 4, 5, 6, 7, 8};
        byte[] fakeCert2 = new byte[]{9, 10, 11, 12};
        Signature sig1 = new Signature(fakeCert1);
        Signature sig2 = new Signature(fakeCert2);

        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] sha256Cert1 = md.digest(fakeCert1);

        Signature[] sigs = new Signature[]{sig1, sig2};

        // Raw cert matching
        check(SigningCertificateCompat.check(sigs, fakeCert1, SigningCertificateCompat.CERT_INPUT_RAW_X509));
        check(SigningCertificateCompat.check(sigs, fakeCert2, SigningCertificateCompat.CERT_INPUT_RAW_X509));
        check(!SigningCertificateCompat.check(sigs, new byte[]{0, 0, 0}, SigningCertificateCompat.CERT_INPUT_RAW_X509));

        // SHA-256 cert matching
        check(SigningCertificateCompat.check(sigs, sha256Cert1, SigningCertificateCompat.CERT_INPUT_SHA256));
        check(!SigningCertificateCompat.check(sigs, new byte[]{0, 0, 0}, SigningCertificateCompat.CERT_INPUT_SHA256));

        // Edge cases
        check(!SigningCertificateCompat.check(null, fakeCert1, SigningCertificateCompat.CERT_INPUT_RAW_X509));
        check(!SigningCertificateCompat.check(sigs, null, SigningCertificateCompat.CERT_INPUT_RAW_X509));
        check(!SigningCertificateCompat.check(new Signature[]{null}, fakeCert1, SigningCertificateCompat.CERT_INPUT_RAW_X509));

        PackageInfo pi = new PackageInfo();
        pi.signatures = sigs;
        check(SigningCertificateCompat.hasSigningCertificate(pi, fakeCert1, SigningCertificateCompat.CERT_INPUT_RAW_X509));
        check(SigningCertificateCompat.hasSigningCertificate(pi, sha256Cert1, SigningCertificateCompat.CERT_INPUT_SHA256));
        check(!SigningCertificateCompat.hasSigningCertificate(null, fakeCert1, SigningCertificateCompat.CERT_INPUT_RAW_X509));

        System.out.println("PASS: " + checks + " signing certificate compatibility checks");
    }
}
