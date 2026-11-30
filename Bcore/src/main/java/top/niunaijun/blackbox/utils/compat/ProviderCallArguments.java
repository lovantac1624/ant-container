package top.niunaijun.blackbox.utils.compat;

import java.util.function.Consumer;
import java.util.function.Predicate;

/** Only the caller header may change; authorities, selections, methods and values are payload. */
public final class ProviderCallArguments {
    private ProviderCallArguments() { }
    public static Object[] forHost(Object[] args, String host,
                                   Predicate<Object> isAttribution, Consumer<Object> fixHead) {
        if (args == null) return null;
        Object[] result = args.clone();
        if (result.length > 0) {
            if (result[0] instanceof String) result[0] = host; // legacy callingPackage
            else if (result[0] != null && isAttribution.test(result[0])) fixHead.accept(result[0]);
        }
        return result;
    }
}
