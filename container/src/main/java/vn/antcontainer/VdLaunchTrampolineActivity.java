package vn.antcontainer;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * Điểm đáp chuyên dụng cho lệnh ADB trampoline mở vùng trên màn ảo
 * ({@code am start --display N ... --es vd_launch_token ...}).
 *
 * <p>Trước đây lệnh này nhắm vào {@code MainActivity}, nhưng MainActivity là
 * {@code singleTask}: trên Android 10, {@code am start --display N} không tạo
 * instance mới trên màn ảo mà kéo task sẵn có ở màn hình chính (display 0) lên
 * trước rồi giao intent qua onNewIntent. Hệ quả: bước mở shadow chạy từ
 * display 0, bị SafeActivityOptions từ chối quyền mở sang màn ảo, và activity
 * của game không bao giờ được tạo trong vùng (log A50 2026-12-01: trampoline
 * luôn báo hostDisplay=0, VDTouchBridge "Connection refused" cả phiên).
 *
 * <p>Activity này dùng {@code launchMode="standard"} với taskAffinity riêng
 * nên mỗi lệnh trampoline luôn tạo một instance mới ngay trên màn ảo đích;
 * từ đó mở shadow theo đúng thiết kế (cùng display, không cần quyềnข้าม
 * display). Nó chỉ dispatch rồi finish ngay, không hiển thị giao diện.
 */
public final class VdLaunchTrampolineActivity extends Activity {

    private boolean dispatched;

    @Override
    protected void onResume() {
        super.onResume();
        if (dispatched) {
            finish();
            return;
        }
        dispatched = true;
        Intent intent = getIntent();
        String token = intent != null
                ? intent.getStringExtra(ContainerApplication.EXTRA_VD_LAUNCH_TOKEN) : null;
        if (token == null
                || !ContainerApplication.dispatchPendingVirtualDisplayLaunch(this, token)) {
            LaunchDiagnostics.record("VD trampoline activity ignored invalid or expired token");
        }
        finish();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        dispatched = false;
    }
}
