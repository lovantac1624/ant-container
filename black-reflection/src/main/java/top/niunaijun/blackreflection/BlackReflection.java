package top.niunaijun.blackreflection;

import java.lang.annotation.Annotation;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.concurrent.ConcurrentHashMap;

import top.niunaijun.blackreflection.annotation.BClass;
import top.niunaijun.blackreflection.annotation.BClassName;
import top.niunaijun.blackreflection.annotation.BClassNameNotProcess;
import top.niunaijun.blackreflection.annotation.BConstructor;
import top.niunaijun.blackreflection.annotation.BConstructorNotProcess;
import top.niunaijun.blackreflection.annotation.BField;
import top.niunaijun.blackreflection.annotation.BFieldCheckNotProcess;
import top.niunaijun.blackreflection.annotation.BFieldNotProcess;
import top.niunaijun.blackreflection.annotation.BFieldSetNotProcess;
import top.niunaijun.blackreflection.annotation.BMethodCheckNotProcess;
import top.niunaijun.blackreflection.annotation.BParamClass;
import top.niunaijun.blackreflection.annotation.BParamClassName;
import top.niunaijun.blackreflection.utils.Reflector;

@SuppressWarnings("unchecked")
public class BlackReflection {
    public static boolean DEBUG = false;
    public static boolean CACHE = true;

    private static final ConcurrentHashMap<Class<?>, Object> sProxyCache = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, Object> sProxyWithExceptionCache = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, Class<?>> sTargetClassCache = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Method, CachedMember> sMemberCache = new ConcurrentHashMap<>();

    private enum MemberKind {
        FIELD_GET,
        FIELD_SET,
        FIELD_CHECK,
        METHOD_CHECK,
        CONSTRUCTOR,
        METHOD_CALL
    }

    private static final class CachedMember {
        final MemberKind kind;
        final String targetName;
        final Class<?>[] paramTypes;
        final Field field;
        final Method method;
        final Constructor<?> constructor;
        final Throwable resolutionError;

        CachedMember(MemberKind kind,
                     String targetName,
                     Class<?>[] paramTypes,
                     Field field,
                     Method method,
                     Constructor<?> constructor,
                     Throwable resolutionError) {
            this.kind = kind;
            this.targetName = targetName;
            this.paramTypes = paramTypes;
            this.field = field;
            this.method = method;
            this.constructor = constructor;
            this.resolutionError = resolutionError;
        }
    }

    public static <T> T create(Class<T> clazz, final Object caller, boolean withException) {
        try {
            T proxy = getProxy(clazz, caller, withException);
            if (proxy != null) {
                return proxy;
            }
            final WeakReference<Object> weakCaller = caller == null ? null : new WeakReference<>(caller);
            final Class<?> targetClass = resolveTargetClass(clazz);

            Object o = Proxy.newProxyInstance(clazz.getClassLoader(), new Class[]{clazz}, new InvocationHandler() {
                @Override
                public Object invoke(Object proxyObj, Method interfaceMethod, Object[] args) throws Throwable {
                    if (interfaceMethod.getDeclaringClass() == Object.class) {
                        return handleObjectMethod(proxyObj, interfaceMethod, args);
                    }
                    final Class<?> returnType = interfaceMethod.getReturnType();
                    try {
                        final boolean isStatic = weakCaller == null;
                        final Object callerInstance = isStatic ? null : weakCaller.get();
                        final CachedMember member = resolveMember(targetClass, interfaceMethod);
                        return dispatchMember(member, targetClass, isStatic, callerInstance, returnType, args);
                    } catch (Throwable throwable) {
                        if (DEBUG) {
                            Throwable cause = throwable.getCause() != null ? throwable.getCause() : throwable;
                            cause.printStackTrace();
                        }
                        if (throwable instanceof BlackNullPointerException) {
                            throw new NullPointerException(throwable.getMessage());
                        }
                        if (withException) {
                            throw throwable;
                        }
                    }
                    return generateNullValue(returnType);
                }
            });

            if (caller == null) {
                ConcurrentHashMap<Class<?>, Object> map = withException ? sProxyWithExceptionCache : sProxyCache;
                Object existing = map.putIfAbsent(clazz, o);
                if (existing != null) {
                    return (T) existing;
                }
            }
            return (T) o;
        } catch (ClassNotFoundException e) {
            if (DEBUG) {
                e.printStackTrace();
            }
        }
        return null;
    }

