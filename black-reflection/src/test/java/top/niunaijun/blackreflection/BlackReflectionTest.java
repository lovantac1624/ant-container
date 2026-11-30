package top.niunaijun.blackreflection;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import top.niunaijun.blackreflection.annotation.BClass;
import top.niunaijun.blackreflection.annotation.BConstructorNotProcess;
import top.niunaijun.blackreflection.annotation.BFieldCheckNotProcess;
import top.niunaijun.blackreflection.annotation.BFieldNotProcess;
import top.niunaijun.blackreflection.annotation.BFieldSetNotProcess;
import top.niunaijun.blackreflection.annotation.BMethodCheckNotProcess;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class BlackReflectionTest {

    public static final class SampleTarget {
        private static String sStaticValue = "init";
        private int mCount;

        private SampleTarget(int count) {
            this.mCount = count;
        }

        private int add(int delta) {
            this.mCount += delta;
            return this.mCount;
        }

        private static String greet(String name) {
            return "hello-" + name;
        }
    }

    @BClass(SampleTarget.class)
    public interface SampleStaticProxy {
        @BFieldNotProcess
        String sStaticValue();

        @BFieldSetNotProcess
        void _set_sStaticValue(Object value);

        @BFieldCheckNotProcess
        Field _check_sStaticValue();

        @BMethodCheckNotProcess
        Method _check_greet(String name);

        @BConstructorNotProcess
        SampleTarget _new(int count);

        String greet(String name);

        String missingMethod();
    }

    @BClass(SampleTarget.class)
    public interface SampleInstanceProxy {
        @BFieldNotProcess
        Integer mCount();

        @BFieldSetNotProcess
        void _set_mCount(Object value);

        Integer add(int delta);
    }

    @Test
    public void staticAndInstanceMembersWorkAndCacheProxy() {
        SampleStaticProxy p1 = BlackReflection.create(SampleStaticProxy.class, null, false);
        SampleStaticProxy p2 = BlackReflection.create(SampleStaticProxy.class, null, false);
        assertSame(p1, p2);
        assertNotNull(p1._check_sStaticValue());
        assertNotNull(p1._check_greet("x"));

        p1._set_sStaticValue("updated");
        assertEquals("updated", p1.sStaticValue());
        assertEquals("hello-world", p1.greet("world"));
        assertNull(p1.missingMethod());

        SampleTarget target = p1._new(10);
        assertNotNull(target);
        SampleInstanceProxy inst = BlackReflection.create(SampleInstanceProxy.class, target, false);
        assertEquals(Integer.valueOf(10), inst.mCount());
        assertEquals(Integer.valueOf(15), inst.add(5));
        inst._set_mCount(42);
        assertEquals(Integer.valueOf(42), inst.mCount());
    }

    @Test
    public void concurrentAccessIsThreadSafe() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<String>> tasks = new ArrayList<>();
            for (int i = 0; i < 64; i++) {
                final int idx = i;
                tasks.add(() -> {
                    SampleStaticProxy proxy = BlackReflection.create(SampleStaticProxy.class, null, false);
                    return proxy.greet("t" + idx);
                });
            }
            List<Future<String>> results = pool.invokeAll(tasks);
            for (int i = 0; i < results.size(); i++) {
                assertEquals("hello-t" + i, results.get(i).get());
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
