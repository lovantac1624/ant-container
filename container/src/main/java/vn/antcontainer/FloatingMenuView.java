package vn.antcontainer;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

import vn.antcontainer.adb.AdbManagerDialog;
import vn.antcontainer.adb.LocalAdbClient;
import vn.antcontainer.databinding.FloatingMenuCardBinding;
import vn.antcontainer.databinding.FloatingMenuRegionPillBinding;
import vn.antcontainer.databinding.FloatingMenuRegionRowBinding;
import vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow;

/**
 * Xây dựng và làm mới giao diện menu overlay của FloatingBubbleManager bằng XML ViewBinding.
 */
final class FloatingMenuView {

    interface Host {
        int getRunningCount();
        List<FloatingBubbleManager.WindowEntry> getRunningWindowsSnapshot();
        boolean isStopping(int regionId);
        int getActiveRegion();
        List<Integer> getUnopenedRegions(Context context);
        String getRegionName(Context context, int regionId, String defaultTitle);
        void onOutsideDismissed(long downTime);
        void dismissMenu(Context context);
        void refreshMenuContent(Context context);
        void openTargetRegion(Context context, int regionId);
        void openFullscreenWithoutAdb(Context context, int regionId);
        void closeSingleWindow(Context context, FloatingBubbleManager.WindowEntry entry);
        void minimizeAllWindows(Context context);
        void closeAllWindows(Context context);
        void exitBubble(Context context);
        void ensureAdbStateListener(Context context);
        void onRegionRenamed(int regionId, String newTitle);
        void reorderRegions(Context context, List<Integer> orderedSectionIds, boolean runningSection);
    }

    private static final class CardState {
        final FloatingMenuCardBinding binding;
        final FloatingMenuDragReorderHelper dragHelper;
        boolean pendingRefresh;

        CardState(FloatingMenuCardBinding binding, FloatingMenuDragReorderHelper dragHelper) {
            this.binding = binding;
            this.dragHelper = dragHelper;
        }
    }

    private static final class MenuCardLayout extends LinearLayout {
        private final Host host;
        private final Context hostContext;
        private final int maxMenuHeight;
        private final long menuCreatedAt;
        private FloatingMenuDragReorderHelper dragHelper;

        MenuCardLayout(Context context, Host host, int maxMenuHeight, long menuCreatedAt) {
            super(context);
            this.host = host;
            this.hostContext = context;
            this.maxMenuHeight = maxMenuHeight;
            this.menuCreatedAt = menuCreatedAt;
        }

        void setDragHelper(FloatingMenuDragReorderHelper helper) {
            this.dragHelper = helper;
        }

        private boolean dispatchTouchEventToSuper(MotionEvent event) {
            return super.dispatchTouchEvent(event);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                // Ngăn chặn sự kiện ACTION_OUTSIDE gửi nhầm trong 300ms đầu khi menu vừa mở
                if (SystemClock.uptimeMillis() - menuCreatedAt < 300) {
                    return true;
                }
                if (dragHelper != null) {
                    dragHelper.cancel();
                }
                host.onOutsideDismissed(event.getDownTime());
                host.dismissMenu(hostContext);
                return true;
            }
            if (dragHelper != null && dragHelper.onDispatchTouchEvent(event, this::dispatchTouchEventToSuper)) {
                return true;
            }
            return super.dispatchTouchEvent(event);
        }