    private static Object handleObjectMethod(Object proxy, Method method, Object[] args) {
        String name = method.getName();
        if ("toString".equals(name)) {
            return proxy.getClass().getName() + "@" + Integer.toHexString(System.identityHashCode(proxy));
        }
        if ("hashCode".equals(name)) {
            return System.identityHashCode(proxy);
        }
        if ("equals".equals(name)) {
            return proxy == (args != null && args.length > 0 ? args[0] : null);
        }
        return null;
    }

    private static Object dispatchMember(CachedMember member,
                                         Class<?> targetClass,
                                         boolean isStatic,
                                         Object callerInstance,
                                         Class<?> returnType,
                                         Object[] args) throws Throwable {
        switch (member.kind) {
            case FIELD_CHECK:
                return member.field;
            case METHOD_CHECK:
                return member.method;
            case FIELD_GET: {
                if (member.field == null) {
                    throw wrapMissing(member, "Field " + member.targetName + " not found");
                }
                if (!isStatic && callerInstance == null) {
                    return generateNullValue(returnType);
                }
                Object target = isStatic ? null : checkedCaller(targetClass, callerInstance, member.field);
                return member.field.get(target);
            }
            case FIELD_SET: {
                if (member.field == null) {
                    throw wrapMissing(member, "Field " + member.targetName + " not found");
                }
                if (!isStatic && callerInstance == null) {
                    return 0;
                }
                Object target = isStatic ? null : checkedCaller(targetClass, callerInstance, member.field);
                member.field.set(target, args != null && args.length > 0 ? args[0] : null);
                return 0;
            }
            case CONSTRUCTOR: {
                if (member.constructor == null) {
                    throw wrapMissing(member, "Constructor not found");
                }
                try {
                    return member.constructor.newInstance(args);
                } catch (InvocationTargetException e) {
                    throw new Exception("Oops!", e.getTargetException());
                }
            }
            case METHOD_CALL:
            default: {
                if (member.method == null) {
                    throw wrapMissing(member, "Method " + member.targetName + " not found");
                }
                if (!isStatic && callerInstance == null) {
                    return generateNullValue(returnType);
                }
                Object target = isStatic ? null : checkedCaller(targetClass, callerInstance, member.method);
                try {
                    return member.method.invoke(target, args);
                } catch (InvocationTargetException e) {
                    throw new Exception("Oops!", e.getTargetException());
                }
            }
        }
    }

    private static Object checkedCaller(Class<?> targetClass, Object caller, java.lang.reflect.Member member) throws Exception {
        if (caller == null && !Modifier.isStatic(member.getModifiers())) {
            throw new Exception("Need a caller!");
        }
        if (caller != null && !targetClass.isInstance(caller)) {
            throw new Exception("Caller [" + caller + "] is not an instance of type [" + targetClass + "]!");
        }
        return caller;
    }

    private static Throwable wrapMissing(CachedMember member, String fallbackMessage) {
        if (member.resolutionError != null) {
            return member.resolutionError;
        }
        return new Exception(fallbackMessage);
    }

    private static CachedMember resolveMember(Class<?> targetClass, Method interfaceMethod) {
        if (CACHE) {
            CachedMember cached = sMemberCache.get(interfaceMethod);
            if (cached != null) {
                return cached;
            }
        }
        CachedMember resolved = buildMember(targetClass, interfaceMethod);
        if (CACHE) {
            CachedMember existing = sMemberCache.putIfAbsent(interfaceMethod, resolved);
            if (existing != null) {
                return existing;
            }
        }
        return resolved;
    }

    private static CachedMember buildMember(Class<?> targetClass, Method interfaceMethod) {
        String name = interfaceMethod.getName();

        if (interfaceMethod.getAnnotation(BField.class) != null
                || interfaceMethod.getAnnotation(BFieldNotProcess.class) != null) {
            return resolveFieldMember(targetClass, MemberKind.FIELD_GET, name);
        }
        if (interfaceMethod.getAnnotation(BFieldSetNotProcess.class) != null) {
            String fieldName = name.startsWith("_set_") ? name.substring("_set_".length()) : name;
            return resolveFieldMember(targetClass, MemberKind.FIELD_SET, fieldName);
        }
        if (interfaceMethod.getAnnotation(BFieldCheckNotProcess.class) != null) {
            String fieldName = name.startsWith("_check_") ? name.substring("_check_".length()) : name;
            return resolveFieldMember(targetClass, MemberKind.FIELD_CHECK, fieldName);
        }

        Class<?>[] paramTypes;
        try {
            paramTypes = getParamClass(interfaceMethod);
        } catch (Throwable t) {
            MemberKind kind = interfaceMethod.getAnnotation(BMethodCheckNotProcess.class) != null
                    ? MemberKind.METHOD_CHECK
                    : (interfaceMethod.getAnnotation(BConstructor.class) != null
                    || interfaceMethod.getAnnotation(BConstructorNotProcess.class) != null
                    ? MemberKind.CONSTRUCTOR : MemberKind.METHOD_CALL);
            return new CachedMember(kind, name, null, null, null, null, t);
        }

        if (interfaceMethod.getAnnotation(BMethodCheckNotProcess.class) != null) {
            String methodName = name.startsWith("_check_") ? name.substring("_check_".length()) : name;
            return resolveMethodMember(targetClass, MemberKind.METHOD_CHECK, methodName, paramTypes);
        }
        if (interfaceMethod.getAnnotation(BConstructor.class) != null
                || interfaceMethod.getAnnotation(BConstructorNotProcess.class) != null) {
            try {
                Constructor<?> ctor = targetClass.getDeclaredConstructor(paramTypes);
                ctor.setAccessible(true);
                return new CachedMember(MemberKind.CONSTRUCTOR, name, paramTypes, null, null, ctor, null);
            } catch (Throwable t) {
                return new CachedMember(MemberKind.CONSTRUCTOR, name, paramTypes, null, null, null, new Exception("Oops!", t));
            }
        }
        return resolveMethodMember(targetClass, MemberKind.METHOD_CALL, name, paramTypes);
    }

