package vn.antcontainer.adb;

import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

public final class AdbCrypto {
    private static final String TAG = "AdbCrypto";
    private static final int KEY_LENGTH_BITS = 2048;
    private static final int KEY_LENGTH_WORDS = KEY_LENGTH_BITS / 32;
    private static final int V2_MAGIC = 0x41435232; // "ACR2"
    private static final String LEGACY_KEY_FILE = "ant_adb.key";
    private static final String V2_KEY_FILE = "ant_adb_rsa_v2.bin";
    private static final int MAX_KEY_BYTES = 16 * 1024;

    private static final byte[] SIGNATURE_PADDING;

    static {
        // PKCS#1 v1.5 padding for SHA-1 (236 bytes padding + 20 bytes SHA-1 = 256 bytes RSA-2048 block)
        SIGNATURE_PADDING = new byte[236];
        SIGNATURE_PADDING[0] = 0x00;
        SIGNATURE_PADDING[1] = 0x01;
        for (int i = 2; i < 220; i++) {
            SIGNATURE_PADDING[i] = (byte) 0xFF;
        }
        SIGNATURE_PADDING[220] = 0x00;
        // ASN.1 DigestInfo for SHA-1 (15 bytes)
        byte[] sha1Asn1 = new byte[]{
                0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
        };
        System.arraycopy(sha1Asn1, 0, SIGNATURE_PADDING, 221, sha1Asn1.length);
    }

    private final KeyPair keyPair;

    private AdbCrypto(KeyPair keyPair) {
        this.keyPair = keyPair;
    }

    public static AdbCrypto loadOrCreate(Context context) {
        return loadOrCreate(new File(context.getFilesDir(), "adb"));
    }

    /**
     * Tải hoặc tạo cặp khóa RSA-2048 theo định dạng PKCS#8 + X.509.
     * Ưu tiên dùng chung khóa native `files/adb/.android/adbkey` mà `libadb.so` đã ghép nối
     * để LocalAdbClient tự xác thực ngay trên cổng 5555 mà không hiện lại hộp thoại USB Debugging.
     */
    public static AdbCrypto loadOrCreate(File adbDir) {
        if (!adbDir.exists()) {
            adbDir.mkdirs();
        }

        File nativeAdbKey = new File(new File(adbDir, ".android"), "adbkey");
        if (nativeAdbKey.exists()) {
            KeyPair nativePair = readNativeAdbPemKeyPair(nativeAdbKey);
            if (nativePair != null) {
                return new AdbCrypto(nativePair);
            }
        }

        File v2File = new File(adbDir, V2_KEY_FILE);
        if (v2File.exists()) {
            KeyPair parsed = readV2KeyPair(v2File);
            if (parsed != null) {
                return new AdbCrypto(parsed);
            }
        }

        File legacyFile = new File(adbDir, LEGACY_KEY_FILE);
        if (legacyFile.exists()) {
            KeyPair migrated = readLegacyKeyPair(legacyFile);
            if (migrated != null) {
                writeV2KeyPair(v2File, migrated);
                legacyFile.delete();
                return new AdbCrypto(migrated);
            }
        }

        try {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
            kpg.initialize(KEY_LENGTH_BITS);
            KeyPair kp = kpg.generateKeyPair();
            writeV2KeyPair(v2File, kp);
            return new AdbCrypto(kp);
        } catch (Throwable t) {
            throw new RuntimeException("Failed to generate ADB keypair: " + t.getMessage(), t);
        }
    }

    static KeyPair readNativeAdbPemKeyPair(File pemFile) {
        try {
            long len = pemFile.length();
            if (len <= 0 || len > MAX_KEY_BYTES) return null;
            byte[] rawBytes = new byte[(int) len];
            try (DataInputStream in = new DataInputStream(new FileInputStream(pemFile))) {
                in.readFully(rawBytes);
            }
            String pem = new String(rawBytes, StandardCharsets.US_ASCII);
            boolean isPkcs1 = pem.contains("BEGIN RSA PRIVATE KEY");
            boolean isPkcs8 = pem.contains("BEGIN PRIVATE KEY");
            if (!isPkcs1 && !isPkcs8) return null;

            StringBuilder b64 = new StringBuilder(pem.length());
            for (String line : pem.split("\\r?\\n")) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("-----")) continue;
                b64.append(trimmed);
            }
            if (b64.length() == 0) return null;

