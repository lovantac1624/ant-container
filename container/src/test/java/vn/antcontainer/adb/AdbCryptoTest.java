package vn.antcontainer.adb;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.ObjectOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AdbCryptoTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void createsV2KeystoreAndReloadsSameKeypair() throws Exception {
        File dir = tempFolder.newFolder("adb_fresh");

        AdbCrypto first = AdbCrypto.loadOrCreate(dir);
        File v2File = new File(dir, "ant_adb_rsa_v2.bin");
        File legacyFile = new File(dir, "ant_adb.key");

        assertTrue(v2File.exists());
        assertFalse(legacyFile.exists());

        AdbCrypto second = AdbCrypto.loadOrCreate(dir);
        assertArrayEquals(first.getAdbPublicKeyPayload(), second.getAdbPublicKeyPayload());

        String payloadText = new String(first.getAdbPublicKeyPayload(), StandardCharsets.UTF_8);
        assertTrue(payloadText.endsWith(" antcontainer@localhost\0"));
    }

    @Test
    public void migratesLegacySerializedKeypairToV2AndDeletesLegacyFile() throws Exception {
        File dir = tempFolder.newFolder("adb_legacy");
        File legacyFile = new File(dir, "ant_adb.key");
        File v2File = new File(dir, "ant_adb_rsa_v2.bin");

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair legacyKp = kpg.generateKeyPair();
        try (ObjectOutputStream out = new ObjectOutputStream(new FileOutputStream(legacyFile))) {
            out.writeObject(legacyKp);
        }

        AdbCrypto migrated = AdbCrypto.loadOrCreate(dir);

        assertTrue(v2File.exists());
        assertFalse(legacyFile.exists());
        RSAPublicKey originalPub = (RSAPublicKey) legacyKp.getPublic();
        assertEquals(originalPub.getModulus(), migrated.getPublicKey().getModulus());
        assertEquals(originalPub.getPublicExponent(), migrated.getPublicKey().getPublicExponent());
    }

    @Test
    public void signAdbTokenProducesValidPkcs1Signature() throws Exception {
        File dir = tempFolder.newFolder("adb_sign");
        AdbCrypto crypto = AdbCrypto.loadOrCreate(dir);

        byte[] challenge = new byte[20];
        for (int i = 0; i < challenge.length; i++) {
            challenge[i] = (byte) (i + 1);
        }

        byte[] signature = crypto.signAdbToken(challenge);
        assertEquals(256, signature.length);

        RSAPublicKey pub = crypto.getPublicKey();
        BigInteger sigInt = new BigInteger(1, signature);
        BigInteger recovered = sigInt.modPow(pub.getPublicExponent(), pub.getModulus());
        byte[] padded = recovered.toByteArray();

        // Recovered RSA block has leading 0x00 stripped by BigInteger (255 bytes: 0x01 ... DigestInfo ... 20-byte token)
        assertEquals(255, padded.length);
        assertEquals(0x01, padded[0] & 0xFF);
        byte[] trailingToken = Arrays.copyOfRange(padded, padded.length - 20, padded.length);
        assertArrayEquals(challenge, trailingToken);
    }

    @Test
    public void recoversWhenV2KeyFileIsCorrupted() throws Exception {
        File dir = tempFolder.newFolder("adb_corrupt");
        File v2File = new File(dir, "ant_adb_rsa_v2.bin");
        try (FileOutputStream fos = new FileOutputStream(v2File)) {
            fos.write(new byte[]{1, 2, 3, 4, 5, 6});
        }

        AdbCrypto recovered = AdbCrypto.loadOrCreate(dir);
        assertTrue(v2File.exists());
        assertTrue(recovered.getAdbPublicKeyPayload().length > 32);
    }

    @Test
    public void prefersNativePairedAdbPemKeyWhenPresent() throws Exception {
        File dir = tempFolder.newFolder("adb_native_pem");
        File dotAndroid = new File(dir, ".android");
        assertTrue(dotAndroid.mkdirs());

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair nativeKp = kpg.generateKeyPair();
        String b64 = java.util.Base64.getMimeEncoder(64, new byte[]{'\n'})
                .encodeToString(nativeKp.getPrivate().getEncoded());
        String pemDash = "-----";
        String pem = pemDash + "BEGIN " + "PRIVATE KEY" + pemDash + "\n"
                + b64 + "\n"
                + pemDash + "END " + "PRIVATE KEY" + pemDash + "\n";
        try (FileOutputStream fos = new FileOutputStream(new File(dotAndroid, "adbkey"))) {
            fos.write(pem.getBytes(StandardCharsets.US_ASCII));
        }

        AdbCrypto loaded = AdbCrypto.loadOrCreate(dir);
        RSAPublicKey expectedPub = (RSAPublicKey) nativeKp.getPublic();
        assertEquals(expectedPub.getModulus(), loaded.getPublicKey().getModulus());
        assertEquals(expectedPub.getPublicExponent(), loaded.getPublicKey().getPublicExponent());
    }
}
