import top.niunaijun.blackbox.utils.compat.AccountErrorStage;

public class AccountErrorStageTest {
    public static void main(String[] args) {
        String[][] cases = {
            {"bind failure", "bind-failed"}, {"remote exception", "remote-call"},
            {"disconnected", "disconnected"}, {"timeout", "timeout"},
            {"null binding", "null-binding"}, {"binding died", "binding-died"},
            {"invalid intent in bundle returned", "invalid-ui-intent"},
            {null, "authenticator-response"}, {"email=user@example.com token=secret", "authenticator-response"},
            {"bind failure email=user@example.com", "authenticator-response"}
        };
        for (String[] test : cases) if (!test[1].equals(AccountErrorStage.of(test[0]))) throw new AssertionError();
        System.out.println("PASS: " + cases.length + " account error label checks");
    }
}
