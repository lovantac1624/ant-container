package top.niunaijun.blackbox.core.system.am;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Binder;
import android.os.IBinder;

import top.niunaijun.blackbox.core.system.ProcessRecord;



public class ActivityRecord extends Binder {
    public TaskRecord task;
    public IBinder token;
    public IBinder resultTo;
    public ActivityInfo info;
    public ComponentName component;
    public Intent intent;
    public int userId;
    public boolean finished;
    public ProcessRecord processRecord;
    public int requestCode = -1;
    public String resultWho;
    public String callingPackage;

    public static ActivityRecord create(Intent intent, ActivityInfo info, IBinder resultTo, int userId) {
        return create(intent, info, resultTo, userId, -1, null, null);
    }

    public static ActivityRecord create(Intent intent, ActivityInfo info, IBinder resultTo, int userId,
                                        int requestCode, String resultWho, String callingPackage) {
        ActivityRecord record = new ActivityRecord();
        record.intent = intent;
        record.info = info;
        record.component = new ComponentName(info.packageName, info.name);
        record.resultTo = resultTo;
        record.userId = userId;
        record.requestCode = requestCode;
        record.resultWho = resultWho;
        record.callingPackage = callingPackage;
        return record;
    }


}
