package vn.antcontainer;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class AutoClickConfigStoreTest {

    private InMemoryPrefsContext context;

    @Before
    public void setUp() {
        context = new InMemoryPrefsContext();
    }

    @Test
    public void saveAndLoadRoundTripPreservesConfigAndTargets() {
        List<AutoClickConfigStore.TargetEntry> targets = Arrays.asList(
                new AutoClickConfigStore.TargetEntry(0.25f, 0.75f, 150),
                new AutoClickConfigStore.TargetEntry(0.8f, 0.2f, 500)
        );
        AutoClickConfigStore.saveConfig(context,
                new AutoClickConfigStore.Config("Farm Boss", 1, 600, 15, 250, targets));

        List<AutoClickConfigStore.Config> loaded = AutoClickConfigStore.loadAll(context);
        assertEquals(1, loaded.size());

        AutoClickConfigStore.Config cfg = loaded.get(0);
        assertEquals("Farm Boss", cfg.name);
        assertEquals(1, cfg.stopMode);
        assertEquals(600, cfg.timerSeconds);
        assertEquals(15, cfg.targetCycles);
        assertEquals(250, cfg.defaultIntervalMs);
        assertEquals(2, cfg.targets.size());
        assertEquals(0.25f, cfg.targets.get(0).rx, 1e-4f);
        assertEquals(0.75f, cfg.targets.get(0).ry, 1e-4f);
        assertEquals(150, cfg.targets.get(0).intervalMs);
        assertEquals(0.8f, cfg.targets.get(1).rx, 1e-4f);
        assertEquals(500, cfg.targets.get(1).intervalMs);
    }

    @Test
    public void loadClampsIntervalBelowMinimumTenMs() {
        AutoClickConfigStore.saveConfig(context, new AutoClickConfigStore.Config(
                "Fast",
                0,
                300,
                10,
                200,
                Collections.singletonList(new AutoClickConfigStore.TargetEntry(0.5f, 0.5f, 2))
        ));

        List<AutoClickConfigStore.Config> loaded = AutoClickConfigStore.loadAll(context);
        assertEquals(1, loaded.size());
        assertEquals(10, loaded.get(0).targets.get(0).intervalMs);
    }

    @Test
    public void saveOverwritesCaseInsensitivelyAndMovesUpdatedToTop() {
        AutoClickConfigStore.saveConfig(context,
                new AutoClickConfigStore.Config("Alpha", 0, 100, 5, 200, Collections.emptyList()));
        AutoClickConfigStore.saveConfig(context,
                new AutoClickConfigStore.Config("Beta", 0, 100, 5, 200, Collections.emptyList()));
        AutoClickConfigStore.saveConfig(context,
                new AutoClickConfigStore.Config("  alpha  ", 2, 120, 42, 300, Collections.emptyList()));

        List<AutoClickConfigStore.Config> loaded = AutoClickConfigStore.loadAll(context);
        assertEquals(2, loaded.size());
        assertEquals("alpha", loaded.get(0).name);
        assertEquals(2, loaded.get(0).stopMode);
        assertEquals(42, loaded.get(0).targetCycles);
        assertEquals("Beta", loaded.get(1).name);
    }

    @Test
    public void saveIgnoresBlankAndNullConfigs() {
        AutoClickConfigStore.saveConfig(context, null);
        AutoClickConfigStore.saveConfig(context,
                new AutoClickConfigStore.Config("   ", 0, 100, 5, 200, Collections.emptyList()));
        AutoClickConfigStore.saveConfig(null,
                new AutoClickConfigStore.Config("Valid", 0, 100, 5, 200, Collections.emptyList()));

        assertTrue(AutoClickConfigStore.loadAll(context).isEmpty());
    }

    @Test
    public void deleteConfigRemovesCaseInsensitively() {
        AutoClickConfigStore.saveConfig(context,
                new AutoClickConfigStore.Config("DailyQuest", 0, 300, 10, 200, Collections.emptyList()));
        AutoClickConfigStore.saveConfig(context,
                new AutoClickConfigStore.Config("Arena", 0, 300, 10, 200, Collections.emptyList()));

        AutoClickConfigStore.deleteConfig(context, "dailyquest");

        List<AutoClickConfigStore.Config> loaded = AutoClickConfigStore.loadAll(context);
        assertEquals(1, loaded.size());
        assertEquals("Arena", loaded.get(0).name);
    }

    @Test
    public void loadAllHandlesMalformedJsonAndNullContextSafely() {
        context.getSharedPreferences("autoclick_configs_v1", Context.MODE_PRIVATE)
                .edit()
                .putString("configs_json", "{not-valid-json")
                .apply();

        assertTrue(AutoClickConfigStore.loadAll(context).isEmpty());
        assertTrue(AutoClickConfigStore.loadAll(null).isEmpty());
    }

    @Test
    public void parseSafeIntHandlesValidInvalidAndEmptyInputs() {
        assertEquals(250, AutoClickUiKit.parseSafeInt("250", 100));
        assertEquals(-5, AutoClickUiKit.parseSafeInt("-5", 100));
        assertEquals(100, AutoClickUiKit.parseSafeInt("", 100));
        assertEquals(100, AutoClickUiKit.parseSafeInt(null, 100));
        assertEquals(100, AutoClickUiKit.parseSafeInt("12abc", 100));
    }
}
