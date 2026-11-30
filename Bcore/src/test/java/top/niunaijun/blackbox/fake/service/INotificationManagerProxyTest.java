package top.niunaijun.blackbox.fake.service;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class INotificationManagerProxyTest {

    public static class BaseFakeSlice {
        private final List<?> items;

        BaseFakeSlice(List<?> items) {
            this.items = items;
        }

        public List<?> getList() {
            return items;
        }
    }

    public static final class SubclassFakeSlice extends BaseFakeSlice {
        SubclassFakeSlice(List<?> items) {
            super(items);
        }
    }

    @Test
    public void extractSliceListHandlesNullAndShortArgumentsSafely() {
        assertNull(INotificationManagerProxy.extractSliceList(null));
        assertNull(INotificationManagerProxy.extractSliceList(new Object[0]));
        assertNull(INotificationManagerProxy.extractSliceList(new Object[]{"com.google.android.gms"}));
        assertNull(INotificationManagerProxy.extractSliceList(new Object[]{"com.google.android.gms", null}));
    }

    @Test
    public void extractSliceListReadsInheritedGetListMethodAndNullReturns() {
        List<String> expected = Arrays.asList("group-a", "group-b");
        SubclassFakeSlice validSlice = new SubclassFakeSlice(expected);
        SubclassFakeSlice nullListSlice = new SubclassFakeSlice(null);

        List<?> extracted = INotificationManagerProxy.extractSliceList(
                new Object[]{"com.google.android.gms", validSlice});
        assertNotNull(extracted);
        assertEquals(expected, extracted);

        assertNull(INotificationManagerProxy.extractSliceList(
                new Object[]{"com.google.android.gms", nullListSlice}));
    }

    @Test
    public void createNotificationChannelGroupsHookDoesNotThrowWhenSliceListIsNull() throws Throwable {
        INotificationManagerProxy.CreateNotificationChannelGroups groupsHook =
                new INotificationManagerProxy.CreateNotificationChannelGroups();
        INotificationManagerProxy.CreateNotificationChannels channelsHook =
                new INotificationManagerProxy.CreateNotificationChannels();

        Object[] nullSliceArgs = new Object[]{"com.google.android.gms", new SubclassFakeSlice(null)};
        Object[] nullArg = new Object[]{"com.google.android.gms", null};

        assertEquals(0, groupsHook.hook(null, null, nullSliceArgs));
        assertEquals(0, groupsHook.hook(null, null, nullArg));
        assertEquals(0, channelsHook.hook(null, null, nullSliceArgs));
        assertEquals(0, channelsHook.hook(null, null, nullArg));
    }
}