    private static CachedMember resolveFieldMember(Class<?> targetClass, MemberKind kind, String fieldName) {
        try {
            Field f = Reflector.on(targetClass).field(fieldName).getField();
            return new CachedMember(kind, fieldName, null, f, null, null, null);
        } catch (Throwable t) {
            return new CachedMember(kind, fieldName, null, null, null, null, t);
        }
    }

    private static CachedMember resolveMethodMember(Class<?> targetClass,
                                                    MemberKind kind,
                                                    String methodName,
                                                    Class<?>[] paramTypes) {
        try {
            Method m = Reflector.on(targetClass).method(methodName, paramTypes).getMethod();
            return new CachedMember(kind, methodName, paramTypes, null, m, null, null);
        } catch (Throwable t) {
            return new CachedMember(kind, methodName, paramTypes, null, null, null, t);
        }
    }

    private static <T> T getProxy(Class<T> clazz, final Object caller, boolean withException) {
        if (caller == null) {
            Object o = withException ? sProxyWithExceptionCache.get(clazz) : sProxyCache.get(clazz);
            if (o != null) {
                return (T) o;
            }
        }
        return null;
    }

    private static Class<?>[] getParamClass(Method method) throws Throwable {
        Annotation[][] parameterAnnotations = method.getParameterAnnotations();
        Class<?>[] parameterTypes = method.getParameterTypes();
        Class<?>[] param = new Class<?>[parameterTypes.length];

        for (int i = 0; i < parameterTypes.length; i++) {
            Annotation[] parameterAnnotation = parameterAnnotations[i];
            boolean found = false;
            for (Annotation annotation : parameterAnnotation) {
                if (annotation instanceof BParamClassName) {
                    found = true;
                    param[i] = Class.forName(((BParamClassName) annotation).value());
                    break;
                } else if (annotation instanceof BParamClass) {
                    found = true;
                    param[i] = ((BParamClass) annotation).value();
                    break;
                }
            }
            if (!found) {
                param[i] = parameterTypes[i];
            }
        }
        return param;
    }

    private static Class<?> resolveTargetClass(Class<?> clazz) throws ClassNotFoundException {
        Class<?> cached = sTargetClassCache.get(clazz);
        if (cached != null) {
            return cached;
        }
        Class<?> resolved = getClassNameByBlackClass(clazz);
        Class<?> existing = sTargetClassCache.putIfAbsent(clazz, resolved);
        return existing != null ? existing : resolved;
    }

    private static Class<?> getClassNameByBlackClass(Class<?> clazz) throws ClassNotFoundException {
        BClass bClass = clazz.getAnnotation(BClass.class);
        BClassName bClassName = clazz.getAnnotation(BClassName.class);
        BClassNameNotProcess bClassNameNotProcess = clazz.getAnnotation(BClassNameNotProcess.class);
        if (bClass == null && bClassName == null && bClassNameNotProcess == null) {
            throw new RuntimeException("Not found @BClass or @BClassName");
        }
        if (bClass != null) {
            return bClass.value();
        }
        if (bClassName != null) {
            return Class.forName(bClassName.value());
        }
        return Class.forName(bClassNameNotProcess.value());
    }

    private static Object generateNullValue(Class<?> returnType) {
        if (returnType == void.class) {
            return 0;
        }
        if (returnType.isPrimitive()) {
            throw new BlackNullPointerException("value is null!");
        }
        return null;
    }
}
