package top.niunaijun.blackbox.proxy.record;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import java.util.Set;

import top.niunaijun.blackbox.fake.service.ActivityManagerHookPolicy;


public class ProxyBroadcastRecord {
    public static final String ACTION_EXPLICIT_BROADCAST = ActivityManagerHookPolicy.ACTION_EXPLICIT_BROADCAST;
    private static final String KEY_TARGET = "_B_|_target_";
    private static final String KEY_USER_ID = "_B_|_user_id_";

    public Intent mIntent;
    public int mUserId;

    public ProxyBroadcastRecord(Intent intent, int userId) {
        mIntent = intent;
        mUserId = userId;
    }

    public static void copyFilterMetadata(Intent original, Intent shadow) {
        if (original == null || shadow == null) {
            return;
        }
        boolean hasExplicitComponent = original.getComponent() != null;
        String shadowAction = ActivityManagerHookPolicy.resolveBroadcastShadowAction(
                original.getAction(), hasExplicitComponent);
        shadow.setAction(shadowAction);
        if (!hasExplicitComponent) {
            Uri data = original.getData();
            String type = original.getType();
            if (data != null || type != null) {
                shadow.setDataAndType(data, type);
            }
            Set<String> categories = original.getCategories();
            if (categories != null) {
                for (String category : categories) {
                    if (category != null) {
                        shadow.addCategory(category);
                    }
                }
            }
        }
    }

    public static void saveStub(Intent shadow, Intent target, int userId) {
        shadow.putExtra(KEY_TARGET, target);
        shadow.putExtra(KEY_USER_ID, userId);
    }

    public static ProxyBroadcastRecord create(Intent intent) {
        if (intent == null) {
            return new ProxyBroadcastRecord(null, 0);
        }
        Intent target = intent.getParcelableExtra(KEY_TARGET);
        int userId = intent.getIntExtra(KEY_USER_ID, 0);
        if (target != null) {
            mergeFillInExtras(intent, target);
        }
        return new ProxyBroadcastRecord(target, userId);
    }

    private static void mergeFillInExtras(Intent outerShadow, Intent target) {
        Bundle outerExtras = outerShadow.getExtras();
        if (outerExtras == null || outerExtras.size() <= 2) {
            return;
        }
        Bundle fillIn = null;
        for (String key : outerExtras.keySet()) {
            if (!ActivityManagerHookPolicy.shouldMergeFillInExtraKey(key)) {
                continue;
            }
            if (fillIn == null) {
                fillIn = new Bundle(outerExtras);
                fillIn.remove(KEY_TARGET);
                fillIn.remove(KEY_USER_ID);
                for (String existingKey : new java.util.ArrayList<>(fillIn.keySet())) {
                    if (!ActivityManagerHookPolicy.shouldMergeFillInExtraKey(existingKey)) {
                        fillIn.remove(existingKey);
                    }
                }
            }
            break;
        }
        if (fillIn != null && !fillIn.isEmpty()) {
            target.putExtras(fillIn);
        }
    }

    @Override
    public String toString() {
        return "ProxyBroadcastRecord{" +
                "mIntent=" + mIntent +
                ", mUserId=" + mUserId +
                '}';
    }
}
