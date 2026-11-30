import top.niunaijun.blackbox.utils.ObsoleteGameBundles;
import java.nio.file.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

public final class ObsoleteGameBundlesTest {
    static final String NAME = "0123456789abcdef0123456789abcdef.assetbundles";
    static int checks;
    static void check(boolean ok) { checks++; if (!ok) throw new AssertionError("Check " + checks); }
    static String md5(byte[] bytes) throws Exception {
        StringBuilder out = new StringBuilder();
        for (byte b : MessageDigest.getInstance("MD5").digest(bytes)) out.append(String.format("%02x", b & 255));
        return out.toString();
    }
    static class Fixture {
        Path root, source, shared, record;
        Map<String, String> catalog = new HashMap<>();
        Fixture() throws Exception {
            root = Files.createTempDirectory("ant-obsolete-bundle-");
            source = Files.createDirectory(root.resolve("private"));
            shared = Files.createDirectory(root.resolve("shared")); record = root.resolve("version.bin");
            Files.writeString(source.resolve("VersionTime.txt"), "\uFEFF6.0.150");
            Files.writeString(shared.resolve("VersionTime.txt"), "6.0.191");
            Files.writeString(source.resolve(NAME), "old-private-data");
            byte[] replacement = "verified-current-data".getBytes(StandardCharsets.UTF_8);
            Files.write(shared.resolve(NAME), replacement); catalog.put(NAME, md5(replacement));
            version(600000191.0);
        }
        void version(double value) throws Exception {
            byte[] bytes = Base64.getDecoder().decode("AAEAAAD/////AQAAAAAAAAAEAQAAAA1TeXN0ZW0uRG91YmxlAQAAAAdtX3ZhbHVlAAYAAABLo+HBQQs=");
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putDouble(50, value); Files.write(record, bytes);
        }
        int catalogReads;
        long prune() throws Exception { return ObsoleteGameBundles.prune(source.toFile(), shared.toFile(), record.toFile(), () -> { catalogReads++; return catalog; }); }
        void retained() { check(Files.exists(source.resolve(NAME))); }
    }
    public static void main(String[] args) throws Exception {
        Fixture good = new Fixture();
        Files.writeString(good.source.resolve("login.json"), "private-account");
        Files.writeString(good.source.resolve("unfinished.ass"), "partial");
        Files.writeString(good.source.resolve("Version.txt"), "private-catalog");
        check(good.prune() == "old-private-data".length());
        check(!Files.exists(good.source.resolve(NAME)));
        check(Files.readString(good.shared.resolve(NAME)).equals("verified-current-data"));
        check(Files.exists(good.source.resolve("VersionTime.txt")));
        check(Files.readString(good.source.resolve("login.json")).equals("private-account"));
        check(Files.exists(good.source.resolve("unfinished.ass")) && Files.exists(good.source.resolve("Version.txt")));
        check(good.prune() == 0);
        check(good.catalogReads == 1);
        Fixture old = new Fixture(); old.version(600000150.0); check(old.prune() == 0); old.retained();
        check(old.catalogReads == 0);
        Fixture future = new Fixture(); Files.writeString(future.source.resolve("VersionTime.txt"), "6.0.192"); check(future.prune() == 0); future.retained();
        Fixture same = new Fixture(); Files.writeString(same.source.resolve("VersionTime.txt"), "6.0.191"); check(same.prune() == 0); same.retained();
        Fixture corrupt = new Fixture(); Files.writeString(corrupt.shared.resolve(NAME), "partial-download"); check(corrupt.prune() == 0); corrupt.retained();
        Fixture absent = new Fixture(); Files.delete(absent.shared.resolve(NAME)); check(absent.prune() == 0); absent.retained();
        Fixture uncataloged = new Fixture(); uncataloged.catalog.clear(); check(uncataloged.prune() == 0); uncataloged.retained();
        Fixture malformed = new Fixture(); byte[] record = Files.readAllBytes(malformed.record); record[10] ^= 1; Files.write(malformed.record, record); check(malformed.prune() == 0); malformed.retained();
        Fixture unknown = new Fixture(); Files.writeString(unknown.source.resolve("VersionTime.txt"), "unknown"); check(unknown.prune() == 0); unknown.retained();
        Fixture missing = new Fixture(); Files.delete(missing.record); check(missing.prune() == 0); missing.retained();
        Fixture invalidHash = new Fixture(); invalidHash.catalog.put(NAME, "not-a-checksum"); check(invalidHash.prune() == 0); invalidHash.retained();
        Fixture nan = new Fixture(); nan.version(Double.NaN); check(nan.prune() == 0); nan.retained();
        Fixture link = new Fixture();
        try {
            Files.delete(link.shared.resolve(NAME));
            Files.createSymbolicLink(link.shared.resolve(NAME), good.shared.resolve(NAME));
            check(link.prune() == 0); link.retained();
        } catch (UnsupportedOperationException | java.nio.file.FileSystemException unsupported) { /* Windows may forbid symlink creation. */ }
        System.out.println("PASS: " + checks + " version/checksum/record checks; credentials, partial files, catalogs and corrupt replacements retained");
    }
}
