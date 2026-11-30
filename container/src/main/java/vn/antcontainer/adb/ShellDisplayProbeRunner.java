package vn.antcontainer.adb;

import android.content.Context;

import vn.antcontainer.LaunchDiagnostics;

/**
 * Chạy {@link ShellDisplayProbe} qua {@link LocalAdbClient} (UID 2000) và tổng hợp
 * kết quả dễ đọc cho người dùng ngay trên thiết bị, đồng thời ghi vào {@link LaunchDiagnostics}.
 */
public final class ShellDisplayProbeRunner {

    public static final String MODE_QUICK = "quick";
    public static final String MODE_SLEEP = "sleep";

    public static final class ProbeReport {
        public final String summary;
        public final String rawOutput;

        public ProbeReport(String summary, String rawOutput) {
            this.summary = summary;
            this.rawOutput = rawOutput;
        }
    }

    private ShellDisplayProbeRunner() {}

    static String buildShellPermissionCommand() {
        return "dumpsys package com.android.shell | grep -E "
                + "'ADD_TRUSTED_DISPLAY|ADD_ALWAYS_UNLOCKED_DISPLAY|CREATE_VIRTUAL_DEVICE"
                + "|CAPTURE_VIDEO_OUTPUT|ACCESS_SURFACE_FLINGER|DEVICE_POWER'";
    }

    static String buildAppProcessCommand(String apkPath, String mode) {
        return buildAppProcessCommand(apkPath, null, mode);
    }

    static String buildAppProcessCommand(String apkPath, String helperExecPath, String mode) {
        String safeMode = MODE_SLEEP.equals(mode) ? MODE_SLEEP : MODE_QUICK;
        if (apkPath == null || apkPath.trim().isEmpty()) {
            return "";
        }
        String directCmd = "CLASSPATH=" + ShellVirtualDisplayProtocol.quoteSingleShellArg(apkPath.trim())
                + " app_process /system/bin "
                + ShellDisplayProbe.class.getName() + " " + safeMode + " 2>&1";
        return ShellVirtualDisplayProtocol.wrapCommandForShellUid(directCmd, helperExecPath);
    }

    public static ProbeReport run(Context context, String mode) {
        if (context == null) {
            return new ProbeReport("Lỗi: Context không hợp lệ.", "");
        }
        if (!LocalAdbClient.getInstance().isConnected()) {
            return new ProbeReport(
                    "Chưa kết nối ADB (UID 2000). Hãy kết nối ADB trước rồi chạy lại test.",
                    "");
        }

        String safeMode = MODE_SLEEP.equals(mode) ? MODE_SLEEP : MODE_QUICK;
        String permOut = LocalAdbClient.getInstance().executeShellForOutput(
                buildShellPermissionCommand(), 4_000L);

        String apkPath = context.getApplicationInfo() != null
                ? context.getApplicationInfo().sourceDir
                : null;
        if (apkPath == null || apkPath.trim().isEmpty()) {
            String pmOut = LocalAdbClient.getInstance().executeShellForOutput(
                    "pm path " + context.getPackageName(), 3_000L);
            apkPath = extractApkPathFromPmOutput(pmOut);
        }

        String helperExecPath = context.getApplicationInfo() != null
                ? ShellVirtualDisplayProtocol.resolveHelperExecPath(context.getApplicationInfo().nativeLibraryDir)
                : "";
        String appProcCmd = buildAppProcessCommand(apkPath, helperExecPath, safeMode);
        if (appProcCmd.isEmpty()) {
            return new ProbeReport("Không lấy được đường dẫn APK để chạy app_process.", permOut);
        }

        long timeoutMs = MODE_SLEEP.equals(safeMode) ? 14_800L : 12_000L;
        String probeOut = LocalAdbClient.getInstance().executeShellForOutput(appProcCmd, timeoutMs);

        String combinedRaw = "--- com.android.shell permissions ---\n"
                + (permOut.isEmpty() ? "<empty>" : permOut)
                + "\n\n--- ShellDisplayProbe (" + safeMode + ") ---\n"
                + (probeOut.isEmpty() ? "<empty>" : probeOut);

        String summary = summarizeReport(permOut, probeOut, safeMode);
        LaunchDiagnostics.record("ShellDisplayProbe(" + safeMode + "):\n" + summary + "\n" + combinedRaw);
        return new ProbeReport(summary, combinedRaw);
    }

