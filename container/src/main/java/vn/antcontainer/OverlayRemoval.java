package vn.antcontainer;

import java.util.function.Consumer;
import java.util.function.Predicate;

/** WindowManager registration can precede View attachment; always attempt removal. */
public final class OverlayRemoval {
    private OverlayRemoval() {}
    public static <T> boolean remove(T view, Consumer<T> removeImmediately, Predicate<T> attached) {
        try {
            removeImmediately.accept(view);
        } catch (IllegalArgumentException alreadyRemoved) {
            return !attached.test(view);
        } catch (RuntimeException retryable) {
            return false;
        }
        return !attached.test(view);
    }
}
