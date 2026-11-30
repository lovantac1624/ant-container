package top.niunaijun.blackbox.fake.service;

import android.content.IIntentReceiver;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ActivityManagerHookPolicyTest {

    @Test
    public void sendIntentSenderIndicesMatchAndroidQAndAndroidRPlusSignatures() {
        // Android 10 (Q): (IIntentSender, IBinder, int, Intent, String, IIntentReceiver, String, Bundle)
        Class<?>[] qTypes = new Class<?>[]{
                Object.class, IBinder.class, int.class, Intent.class,
                String.class, IIntentReceiver.class, String.class, Bundle.class
        };
        Object[] qArgs = new Object[]{null, null, 0, null, null, null, "com.google.perm", null};
        assertEquals(5, ActivityManagerHookPolicy.findSendIntentSenderFinishedReceiverIndex(qTypes, qArgs));
        assertEquals(6, ActivityManagerHookPolicy.findSendIntentSenderPermissionIndex(qTypes, qArgs));

        // Android 11-14 (R/S/T/U): (IApplicationThread, IIntentSender, IBinder, int, Intent, String, IIntentReceiver, String, Bundle)
        Class<?>[] rPlusTypes = new Class<?>[]{
                Object.class, Object.class, IBinder.class, int.class, Intent.class,
                String.class, IIntentReceiver.class, String.class, Bundle.class
        };
        Object[] rPlusArgs = new Object[]{null, null, null, 0, null, null, null, "com.google.perm", null};
        assertEquals(6, ActivityManagerHookPolicy.findSendIntentSenderFinishedReceiverIndex(rPlusTypes, rPlusArgs));
        assertEquals(7, ActivityManagerHookPolicy.findSendIntentSenderPermissionIndex(rPlusTypes, rPlusArgs));

        assertEquals(-1, ActivityManagerHookPolicy.findSendIntentSenderFinishedReceiverIndex(new Class<?>[]{String.class}, new Object[]{"x"}));
        assertEquals(-1, ActivityManagerHookPolicy.findSendIntentSenderPermissionIndex(new Class<?>[]{String.class}, new Object[]{"x"}));
    }

    @Test
    public void getIntentSenderUserIdIndexHandlesAllThreeFrameworkVariants() {
        // getIntentSender: intents=5, resolvedTypes=6, flags=7, options=8, userId=9
        Class<?>[] legacyTypes = new Class<?>[]{
                int.class, String.class, IBinder.class, String.class, int.class,
                Intent[].class, String[].class, int.class, Bundle.class, int.class
        };
        Object[] legacyArgs = new Object[]{1, "com.google.android.gms", null, null, 0,
                new Intent[0], null, 0, null, -1};
        assertEquals(9, ActivityManagerHookPolicy.findGetIntentSenderUserIdIndex(5, legacyTypes, legacyArgs));

        // getIntentSenderWithFeature: intents=6, resolvedTypes=7, flags=8, options=9, userId=10
        Class<?>[] featureTypes = new Class<?>[]{
                int.class, String.class, String.class, IBinder.class, String.class, int.class,
                Intent[].class, String[].class, int.class, Bundle.class, int.class
        };
        Object[] featureArgs = new Object[]{1, "com.google.android.gms", null, null, null, 0,
                new Intent[0], null, 0, null, 33};
        assertEquals(10, ActivityManagerHookPolicy.findGetIntentSenderUserIdIndex(6, featureTypes, featureArgs));

        // getIntentSenderWithSourceToken: intents=5, userId=9, trailing sourceToken=10 (IBinder)
        Class<?>[] sourceTokenTypes = new Class<?>[]{
                int.class, String.class, IBinder.class, String.class, int.class,
                Intent[].class, String[].class, int.class, Bundle.class, int.class, IBinder.class
        };
        Object[] sourceTokenArgs = new Object[]{1, "com.google.android.gms", null, null, 0,
                new Intent[0], null, 0, null, -1, null};
        assertEquals(9, ActivityManagerHookPolicy.findGetIntentSenderUserIdIndex(5, sourceTokenTypes, sourceTokenArgs));
    }

    @Test
    public void registerReceiverUserIdIndexTargetsUserIdNotFlags() {
        // Android 12/13/14 (S+): permission=6, userId=7, flags=8
        Class<?>[] sPlusTypes = new Class<?>[]{
                Object.class, String.class, String.class, String.class,
                IIntentReceiver.class, Object.class, String.class, int.class, int.class
        };
        Object[] sPlusArgs = new Object[]{null, "com.google.android.gms", null, "rcv", null, null, null, -1, 4};
        assertEquals(7, ActivityManagerHookPolicy.findRegisterReceiverUserIdIndex(6, sPlusTypes, sPlusArgs));

        // Android 11 (R): permission=5, userId=6, flags=7
        Class<?>[] rTypes = new Class<?>[]{
                Object.class, String.class, String.class,
                IIntentReceiver.class, Object.class, String.class, int.class, int.class
        };
        Object[] rArgs = new Object[]{null, "com.google.android.gms", null, null, null, null, 33, 0};
        assertEquals(6, ActivityManagerHookPolicy.findRegisterReceiverUserIdIndex(5, rTypes, rArgs));

        // Legacy registerReceiver: permission=4, userId=5, flags=6
        Class<?>[] preRTypes = new Class<?>[]{
                Object.class, String.class, IIntentReceiver.class, Object.class, String.class, int.class, int.class
        };
        Object[] preRArgs = new Object[]{null, "com.google.android.gms", null, null, null, -1, 0};
        assertEquals(5, ActivityManagerHookPolicy.findRegisterReceiverUserIdIndex(4, preRTypes, preRArgs));
    }

    @Test
    public void fillInExtraKeyFilterSkipsInternalBlackBoxKeys() {
        assertFalse(ActivityManagerHookPolicy.shouldMergeFillInExtraKey(null));
        assertFalse(ActivityManagerHookPolicy.shouldMergeFillInExtraKey("_B_|_target_"));
        assertFalse(ActivityManagerHookPolicy.shouldMergeFillInExtraKey("_B_|_user_id_"));
        assertFalse(ActivityManagerHookPolicy.shouldMergeFillInExtraKey("_B_|_pending_service_"));
        assertTrue(ActivityManagerHookPolicy.shouldMergeFillInExtraKey("result_code"));
        assertTrue(ActivityManagerHookPolicy.shouldMergeFillInExtraKey("com.google.android.gms.extra"));
    }

    @Test
    public void explicitAndImplicitBroadcastShadowActionsAndHostPrivateFilter() {
        assertEquals(
                ActivityManagerHookPolicy.ACTION_EXPLICIT_BROADCAST,
                ActivityManagerHookPolicy.resolveBroadcastShadowAction(null, true));
        assertEquals(
                ActivityManagerHookPolicy.ACTION_EXPLICIT_BROADCAST,
                ActivityManagerHookPolicy.resolveBroadcastShadowAction("com.google.android.checkin.CHECKIN", true));
        assertEquals(
                "com.google.android.checkin.CHECKIN_COMPLETE",
                ActivityManagerHookPolicy.resolveBroadcastShadowAction("com.google.android.checkin.CHECKIN_COMPLETE", false));
        assertNull(ActivityManagerHookPolicy.resolveBroadcastShadowAction(null, false));

        assertTrue(ActivityManagerHookPolicy.isHostPrivateBroadcastComponent(
                "vn.antcontainer.experimental",
                "vn.antcontainer.experimental",
                "vn.antcontainer.WindowBoundsReceiver"));
        assertTrue(ActivityManagerHookPolicy.isHostPrivateBroadcastComponent(
                "vn.antcontainer.experimental",
                "vn.antcontainer.experimental",
                "vn.antcontainer.FloatingBubbleReceiver"));
        assertFalse(ActivityManagerHookPolicy.isHostPrivateBroadcastComponent(
                "vn.antcontainer.experimental",
                "com.google.android.gms",
                "com.google.android.gms.checkin.EventLogService$Receiver"));

        assertTrue(ActivityManagerHookPolicy.isHostInternalBroadcast(
                "vn.antcontainer.experimental",
                "vn.antcontainer.experimental",
                "vn.antcontainer.action.VD_TOUCH_TARGET_CHANGED"));
        assertTrue(ActivityManagerHookPolicy.isHostInternalBroadcast(
                "vn.antcontainer.experimental",
                "vn.antcontainer.experimental",
                "vn.antcontainer.action.SHOW_INPUT"));
        assertFalse(ActivityManagerHookPolicy.isHostInternalBroadcast(
                "vn.antcontainer.experimental",
                "com.google.android.gms",
                "vn.antcontainer.action.SHOW_INPUT"));
        assertFalse(ActivityManagerHookPolicy.isHostInternalBroadcast(
                "vn.antcontainer.experimental",
                "vn.antcontainer.experimental",
                "com.google.android.checkin.CHECKIN_COMPLETE"));
        assertFalse(ActivityManagerHookPolicy.isHostInternalBroadcast(
                "vn.antcontainer.experimental",
                null,
                "vn.antcontainer.action.VD_TOUCH_TARGET_CHANGED"));
    }

    @Test
    public void googleCompatBackupPermissionAndDefaultReturnValuesAreScoped() {
        assertTrue(ActivityManagerHookPolicy.isGoogleCompatGrantedPermission(
                "vn.antcontainer.experimental",
                "com.google.android.gms",
                "android.permission.BACKUP"));
        assertTrue(ActivityManagerHookPolicy.isGoogleCompatGrantedPermission(
                "vn.antcontainer.experimental",
                "com.google.android.gsf",
                "android.permission.BACKUP"));
        assertFalse(ActivityManagerHookPolicy.isGoogleCompatGrantedPermission(
                "vn.antcontainer.experimental",
                "com.global.antgameru",
                "android.permission.BACKUP"));
        assertFalse(ActivityManagerHookPolicy.isGoogleCompatGrantedPermission(
                "vn.antcontainer.experimental",
                "vn.antcontainer.experimental",
                "android.permission.BACKUP"));
        assertFalse(ActivityManagerHookPolicy.isGoogleCompatGrantedPermission(
                "vn.antcontainer.experimental",
                "com.google.android.gms",
                "android.permission.READ_CONTACTS"));

        assertEquals(Boolean.FALSE, IBackupManagerProxy.defaultValueForReturnType(boolean.class));
        assertEquals(Integer.valueOf(0), IBackupManagerProxy.defaultValueForReturnType(int.class));
        assertEquals(Long.valueOf(0L), IBackupManagerProxy.defaultValueForReturnType(long.class));
        assertNull(IBackupManagerProxy.defaultValueForReturnType(void.class));
        assertNull(IBackupManagerProxy.defaultValueForReturnType(String.class));
        assertEquals(0, ((String[]) IBackupManagerProxy.defaultValueForReturnType(String[].class)).length);
        assertEquals(0, ((java.util.List<?>) IBackupManagerProxy.defaultValueForReturnType(java.util.List.class)).size());
    }

    @Test
    public void googleConnectionUnbindAndThrottlePoliciesWorkAsExpected() {
        assertTrue(ActivityManagerHookPolicy.shouldUnbindGoogleConnection("com.google.android.gms", false));
        assertTrue(ActivityManagerHookPolicy.shouldUnbindGoogleConnection("com.google.android.gsf", false));
        assertFalse(ActivityManagerHookPolicy.shouldUnbindGoogleConnection("com.google.android.gms", true));
        assertFalse(ActivityManagerHookPolicy.shouldUnbindGoogleConnection("com.global.antgameru", false));
        assertFalse(ActivityManagerHookPolicy.shouldUnbindGoogleConnection(null, false));

        java.util.Map<String, Long> logMap = new java.util.HashMap<>();
        assertTrue(ActivityManagerHookPolicy.shouldLogThrottled(logMap, "k1", 10_000L, 30_000L));
        assertFalse(ActivityManagerHookPolicy.shouldLogThrottled(logMap, "k1", 25_000L, 30_000L));
        assertTrue(ActivityManagerHookPolicy.shouldLogThrottled(logMap, "k2", 25_000L, 30_000L));
        assertTrue(ActivityManagerHookPolicy.shouldLogThrottled(logMap, "k1", 40_000L, 30_000L));
    }
}
