import top.niunaijun.blackbox.core.system.accounts.BUserAccounts;
import top.niunaijun.blackbox.core.system.accounts.BAccount;

/** Tests the actual account model using android.jar only for Parcelable type declarations. */
public class BUserAccountsRegionTest {
    static int checks;
    static void check(boolean ok) { checks++; if (!ok) throw new AssertionError("Check " + checks); }
    public static void main(String[] args) {
        BUserAccounts first = BUserAccounts.forUser(1, null);
        BUserAccounts second = BUserAccounts.forUser(2, null);
        check(first.userId == 1);
        check(second.userId == 2 && first != second);
        BUserAccounts legacy = new BUserAccounts();
        BAccount retained = new BAccount();
        legacy.accounts.add(retained);
        BUserAccounts repaired = BUserAccounts.forUser(1, legacy);
        check(repaired == legacy && repaired.userId == 1);
        check(repaired.accounts.size() == 1 && repaired.accounts.get(0) == retained);
        check(BUserAccounts.forUser(1, repaired) == repaired && repaired.userId == 1);
        check(second.accounts.isEmpty() && second.userId == 2);
        check(BUserAccounts.forUser(0, null).userId == 0);
        System.out.println("PASS: " + checks + " account region checks");
    }
}