    static String extractApkPathFromPmOutput(String pmOut) {
        if (pmOut == null || pmOut.trim().isEmpty()) {
            return null;
        }
        for (String line : pmOut.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("package:")) {
                String path = trimmed.substring("package:".length()).trim();
                if (!path.isEmpty()) {
                    return path;
                }
            }
        }
        return null;
    }

    static String summarizeReport(String permOut, String probeOut, String mode) {
        String safePerm = permOut != null ? permOut : "";
        String safeProbe = probeOut != null ? probeOut : "";

        boolean hasTrustedPerm = safePerm.contains("ADD_TRUSTED_DISPLAY")
                && !safePerm.contains("ADD_TRUSTED_DISPLAY: granted=false");
        boolean hasAlwaysUnlockedPerm = safePerm.contains("ADD_ALWAYS_UNLOCKED_DISPLAY")
                && !safePerm.contains("ADD_ALWAYS_UNLOCKED_DISPLAY: granted=false");

        boolean fullOwnGroupUnlockedOk =
                safeProbe.contains("VD_CREATE_OK combo=TRUSTED+OWN_GROUP+ALWAYS_UNLOCKED");
        boolean ownGroupOk =
                fullOwnGroupUnlockedOk || safeProbe.contains("VD_CREATE_OK combo=TRUSTED+OWN_GROUP");
        boolean scrcpyPowerOffOk =
                safeProbe.contains("POWER_MODE_OFF_CALLED=OK")
                        && safeProbe.contains("POWER_MODE_RESTORED=OK");

        StringBuilder sb = new StringBuilder();
        sb.append("1) Quyền com.android.shell:\n");
        sb.append("   • ADD_TRUSTED_DISPLAY: ").append(hasTrustedPerm ? "✅ CÓ" : "❌ KHÔNG").append('\n');
        sb.append("   • ADD_ALWAYS_UNLOCKED_DISPLAY: ").append(hasAlwaysUnlockedPerm ? "✅ CÓ" : "❌ KHÔNG").append('\n');

        sb.append("2) Tạo VirtualDisplay ở UID 2000:\n");
        if (fullOwnGroupUnlockedOk) {
            sb.append("   • ✅ THÀNH CÔNG đủ cờ TRUSTED + OWN_DISPLAY_GROUP + ALWAYS_UNLOCKED\n");
        } else if (ownGroupOk) {
            sb.append("   • ⚠ Chỉ mở được TRUSTED + OWN_DISPLAY_GROUP (thiếu ALWAYS_UNLOCKED)\n");
        } else if (safeProbe.contains("VD_CREATE_OK")) {
            sb.append("   • ❌ Chỉ tạo được VD thường (ROM chặn OWN_DISPLAY_GROUP / TRUSTED)\n");
        } else {
            sb.append("   • ❌ Không tạo được VD từ app_process (xem log chi tiết bên dưới)\n");
        }

        if (MODE_SLEEP.equals(mode)) {
            sb.append("3) Hành vi khi bấm nút nguồn tắt màn hình:\n");
            if (!safeProbe.contains("sawSleep=true")) {
                sb.append("   • ⚠ Chưa ghi nhận máy tắt màn hình trong 10 giây (hãy bấm nút nguồn ngay sau khi bấm test)\n");
            } else if (safeProbe.contains("vdOnDuringSleep=true") && safeProbe.contains("vdOffDuringSleep=false")) {
                sb.append("   • ✅ VD VẪN STATE_ON khi màn hình chính tắt — CÓ THỂ chạy Xếp Gạch khi tắt màn hình bằng kiến trúc app_process + ImageReader!\n");
            } else if (safeProbe.contains("vdOffDuringSleep=true")) {
                sb.append("   • ❌ ROM vẫn đưa VD về STATE_OFF khi bấm nút nguồn (chỉ dùng được kiểu tắt tấm nền scrcpy hoặc màn đen).\n");
            }
        } else {
            sb.append("3) Tắt tấm nền phần cứng kiểu scrcpy (setDisplayPowerMode OFF):\n");
            if (scrcpyPowerOffOk) {
                sb.append("   • ✅ THÀNH CÔNG (màn đã tắt 1,8s rồi tự bật lại — CÓ THỂ làm nút Tắt màn hình + ImageReader).\n");
            } else {
                sb.append("   • ❌ ROM chặn setDisplayPowerMode ở UID 2000 (nên dùng chế độ Màn hình đen treo máy).\n");
            }
        }

        return sb.toString().trim();
    }
}
