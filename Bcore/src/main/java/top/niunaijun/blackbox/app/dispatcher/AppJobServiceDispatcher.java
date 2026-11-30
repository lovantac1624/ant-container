package top.niunaijun.blackbox.app.dispatcher;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.res.Configuration;

import java.util.HashMap;
import java.util.Map;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.entity.JobRecord;


public class AppJobServiceDispatcher {
    private static final AppJobServiceDispatcher sServiceDispatcher = new AppJobServiceDispatcher();
    private final Map<Integer, JobRecord> mJobRecords = new HashMap<>();

    public static AppJobServiceDispatcher get() {
        return sServiceDispatcher;
    }

    public boolean onStartJob(JobParameters params) {
        if (params == null) {
            return false;
        }
        try {
            JobService jobService = getJobService(params.getJobId());
            if (jobService == null) {
                top.niunaijun.blackbox.utils.Slog.w("AppJobServiceDispatcher",
                        "No JobService found for jobId=" + params.getJobId()
                                + "; process=" + BlackBoxCore.getAppProcessName());
                return false;
            }
            if (top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat.applies(
                    BlackBoxCore.getHostPkg(), BActivityThread.getAppPackageName())) {
                BActivityThread.reportBindDiagnostic("Google job started: service="
                        + jobService.getClass().getName() + "; jobId=" + params.getJobId());
            }
            return jobService.onStartJob(params);
        } catch (Throwable e) {
            if (top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat.applies(
                    BlackBoxCore.getHostPkg(), BActivityThread.getAppPackageName())) {
                BActivityThread.reportBindDiagnostic("Google job start failed: jobId="
                        + params.getJobId() + "; "
                        + top.niunaijun.blackbox.utils.compat.SafeFailureTrace.format(e));
            }
            e.printStackTrace();
        }
        return false;
    }

    public boolean onStopJob(JobParameters params) {
        JobService jobService = getJobService(params.getJobId());
        if (jobService == null)
            return false;
        boolean b = jobService.onStopJob(params);
        jobService.onDestroy();
        synchronized (mJobRecords) {
            mJobRecords.remove(params.getJobId());
        }
        return b;
    }

    public void onConfigurationChanged(Configuration newConfig) {
        for (JobRecord jobRecord : mJobRecords.values()) {
            if (jobRecord.mJobService != null) {
                jobRecord.mJobService.onConfigurationChanged(newConfig);
            }
        }
    }

    public void onDestroy() {





    }

    public void onLowMemory() {
        for (JobRecord jobRecord : mJobRecords.values()) {
            if (jobRecord.mJobService != null) {
                jobRecord.mJobService.onLowMemory();
            }
        }
    }

    public void onTrimMemory(int level) {
        for (JobRecord jobRecord : mJobRecords.values()) {
            if (jobRecord.mJobService != null) {
                jobRecord.mJobService.onTrimMemory(level);
            }
        }
    }

    JobService getJobService(int jobId) {
        synchronized (mJobRecords) {
            JobRecord jobRecord = mJobRecords.get(jobId);
            if (jobRecord != null && jobRecord.mJobService != null) {
                return jobRecord.mJobService;
            }
            try {
                String processName = BlackBoxCore.getAppProcessName();
                JobRecord record = BlackBoxCore.getBJobManager().queryJobRecord(processName, jobId);
                if (record == null || record.mServiceInfo == null) {
                    return null;
                }
                record.mJobService = BlackBoxCore.currentActivityThread().createJobService(record.mServiceInfo);
                if (record.mJobService == null)
                    return null;
                mJobRecords.put(jobId, record);
                return record.mJobService;
            } catch (Throwable t) {
                t.printStackTrace();
            }
            return null;
        }
    }
}
