package top.niunaijun.blackbox.proxy;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import java.util.Map;
import java.util.WeakHashMap;
import top.niunaijun.blackbox.utils.compat.ProviderTransportScope;

/** Local provider transport forwarded without changing the Binder caller identity. */
public final class ProviderTransportBinder extends Binder {
    private static final Map<IBinder, IBinder> WRAPPERS = new WeakHashMap<>();
    private final IBinder target;

    private ProviderTransportBinder(IBinder target, String descriptor) {
        this.target = target;
        attachInterface(null, descriptor);
    }

    public static synchronized IBinder wrap(IBinder target) throws RemoteException {
        // A scope cannot cross another IPC. Only wrap a provider owned by this process.
        if (!(target instanceof Binder) || target instanceof ProviderTransportBinder) return target;
        String descriptor = target.getInterfaceDescriptor();
        if (!"android.content.IContentProvider".equals(descriptor)) return target;
        IBinder wrapper = WRAPPERS.get(target);
        if (wrapper == null) {
            wrapper = new ProviderTransportBinder(target, descriptor);
            WRAPPERS.put(target, wrapper);
        }
        return wrapper;
    }

    @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
        try (ProviderTransportScope ignored = ProviderTransportScope.enter()) {
            // Local Binder.transact calls onTransact on this thread and preserves identity.
            return target.transact(code, data, reply, flags);
        }
    }
}
