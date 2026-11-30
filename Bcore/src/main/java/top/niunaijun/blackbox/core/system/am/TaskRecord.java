package top.niunaijun.blackbox.core.system.am;

import android.content.Intent;
import top.niunaijun.blackbox.utils.Slog;

import java.util.LinkedList;
import java.util.List;


public class TaskRecord {
    public int id;
    public int userId;
    public String taskAffinity;
    public Intent rootIntent;
    public final List<ActivityRecord> activities = new LinkedList<>();

    public TaskRecord(int id, int userId, String taskAffinity) {
        this.id = id;
        this.userId = userId;
        this.taskAffinity = taskAffinity;
    }

    public boolean needNewTask() {
        for (ActivityRecord activity : activities) {
            if (!activity.finished) {
                if (activity.processRecord != null && activity.processRecord.bActivityThread != null) {
                    try {
                        if (activity.processRecord.bActivityThread.asBinder().isBinderAlive()
                                && activity.processRecord.bActivityThread.asBinder().pingBinder()) {
                            return false;
                        }
                    } catch (Throwable error) {
                        Slog.d("TaskRecord", "Intent filterEquals threw during task lookup: " + error.getMessage());
                    }
                }
                activity.finished = true;
            }
        }
        return true;
    }

    public void addTopActivity(ActivityRecord record) {
        activities.add(record);
    }

    public void removeActivity(ActivityRecord record) {
        activities.remove(record);
    }

    public ActivityRecord getTopActivityRecord() {
        for (int i = activities.size() - 1; i >= 0; i--) {
            ActivityRecord activityRecord = activities.get(i);
            if (!activityRecord.finished) {
                if (activityRecord.processRecord != null && activityRecord.processRecord.bActivityThread != null) {
                    try {
                        if (activityRecord.processRecord.bActivityThread.asBinder().isBinderAlive()
                                && activityRecord.processRecord.bActivityThread.asBinder().pingBinder()) {
                            return activityRecord;
                        }
                    } catch (Throwable error) {
                        Slog.d("TaskRecord", "Intent filterEquals threw during record lookup: " + error.getMessage());
                    }
                }
                activityRecord.finished = true;
            }
        }
        return null;
    }
}