        private boolean closeKey(KeyEvent event) {
            if (event.getKeyCode() != KeyEvent.KEYCODE_BACK && event.getKeyCode() != KeyEvent.KEYCODE_ESCAPE) {
                return false;
            }
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                host.dismissMenu(hostContext);
            }
            return true;
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            return closeKey(event) || super.dispatchKeyEvent(event);
        }

        @Override
        public boolean dispatchKeyEventPreIme(KeyEvent event) {
            return closeKey(event) || super.dispatchKeyEventPreIme(event);
        }

        @Override
        protected void onDetachedFromWindow() {
            if (dragHelper != null) {
                dragHelper.cancel();
            }
            super.onDetachedFromWindow();
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int limit = maxMenuHeight;
            int available = View.MeasureSpec.getSize(heightSpec);
            if (View.MeasureSpec.getMode(heightSpec) != View.MeasureSpec.UNSPECIFIED) {
                limit = Math.min(limit, available);
            }
            super.onMeasure(widthSpec,
                    View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST));
        }
    }

    private FloatingMenuView() {}

    static View buildMenuCard(Context context, float density, Host host) {
        int spacing = Math.round(10 * density);
        final int maxMenuHeight = Math.round(WindowBoundsReceiver.screenBounds(context).height() * 0.86f);
        final long menuCreatedAt = SystemClock.uptimeMillis();
        MenuCardLayout card = new MenuCardLayout(context, host, maxMenuHeight, menuCreatedAt);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(spacing, spacing, spacing, spacing);
        card.setBackgroundResource(R.drawable.bg_menu_card);
        card.setElevation(16 * density);

        FloatingMenuCardBinding b = FloatingMenuCardBinding.inflate(LayoutInflater.from(context), card, true);
        final CardState[] stateRef = new CardState[1];
        FloatingMenuDragReorderHelper dragHelper = new FloatingMenuDragReorderHelper(
                b.regionScrollView,
                b.listContainer,
                density,
                new FloatingMenuDragReorderHelper.Callback() {
                    @Override
                    public void onSectionReordered(int section, List<Integer> orderedRegionIds) {
                        boolean runningSection = section == FloatingMenuDragReorderHelper.SECTION_RUNNING;
                        host.reorderRegions(context, orderedRegionIds, runningSection);
                    }

                    @Override
                    public void onLongPressAction(int regionId, View cell, int section) {
                        if (section != FloatingMenuDragReorderHelper.SECTION_UNOPENED) return;
                        String currentName = host.getRegionName(context, regionId, "ACC " + regionId);
                        FloatingSettingsDialog.showRegionQuickActions(
                                context,
                                regionId,
                                currentName,
                                () -> host.dismissMenu(context),
                                newName -> {
                                    host.onRegionRenamed(regionId, newName);
                                    if (card.isAttachedToWindow()) {
                                        host.refreshMenuContent(context.getApplicationContext());
                                    }
                                });
                    }

                    @Override
                    public void onDragEnded() {
                        CardState state = stateRef[0];
                        if (state != null && state.pendingRefresh) {
                            state.pendingRefresh = false;
                            if (card.isAttachedToWindow()) {
                                refresh(context, card, host);
                            }
                        }
                    }
                });
        CardState state = new CardState(b, dragHelper);
        stateRef[0] = state;
        card.setDragHelper(dragHelper);
        card.setTag(state);

        b.menuSummary.setText(host.getRunningCount() + " đang chạy");

        String selectedGame = context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE)
                .getString("game", "");
        b.btnChooseGame.setContentDescription(selectedGame.isEmpty()
                ? "Chọn game đã cài" : "Xem game đang chọn");
        b.btnChooseGame.setOnClickListener(v -> {
            if (selectedGame.isEmpty()) {
                host.dismissMenu(context);
                context.startActivity(MainActivity.chooseGameIntent(context));
            } else {
                Context dialogCtx = new android.view.ContextThemeWrapper(
                        OverlayDisplayContext.forDefaultDisplayDialog(context),
                        android.R.style.Theme_DeviceDefault_Dialog_Alert);
                AlertDialog dialog = new AlertDialog.Builder(dialogCtx)
                        .setTitle("Game đang chọn").setMessage(selectedGame)
                        .setPositiveButton("Đóng", null).create();
                if (dialog.getWindow() != null) {
                    dialog.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
                }
                dialog.show();
            }
        });

        b.btnXepGach.setOnClickListener(v -> {
            host.dismissMenu(context);
            if (com.xepgach.ScreenCaptureService.isActive()) {
                LaunchDiagnostics.record("FloatingMenu XepGach header: stop ScreenCaptureService");
                com.xepgach.XepGachLauncherActivity.toggleOrLaunch(context);
                return;
            }
            int activeRegion = host.getActiveRegion();
            if (activeRegion > 0 && VirtualDisplayOverlayWindow.isRunning(activeRegion)) {
                LaunchDiagnostics.record("FloatingMenu XepGach header -> VD region=" + activeRegion);
                VirtualDisplayOverlayWindow.toggleXepGach(activeRegion);
                return;
            }
            int firstVd = VirtualDisplayOverlayWindow.getFirstRunningRegion();
            if (firstVd > 0) {
                LaunchDiagnostics.record("FloatingMenu XepGach header -> first VD region=" + firstVd);
                VirtualDisplayOverlayWindow.toggleXepGach(firstVd);
                return;
            }
            Rect activeBounds = null;
            if (activeRegion > 0) {
                for (FloatingBubbleManager.WindowEntry win : host.getRunningWindowsSnapshot()) {
                    if (win.regionId == activeRegion) {
                        activeBounds = resolveFreeformBounds(context, win.taskId);
                        break;
                    }
                }
            }
            String regionTag = activeRegion > 0 ? ("region_" + activeRegion) : null;
            LaunchDiagnostics.record("FloatingMenu XepGach header -> MediaProjection launcher"
                    + (regionTag != null ? ("; target=" + regionTag) : "")
                    + (activeBounds != null ? ("; bounds=" + activeBounds.toShortString()) : ""));
            com.xepgach.XepGachLauncherActivity.toggleOrLaunch(context, regionTag, activeBounds);
        });

        b.btnAutoClick.setOnClickListener(v -> {
            host.dismissMenu(context);
            int activeRegion = host.getActiveRegion();
            if (activeRegion > 0 && VirtualDisplayOverlayWindow.isRunning(activeRegion)) {
                VirtualDisplayOverlayWindow.toggleAutoClick(activeRegion);
                return;
            }
            int firstVd = VirtualDisplayOverlayWindow.getFirstRunningRegion();
            if (firstVd > 0) {
                VirtualDisplayOverlayWindow.toggleAutoClick(firstVd);
                return;
            }
            if (activeRegion > 0 && host.getRunningCount() > 0) {
                try {
                    Intent intent = new Intent("vn.antcontainer.action.TOGGLE_REGION_AUTOCLICK");
                    intent.setPackage(context.getPackageName());
                    intent.putExtra("extra_region", activeRegion);
                    context.sendBroadcast(intent);
                    return;
                } catch (Throwable err) {
                    LaunchDiagnostics.record("Toggle region autoclick broadcast failed: " + err.getClass().getSimpleName());
                }
            }
            AutoClickManager.toggle(context);
        });

        b.btnAutoMate.setOnClickListener(v -> {
            host.dismissMenu(context);
            int activeRegion = host.getActiveRegion();
            if (activeRegion > 0) {
                // Tap toggles the on-screen machine's in-window Studio
                // (the full AutoMate Studio as a floating window inside
                // that machine, same as the 🤖 header tap). The Studio
                // exists ONLY inside a machine's window — the former
                // routes that launched a full-screen Studio activity on
                // the host display (no-region tap fallback and the
                // long-press below) were removed at the owner's request
                // (2026-12-05), so with no machine on screen this button
                // simply dismisses the menu.
                LaunchDiagnostics.record("FloatingMenu AutoMate header -> studio window VD region=" + activeRegion);
                VirtualDisplayOverlayWindow.toggleAutoMate(activeRegion);
            }
        });

        b.btnAutoTest.setOnClickListener(v -> {
            host.dismissMenu(context);
            int activeRegion = host.getActiveRegion();
            if (activeRegion > 0 && VirtualDisplayOverlayWindow.isRunning(activeRegion)) {
                LaunchDiagnostics.record("FloatingMenu Auto test (102,1) -> VD region=" + activeRegion);
                GuestAutoRouter.runDaily1021Async(context, activeRegion);
                return;
            }
            int firstVd = VirtualDisplayOverlayWindow.getFirstRunningRegion();
            if (firstVd > 0) {
                LaunchDiagnostics.record("FloatingMenu Auto test (102,1) -> first VD region=" + firstVd);
                GuestAutoRouter.runDaily1021Async(context, firstVd);
                return;
            }
            if (activeRegion > 0 && host.getRunningCount() > 0) {
                LaunchDiagnostics.record("FloatingMenu Auto test (102,1) -> region=" + activeRegion);
                GuestAutoRouter.runDaily1021Async(context, activeRegion);
                return;
            }
            LaunchDiagnostics.record("FloatingMenu Auto test (102,1): no running region");
            GuestAutoRouter.runDaily1021Async(context, -1);
        });

        // Giu nut "Auto": xem trang thai hook/Lua TRUOC khi bam Auto (khong
        // gui lenh game) — Toast dong ngan + ghi controller.log. Menu giu
        // nguyen de bam Auto ngay sau khi xem xong.
        b.btnAutoTest.setOnLongClickListener(v -> {
            int activeRegion = host.getActiveRegion();
            int region = -1;
            if (activeRegion > 0 && VirtualDisplayOverlayWindow.isRunning(activeRegion)) {
                region = activeRegion;
            } else {
                region = VirtualDisplayOverlayWindow.getFirstRunningRegion();
            }
            if (region <= 0 && activeRegion > 0 && host.getRunningCount() > 0) {
                region = activeRegion;
            }
            LaunchDiagnostics.record("FloatingMenu Auto status (giữ nút Auto) -> region=" + region);
            GuestAutoRouter.showStatusAsync(context, region);
            return true;
        });

        styleKeepAliveButton(b.btnKeepAlive, AntKeepAliveService.isKeepAliveEnabled(context));
        b.btnKeepAlive.setOnClickListener(v -> {
            boolean next = !AntKeepAliveService.isKeepAliveEnabled(context);
            AntKeepAliveService.setKeepAliveEnabled(context, next);
            AntKeepAliveService.syncState(context, host.getRunningCount());
            if (card.isAttachedToWindow()) {
                host.refreshMenuContent(context.getApplicationContext());
            }
        });

        styleAdbButton(b.btnAdb, LocalAdbClient.getInstance().isConnected());
        b.btnAdb.setOnClickListener(v -> {
            host.dismissMenu(context);
            if (Settings.canDrawOverlays(context)) {
                AdbManagerDialog.show(context.getApplicationContext());
            } else {
                context.startActivity(MainActivity.adbIntent(context));
            }
        });
        host.ensureAdbStateListener(context);

        b.btnDiagnostics.setOnClickListener(v -> {
            host.dismissMenu(context);
            if (Settings.canDrawOverlays(context)) {
                DiagnosticsDialog.show(context.getApplicationContext());
            } else {
                context.startActivity(MainActivity.diagnosticsIntent(context));
            }
        });
        b.btnSettings.setOnClickListener(v -> FloatingSettingsDialog.show(
                context,
                host.getRunningCount(),
                () -> host.dismissMenu(context),
                () -> {
                    if (card.isAttachedToWindow()) {
                        host.refreshMenuContent(context.getApplicationContext());
                    }
                }));
        b.btnCloseMenu.setOnClickListener(v -> host.dismissMenu(context));

        populateWindowItems(context, b.listContainer, density, host);

        b.btnHideAll.setOnClickListener(v -> {
            host.minimizeAllWindows(context);
            host.dismissMenu(context);
        });
        b.btnStopAll.setOnClickListener(v -> {
            host.closeAllWindows(context);
            host.dismissMenu(context);
        });
        boolean hasRunning = host.getRunningCount() > 0;
        b.btnHideAll.setEnabled(hasRunning);
        b.btnStopAll.setEnabled(hasRunning);
        b.btnHideAll.setAlpha(hasRunning ? 1f : 0.4f);
        b.btnStopAll.setAlpha(hasRunning ? 1f : 0.4f);

        b.btnExitBubble.setOnClickListener(v -> host.exitBubble(context));
        return card;
    }

    static void refresh(Context context, View card, Host host) {
        if (card == null || context == null) return;
        if (!(card.getTag() instanceof CardState)) return;
        CardState state = (CardState) card.getTag();
        if (state.dragHelper.isDragging()) {
            state.pendingRefresh = true;
            return;
        }
        state.dragHelper.cancel();
        FloatingMenuCardBinding b = state.binding;
        float density = context.getResources().getDisplayMetrics().density;
        int runningCount = host.getRunningCount();

        b.menuSummary.setText(runningCount + " đang chạy");
        styleKeepAliveButton(b.btnKeepAlive, AntKeepAliveService.isKeepAliveEnabled(context));
        styleAdbButton(b.btnAdb, LocalAdbClient.getInstance().isConnected());

        for (View action : new View[]{b.btnHideAll, b.btnStopAll}) {
            action.setEnabled(runningCount > 0);
            action.setAlpha(runningCount == 0 ? 0.4f : 1f);
        }

        b.listContainer.removeAllViews();
        populateWindowItems(context, b.listContainer, density, host);
    }

    private static void styleKeepAliveButton(TextView btn, boolean enabled) {
        if (enabled) {
            btn.setLayerType(View.LAYER_TYPE_NONE, null);
            btn.setTextColor(Color.parseColor("#FACC15"));
            btn.setAlpha(1.0f);
        } else {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(0f);
            Paint p = new Paint();
            p.setColorFilter(new ColorMatrixColorFilter(cm));
            btn.setLayerType(View.LAYER_TYPE_HARDWARE, p);
            btn.setTextColor(Color.parseColor("#94A3B8"));
            btn.setAlpha(0.65f);
        }
    }

    private static void styleAdbButton(TextView btn, boolean connected) {
        btn.setTextColor(Color.parseColor(connected ? "#FACC15" : "#64748B"));
    }

    private static void populateWindowItems(Context context, LinearLayout listContainer, float density, Host host) {
        List<Integer> unopened = host.getUnopenedRegions(context);
        List<FloatingBubbleManager.WindowEntry> running = host.getRunningWindowsSnapshot();
        boolean runningReorderable = running.size() >= 2;
        int gridGap = Math.round(6 * density);

        TextView runningHeader = new TextView(context);
        runningHeader.setText("ĐANG CHẠY (" + running.size() + ")"
                + (runningReorderable ? " · Giữ để sắp xếp" : ""));
        runningHeader.setTextColor(Color.parseColor("#94A3B8"));
        runningHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        runningHeader.setTypeface(Typeface.DEFAULT_BOLD);
        runningHeader.setPadding(Math.round(4 * density), Math.round(4 * density), 0, Math.round(6 * density));
        listContainer.addView(runningHeader);
        if (running.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText("Chưa có vùng đang chạy");
            empty.setTextColor(Color.parseColor("#64748B"));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            empty.setPadding(Math.round(4 * density), 0, 0, Math.round(8 * density));
            listContainer.addView(empty);
        } else {
            RegionGridLayout runningGrid = new RegionGridLayout(context, 2, gridGap, gridGap);
            for (FloatingBubbleManager.WindowEntry entry : running) {
                runningGrid.addView(buildWindowItemRow(context, entry, density, host, runningReorderable));
            }
            LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            gridLp.bottomMargin = Math.round(6 * density);
            listContainer.addView(runningGrid, gridLp);
        }

        LinearLayout section = new LinearLayout(context);
        section.setGravity(Gravity.CENTER_VERTICAL);
        section.setPadding(0, Math.round(2 * density), 0, Math.round(5 * density));
        TextView unopenedHeader = new TextView(context);
        boolean windowedMode = FloatingSettingsDialog.isUnopenedWindowedMode(context);
        unopenedHeader.setText(FloatingSettingsDialog.formatUnopenedSectionHeader(unopened.size(), windowedMode));
        unopenedHeader.setTextColor(Color.parseColor("#94A3B8"));
        unopenedHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        unopenedHeader.setTypeface(Typeface.DEFAULT_BOLD);
        unopenedHeader.setPadding(Math.round(4 * density), 0, 0, 0);
        section.addView(unopenedHeader, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView add = createSmallButton(context, "+ Thêm", Color.parseColor("#14263D"), density,
                () -> MainActivity.createRegionFromBubble(context));
        add.setTextColor(Color.parseColor("#60A5FA"));
        add.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        add.setPadding(Math.round(8 * density), Math.round(3 * density),
                Math.round(8 * density), Math.round(3 * density));
        add.setContentDescription("Tạo vùng mới và chuẩn bị dịch vụ");
        section.addView(add, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Math.round(24 * density)));
        listContainer.addView(section);
        if (!unopened.isEmpty()) {
            DisplayMetrics dm = context.getResources().getDisplayMetrics();
            int cardWidthPx = Math.min(dm.widthPixels - Math.round(24 * density), Math.round(480 * density));
            int innerWidthDp = Math.round((cardWidthPx - Math.round(20 * density)) / density);
            int unopenedCols = RegionGridLayout.computeUnopenedColumns(innerWidthDp);
            int pillGap = Math.round(5 * density);
            RegionGridLayout unopenedGrid = new RegionGridLayout(context, unopenedCols, pillGap, pillGap);
            for (int region : unopened) {
                unopenedGrid.addView(buildUnopenedPill(context, region, host));
            }
            listContainer.addView(unopenedGrid, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private static void attachEditableRegionName(Context context, FloatingMenuRegionRowBinding rb,
                                                 int regionId, String displayName, float density, Host host) {
        TextView label = rb.tvRegionTitle;
        label.setText(displayName + " \u270E");
        label.setContentDescription("Đổi tên " + displayName);
        label.setOnClickListener(view ->
                openInlineRenameEditor(context, rb, regionId, displayName, density, host, false));
    }

    private static void openInlineRenameEditor(Context context, FloatingMenuRegionRowBinding rb,
                                               int regionId, String displayName, float density,
                                               Host host, boolean disableRootClickWhileEditing) {
        TextView label = rb.tvRegionTitle;
        if (label.getParent() != rb.infoColumn) return;
        if (disableRootClickWhileEditing) {
            rb.getRoot().setClickable(false);
        }
        LinearLayout editor = new LinearLayout(context);
        editor.setGravity(Gravity.CENTER_VERTICAL);
        EditText name = new EditText(context);
        name.setSingleLine(true);
        name.setText(displayName);
        name.setTextColor(Color.WHITE);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        name.setPadding(0, 0, 0, 0);
        name.setImeOptions(EditorInfo.IME_ACTION_DONE);
        editor.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView save = new TextView(context);
        save.setText("\u2713");
        save.setTextColor(Color.parseColor("#34D399"));
        save.setGravity(Gravity.CENTER);
        save.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        save.setContentDescription("Lưu tên");
        int size = Math.round(22 * density);
        editor.addView(save, new LinearLayout.LayoutParams(size, size));

        TextView cancel = new TextView(context);
        cancel.setText("✕");
        cancel.setTextColor(Color.parseColor("#94A3B8"));
        cancel.setGravity(Gravity.CENTER);
        cancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        cancel.setContentDescription("Hủy đổi tên");
        editor.addView(cancel, new LinearLayout.LayoutParams(size, size));

        InputMethodManager keyboard = context.getSystemService(InputMethodManager.class);
        Runnable commit = () -> {
            String value = name.getText().toString().trim();
            if (!MainActivity.renameRegion(context, regionId, value)) {
                name.setError("Nhập tên hợp lệ.");
                return;
            }
            if (keyboard != null) keyboard.hideSoftInputFromWindow(name.getWindowToken(), 0);
            host.onRegionRenamed(regionId, value);
            host.refreshMenuContent(context);
        };
        cancel.setOnClickListener(button -> {
            if (keyboard != null) keyboard.hideSoftInputFromWindow(name.getWindowToken(), 0);
            rb.infoColumn.removeView(editor);
            rb.infoColumn.addView(label, 0);
            if (disableRootClickWhileEditing) {
                rb.getRoot().setClickable(true);
            }
        });
        save.setOnClickListener(button -> commit.run());
        name.setOnEditorActionListener((input, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            commit.run();
            return true;
        });
        rb.infoColumn.removeView(label);
        rb.infoColumn.addView(editor, 0, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        name.requestFocus();
        name.selectAll();
        if (keyboard != null) name.post(() -> keyboard.showSoftInput(name, InputMethodManager.SHOW_IMPLICIT));
    }

    private static TextView primaryGridButton(Context context, LinearLayout actions, String text,
                                              String description, int color, float weight,
                                              boolean isLast, float density, Runnable click) {
        TextView button = createSmallButton(context, text, color, density, click);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        button.setPadding(Math.round(4 * density), Math.round(2 * density),
                Math.round(4 * density), Math.round(2 * density));
        button.setContentDescription(description);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            button.setTooltipText(description);
        }
        int btnHeight = Math.round(26 * density);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, btnHeight, weight);
        if (!isLast) {
            lp.setMarginEnd(Math.round(4 * density));
        }
        actions.addView(button, lp);
        return button;
    }

    private static TextView secondaryGridButton(Context context, LinearLayout row, String text,
                                                String description, int color,
                                                boolean isLast, float density, Runnable click) {
        TextView button = createSmallButton(context, text, color, density, click);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        button.setPadding(Math.round(5 * density), 0, Math.round(5 * density), 0);
        button.setContentDescription(description);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            button.setTooltipText(description);
        }
        int btnHeight = Math.round(22 * density);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, btnHeight);
        if (!isLast) {
            lp.setMarginEnd(Math.round(3 * density));
        }
        row.addView(button, lp);
        return button;
    }

    private static void launchUnopenedRegion(Context context, int regionId, Host host) {
        if (FloatingSettingsDialog.isUnopenedWindowedMode(context)) {
            host.dismissMenu(context);
            if (!LocalAdbClient.getInstance().isConnected()) {
                host.openFullscreenWithoutAdb(context, regionId);
                return;
            }
            String pkg = RegionGame.get(
                    context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE), regionId);
            VirtualDisplayOverlayWindow.show(context, regionId, pkg);
        } else {
            host.openTargetRegion(context, regionId);
        }
    }

    private static LinearLayout buildUnopenedPill(Context context, int regionId, Host host) {
        FloatingMenuRegionPillBinding pb = FloatingMenuRegionPillBinding.inflate(LayoutInflater.from(context));
        pb.getRoot().setBackgroundResource(R.drawable.bg_menu_row_idle);
        FloatingMenuDragReorderHelper.bindRow(
                pb.getRoot(),
                regionId,
                FloatingMenuDragReorderHelper.SECTION_UNOPENED,
                R.drawable.bg_menu_row_idle,
                R.drawable.bg_menu_pill_dragging);
        String name = host.getRegionName(context, regionId, "ACC " + regionId);
        pb.tvPillTitle.setText(name);
        pb.getRoot().setContentDescription("Mở " + name);
        pb.getRoot().setOnClickListener(v -> launchUnopenedRegion(context, regionId, host));
        return pb.getRoot();
    }

    private static LinearLayout buildWindowItemRow(Context context, FloatingBubbleManager.WindowEntry entry,
                                                   float density, Host host, boolean reorderable) {
        FloatingMenuRegionRowBinding rb = FloatingMenuRegionRowBinding.inflate(LayoutInflater.from(context));
        rb.getRoot().setBackgroundResource(R.drawable.bg_menu_row_running);
        rb.tvDragHandle.setVisibility(reorderable ? View.VISIBLE : View.GONE);
        FloatingMenuDragReorderHelper.bindRow(
                rb.getRoot(),
                entry.regionId,
                FloatingMenuDragReorderHelper.SECTION_RUNNING,
                R.drawable.bg_menu_row_running,
                R.drawable.bg_menu_row_dragging);
        entry.title = host.getRegionName(context, entry.regionId, entry.title);
        boolean stopping = host.isStopping(entry.regionId);
        attachEditableRegionName(context, rb, entry.regionId, entry.title, density, host);
        rb.tvRegionStatus.setText(stopping ? "Đang tắt…" : entry.isMinimized ? "Đã ẩn" : "● Chạy");
        rb.tvRegionStatus.setTextColor(Color.parseColor(stopping || entry.isMinimized ? "#E3B76B" : "#54D6AC"));

        TextView autoBtn = secondaryGridButton(context, rb.secondaryActionsRow, "🎯", "Auto-Click cho vùng này",
                Color.parseColor("#1B3147"), false, density, () -> {
                    host.dismissMenu(context);
                    if (VirtualDisplayOverlayWindow.isRunning(entry.regionId)) {
                        VirtualDisplayOverlayWindow.toggleAutoClick(entry.regionId);
                    } else if (!LocalAdbClient.getInstance().isConnected()) {
                        try {
                            Intent intent = new Intent("vn.antcontainer.action.TOGGLE_REGION_AUTOCLICK");
                            intent.setPackage(context.getPackageName());
                            intent.putExtra("extra_region", entry.regionId);
                            context.sendBroadcast(intent);
                        } catch (Throwable err) {
                            LaunchDiagnostics.record("Toggle autoclick broadcast failed: " + err.getClass().getSimpleName());
                        }
                    } else {
                        String pkg = entry.packageName != null && !entry.packageName.isEmpty()
                                ? entry.packageName
                                : RegionGame.get(context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE), entry.regionId);
                        VirtualDisplayOverlayWindow.show(context, entry.regionId, pkg, false);
                        VirtualDisplayOverlayWindow.toggleAutoClick(entry.regionId);
                    }
                });
        TextView xepGachBtn = secondaryGridButton(context, rb.secondaryActionsRow, "🧩", "Xếp Gạch cho vùng này",
                Color.parseColor("#1B3B36"), false, density, () -> {
                    host.dismissMenu(context);
                    if (VirtualDisplayOverlayWindow.isRunning(entry.regionId)) {
                        LaunchDiagnostics.record("FloatingMenu region XepGach -> VD region=" + entry.regionId);
                        VirtualDisplayOverlayWindow.toggleXepGach(entry.regionId);
                    } else if (LocalAdbClient.getInstance().isConnected()) {
                        LaunchDiagnostics.record("FloatingMenu region XepGach -> show+toggle VD region=" + entry.regionId);
                        String pkg = entry.packageName != null && !entry.packageName.isEmpty()
                                ? entry.packageName
                                : RegionGame.get(context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE), entry.regionId);
                        VirtualDisplayOverlayWindow.show(context, entry.regionId, pkg, false);
                        VirtualDisplayOverlayWindow.toggleXepGach(entry.regionId);
                    } else {
                        Rect bounds = resolveFreeformBounds(context, entry.taskId);
                        LaunchDiagnostics.record("FloatingMenu region XepGach -> MediaProjection region="
                                + entry.regionId + (bounds != null ? ("; bounds=" + bounds.toShortString()) : ""));
                        com.xepgach.XepGachLauncherActivity.toggleOrLaunch(
                                context,
                                "region_" + entry.regionId,
                                bounds);
                    }
                });
        TextView stop = secondaryGridButton(context, rb.secondaryActionsRow, "Tắt", "Tắt vùng",
                Color.parseColor("#392632"), true, density, () -> host.closeSingleWindow(context, entry));
        stop.setTextColor(Color.parseColor("#FFA6B5"));

        TextView open = primaryGridButton(context, rb.actionsRow, "Mở",
                "Mở toàn màn hình thật (120Hz không trễ)",
                Color.parseColor("#3578F6"), 1f, false, density, () -> {
                    host.dismissMenu(context);
                    if (VirtualDisplayOverlayWindow.isRunning(entry.regionId)) {
                        VirtualDisplayOverlayWindow win = VirtualDisplayOverlayWindow.get(entry.regionId);
                        if (win != null) {
                            if (win.isMinimized()) win.doRestore();
                            if (!win.isMaximized()) win.toggleMaximize();
                            win.bringToFront();
                        }
                    } else if (vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(entry.regionId)) {
                        vn.antcontainer.virtualdisplay.RegionFullscreenActivity.bringToFront(context, entry.regionId);
                    } else {
                        host.openTargetRegion(context, entry.regionId);
                    }
                });
        TextView window = primaryGridButton(context, rb.actionsRow, "Cửa sổ",
                "Mở / Thu về cửa sổ nổi",
                Color.parseColor("#263B57"), 1.25f, true, density, () -> {
                    host.dismissMenu(context);
                    if (VirtualDisplayOverlayWindow.isRunning(entry.regionId)) {
                        VirtualDisplayOverlayWindow win = VirtualDisplayOverlayWindow.get(entry.regionId);
                        if (win != null) {
                            if (win.isMinimized()) win.doRestore();
                            if (win.isMaximized()) win.toggleMaximize();
                            win.bringToFront();
                        }
                    } else if (vn.antcontainer.virtualdisplay.RegionFullscreenActivity.isRunning(entry.regionId)) {
                        vn.antcontainer.virtualdisplay.RegionFullscreenActivity.switchToWindowed(entry.regionId);
                    } else if (!LocalAdbClient.getInstance().isConnected()) {
                        host.openFullscreenWithoutAdb(context, entry.regionId);
                    } else {
                        String pkg = entry.packageName != null && !entry.packageName.isEmpty()
                                ? entry.packageName
                                : RegionGame.get(context.getSharedPreferences("regions_v1", Context.MODE_PRIVATE), entry.regionId);
                        VirtualDisplayOverlayWindow.show(context, entry.regionId, pkg, false);
                    }
                });
        for (View button : new View[]{open, window, autoBtn, xepGachBtn, stop}) {
            button.setEnabled(!stopping);
            button.setAlpha(stopping ? 0.45f : 1f);
        }
        return rb.getRoot();
    }

    private static Rect resolveFreeformBounds(Context context, int taskId) {
        if (taskId <= 0) {
            return null;
        }
        Rect taskRect = WindowBoundsReceiver.taskBounds(context, taskId);
        if (taskRect == null || taskRect.isEmpty()) {
            return null;
        }
        Rect screen = WindowBoundsReceiver.screenBounds(context);
        if (screen != null && taskRect.width() >= screen.width() && taskRect.height() >= screen.height()) {
            return null;
        }
        return taskRect;
    }

    private static TextView createSmallButton(Context context, String text, int color, float density, Runnable action) {
        TextView btn = new TextView(context);
        btn.setText(text);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(Math.round(7 * density), Math.round(3 * density), Math.round(7 * density), Math.round(3 * density));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(6 * density);
        btn.setSingleLine(true);
        btn.setBackground(bg);
        btn.setOnClickListener(v -> action.run());
        return btn;
    }
}
