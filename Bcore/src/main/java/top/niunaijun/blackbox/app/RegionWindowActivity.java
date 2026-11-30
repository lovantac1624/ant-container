package top.niunaijun.blackbox.app;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowManager;

import top.niunaijun.blackbox.utils.compat.TaskDescriptionCompat;

public final class RegionWindowActivity extends Activity {
    private static final String GAME = "region_window_game";
    private static final String REGION = "region_window_id";
    private static final String OPTIONS = "region_window_options";
    private static final int OPEN_GAME = 1;

    public static void launch(Context context, Intent game, int region, Bundle options) {
        Intent window = new Intent(context, RegionWindowActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
                .putExtra(GAME, game)
                .putExtra(REGION, region)
                .putExtra(OPTIONS, options);
        context.startActivity(window, options);
    }

    @Override
    protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
        if (savedState != null) return;
        Intent game = getIntent().getParcelableExtra(GAME);
        if (game == null) {
            finishAndRemoveTask();
            return;
        }
        int region = getIntent().getIntExtra(REGION, 0);
        setTaskDescription(new ActivityManager.TaskDescription(
                TaskDescriptionCompat.getTaskDescriptionLabel(region, "Ant Container")));
        Bundle options = getIntent().getBundleExtra(OPTIONS);
        startActivityForResult(game, OPEN_GAME, options);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == OPEN_GAME) finishAndRemoveTask();
    }
}