            byte[] der = Base64.getDecoder().decode(b64.toString());
            byte[] pkcs8 = isPkcs1 ? wrapPkcs1InPkcs8(der) : der;
            KeyFactory kf = KeyFactory.getInstance("RSA");
            PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
            if (!(priv instanceof RSAPrivateCrtKey)) return null;
            RSAPrivateCrtKey crt = (RSAPrivateCrtKey) priv;
            PublicKey pub = kf.generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
            if (pub instanceof RSAPublicKey) {
                return new KeyPair(pub, priv);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to read native .android/adbkey PEM: " + t.getMessage());
        }
        return null;
    }

    private static byte[] wrapPkcs1InPkcs8(byte[] pkcs1) {
        // ASN.1 AlgorithmIdentifier for rsaEncryption (1.2.840.113549.1.1.1) + NULL
        byte[] algId = new byte[]{
                0x30, 0x0D,
                0x06, 0x09, 0x2A, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xF7, 0x0D, 0x01, 0x01, 0x01,
                0x05, 0x00
        };
        byte[] version = new byte[]{0x02, 0x01, 0x00};
        byte[] octetHeader = encodeAsn1TagAndLength((byte) 0x04, pkcs1.length);
        int innerLen = version.length + algId.length + octetHeader.length + pkcs1.length;
        byte[] seqHeader = encodeAsn1TagAndLength((byte) 0x30, innerLen);

        ByteArrayOutputStream out = new ByteArrayOutputStream(seqHeader.length + innerLen);
        out.write(seqHeader, 0, seqHeader.length);
        out.write(version, 0, version.length);
        out.write(algId, 0, algId.length);
        out.write(octetHeader, 0, octetHeader.length);
        out.write(pkcs1, 0, pkcs1.length);
        return out.toByteArray();
    }

    private static byte[] encodeAsn1TagAndLength(byte tag, int length) {
        if (length < 128) {
            return new byte[]{tag, (byte) length};
        } else if (length < 256) {
            return new byte[]{tag, (byte) 0x81, (byte) length};
        } else {
            return new byte[]{tag, (byte) 0x82, (byte) ((length >> 8) & 0xFF), (byte) (length & 0xFF)};
        }
    }

    private static KeyPair readV2KeyPair(File file) {
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            int magic = in.readInt();
            if (magic != V2_MAGIC) return null;
            int privLen = in.readInt();
            if (privLen <= 0 || privLen > MAX_KEY_BYTES) return null;
            byte[] privBytes = new byte[privLen];
            in.readFully(privBytes);

            int pubLen = in.readInt();
            if (pubLen <= 0 || pubLen > MAX_KEY_BYTES) return null;
            byte[] pubBytes = new byte[pubLen];
            in.readFully(pubBytes);

            KeyFactory kf = KeyFactory.getInstance("RSA");
            PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(privBytes));
            PublicKey pub = kf.generatePublic(new X509EncodedKeySpec(pubBytes));
            if (priv instanceof RSAPrivateKey && pub instanceof RSAPublicKey) {
                return new KeyPair(pub, priv);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to read v2 ADB keypair, regenerating if needed: " + t.getMessage());
        }
        return null;
    }

    private static KeyPair readLegacyKeyPair(File legacyFile) {
        try (ObjectInputStream in = new ObjectInputStream(new FileInputStream(legacyFile))) {
            Object obj = in.readObject();
            if (obj instanceof KeyPair) {
                KeyPair kp = (KeyPair) obj;
                if (kp.getPrivate() instanceof RSAPrivateKey && kp.getPublic() instanceof RSAPublicKey) {
                    return kp;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Legacy ADB keypair unreadable: " + t.getMessage());
        }
        return null;
    }

    private static void writeV2KeyPair(File file, KeyPair kp) {
        byte[] privBytes = kp.getPrivate().getEncoded();
        byte[] pubBytes = kp.getPublic().getEncoded();
        if (privBytes == null || pubBytes == null) {
            throw new IllegalStateException("KeyPair missing PKCS#8/X.509 encoding");
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(12 + privBytes.length + pubBytes.length);
        try (DataOutputStream out = new DataOutputStream(buffer)) {
            out.writeInt(V2_MAGIC);
            out.writeInt(privBytes.length);
            out.write(privBytes);
            out.writeInt(pubBytes.length);
            out.write(pubBytes);
            out.flush();
        } catch (IOException e) {
            throw new IllegalStateException("Unable to serialize ADB keypair", e);
        }

        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(temp)) {
            fos.write(buffer.toByteArray());
            fos.getFD().sync();
        } catch (IOException e) {
            temp.delete();
            throw new RuntimeException("Failed to persist ADB keypair: " + e.getMessage(), e);
        }
        if (file.exists() && !file.delete()) {
            Log.w(TAG, "Failed to delete old ADB key file before replace");
        }
        if (!temp.renameTo(file)) {
            throw new RuntimeException("Failed to rename ADB keypair temp file");
        }
    }

    public byte[] signAdbToken(byte[] token) {
        byte[] padded = new byte[256];
        System.arraycopy(SIGNATURE_PADDING, 0, padded, 0, SIGNATURE_PADDING.length);
        System.arraycopy(token, 0, padded, SIGNATURE_PADDING.length, token.length);

        RSAPrivateKey priv = (RSAPrivateKey) keyPair.getPrivate();
        BigInteger m = new BigInteger(1, padded);
        BigInteger c = m.modPow(priv.getPrivateExponent(), priv.getModulus());

        byte[] raw = c.toByteArray();
        byte[] result = new byte[256];
        if (raw.length > 256) {
            System.arraycopy(raw, raw.length - 256, result, 0, 256);
        } else {
            System.arraycopy(raw, 0, result, 256 - raw.length, raw.length);
        }
        return result;
    }

    public byte[] getAdbPublicKeyPayload() {
        byte[] converted = convertRsaPublicKeyToAdbFormat((RSAPublicKey) keyPair.getPublic());
        String b64 = Base64.getEncoder().encodeToString(converted);
        String fullKey = b64 + " antcontainer@localhost\0";
        return fullKey.getBytes(StandardCharsets.UTF_8);
    }

    RSAPublicKey getPublicKey() {
        return (RSAPublicKey) keyPair.getPublic();
    }

    private static byte[] convertRsaPublicKeyToAdbFormat(RSAPublicKey pubkey) {
        BigInteger r32 = BigInteger.ZERO.setBit(32);
        BigInteger n = pubkey.getModulus();
        BigInteger r = BigInteger.ZERO.setBit(KEY_LENGTH_WORDS * 32);
        BigInteger rr = r.modPow(BigInteger.valueOf(2), n);
        BigInteger rem = n.remainder(r32);
        BigInteger n0inv = rem.modInverse(r32);
        n0inv = r32.subtract(n0inv);

        int[] myN = new int[KEY_LENGTH_WORDS];
        int[] myRr = new int[KEY_LENGTH_WORDS];
        BigInteger div = BigInteger.ZERO.setBit(32);

        BigInteger nTemp = n;
        for (int i = 0; i < KEY_LENGTH_WORDS; i++) {
            BigInteger[] res = nTemp.divideAndRemainder(div);
            nTemp = res[0];
            myN[i] = res[1].intValue();
        }

        BigInteger rrTemp = rr;
        for (int i = 0; i < KEY_LENGTH_WORDS; i++) {
            BigInteger[] res = rrTemp.divideAndRemainder(div);
            rrTemp = res[0];
            myRr[i] = res[1].intValue();
        }

        ByteBuffer b = ByteBuffer.allocate(4 + 4 + KEY_LENGTH_WORDS * 4 + KEY_LENGTH_WORDS * 4 + 4);
        b.order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(KEY_LENGTH_WORDS);
        b.putInt(n0inv.intValue());
        for (int i = 0; i < KEY_LENGTH_WORDS; i++) {
            b.putInt(myN[i]);
        }
        for (int i = 0; i < KEY_LENGTH_WORDS; i++) {
            b.putInt(myRr[i]);
        }
        b.putInt(pubkey.getPublicExponent().intValue());
        return b.array();
    }
}
