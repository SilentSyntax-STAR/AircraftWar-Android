package edu.hitsz.application;

import static org.junit.Assert.*;
import android.app.AlertDialog;
import android.content.Context;
import android.database.DataSetObserver;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@LooperMode(LooperMode.Mode.PAUSED)
public class Lab4Test {
    private Context context;
    @Before public void reset() {
        context = RuntimeEnvironment.getApplication();
        context.deleteDatabase("rank.db");
        for (String name : new String[]{"scores.json", "scores.json.bak", "scores.json.new"}) context.deleteFile(name);
        context.getSharedPreferences("settings", 0).edit().clear().putBoolean("sound", false).commit();
    }
    private JSONObject record(String id, int score, Difficulty difficulty, String mode) throws Exception {
        return new JSONObject().put("id", id).put("name", "飞行员 O'Brien")
                .put("score", score).put("difficulty", difficulty.name()).put("mode", mode)
                .put("time", "2026-11-25T10:00:00Z").put("kills", 7);
    }
    @Test public void fileAndSqliteShareTheSameContract() throws Exception {
        for (boolean sqlite : new boolean[]{false, true}) {
            try (ScoreDao dao = sqlite ? new ScoreStore(context) : new FileScoreStore(context)) {
                dao.add(record("low", 9, Difficulty.NORMAL, "STANDARD"));
                dao.add(record("high", 100, Difficulty.NORMAL, "STANDARD"));
                dao.add(record("other", 900, Difficulty.HARD, "STANDARD"));
                dao.add(record("mode", 800, Difficulty.NORMAL, "TIMED"));
                dao.add(record("high", 999, Difficulty.NORMAL, "STANDARD"));
                assertEquals(2, dao.list(Difficulty.NORMAL).size());
                assertEquals(100, dao.list(Difficulty.NORMAL).get(0).getInt("score"));
                assertEquals(100, dao.bestScore(Difficulty.NORMAL, "STANDARD"));
                assertEquals(800, dao.bestScore(Difficulty.NORMAL, "TIMED"));
                assertEquals(0, dao.bestScore(Difficulty.EASY, "STANDARD"));
                dao.delete("low");
                assertEquals(1, dao.list(Difficulty.NORMAL).size());
                assertEquals(1, dao.list(Difficulty.NORMAL, "TIMED").size());
            }
            context.deleteFile("scores.json");
        }
    }
    @Test public void bestScoreDoesNotDependOnDecodingTheRecordPayload() throws Exception {
        try (ScoreDao dao = new ScoreStore(context);
             RankDbHelper helper = new RankDbHelper(context)) {
            dao.add(record("top", 500, Difficulty.EASY, "STANDARD"));
            android.content.ContentValues invalid = new android.content.ContentValues();
            invalid.put("payload", "{");
            assertEquals(1, helper.getWritableDatabase().update("rank", invalid, "id=?", new String[]{"top"}));
            assertEquals(500, dao.bestScore(Difficulty.EASY, "STANDARD"));
        }
    }
    @Test public void sqlitePersistsAndParameterizesDeletion() throws Exception {
        String quoted = "x' OR 1=1 --";
        try (ScoreDao dao = new ScoreStore(context)) {
            dao.add(record(quoted, 500, Difficulty.EASY, "STANDARD"));
            dao.add(record("keep", 20, Difficulty.EASY, "STANDARD"));
            dao.delete(quoted);
        }
        try (ScoreDao reopened = new ScoreStore(context)) {
            assertEquals(1, reopened.list(Difficulty.EASY).size());
            assertEquals("keep", reopened.list(Difficulty.EASY).get(0).getString("id"));
        }
        assertTrue(context.getDatabasePath("rank.db").isFile());
    }
    @Test public void migrationPreservesMetadataAndDoesNotResurrectDeletedScores() throws Exception {
        try (ScoreDao old = new FileScoreStore(context)) {
            old.add(record("old", 600, Difficulty.HARD, "ONLINE"));
        }
        byte[] original = Files.readAllBytes(context.getFileStreamPath("scores.json").toPath());
        try (ScoreDao dao = new ScoreStore(context)) {
            assertEquals(7, dao.list(Difficulty.HARD, "MULTIPLAYER").get(0).getInt("kills"));
            dao.delete("old");
        }
        try (ScoreDao reopened = new ScoreStore(context)) {
            assertTrue(reopened.list(Difficulty.HARD, "MULTIPLAYER").isEmpty());
        }
        assertArrayEquals(original, Files.readAllBytes(context.getFileStreamPath("scores.json").toPath()));
    }
    @Test public void storageImplementationsAgreeOnLegacyModeAndTiedRows() throws Exception {
        JSONArray legacy = new JSONArray().put(record("b", 10, Difficulty.NORMAL, "MULTIPLAYER"))
                .put(record("a", 10, Difficulty.NORMAL, "ONLINE"));
        Files.write(context.getFileStreamPath("scores.json").toPath(),
                legacy.toString().getBytes(StandardCharsets.UTF_8));
        try (ScoreDao file = new FileScoreStore(context); ScoreDao sqlite = new ScoreStore(context)) {
            for (ScoreDao dao : new ScoreDao[]{file, sqlite}) {
                List<JSONObject> rows = dao.list(Difficulty.NORMAL, "ONLINE");
                assertEquals(dao.getClass().getSimpleName(), 2, rows.size());
                assertEquals("a", rows.get(0).getString("id"));
                assertEquals("b", rows.get(1).getString("id"));
            }
        }
    }
    @Test public void failedMigrationRollsBackAndCanBeRetried() throws Exception {
        JSONArray old = new JSONArray().put(record("ok", 10, Difficulty.NORMAL, "STANDARD"))
                .put(new JSONObject().put("id", "broken"));
        Files.write(context.getFileStreamPath("scores.json").toPath(), old.toString().getBytes(StandardCharsets.UTF_8));
        try { new ScoreStore(context); fail("Bad legacy record should fail migration"); }
        catch (IOException expected) { }
        try (RankDbHelper helper = new RankDbHelper(context);
             android.database.Cursor rows = helper.getReadableDatabase().rawQuery("SELECT count(*) FROM rank", null)) {
            assertTrue(rows.moveToFirst()); assertEquals(0, rows.getInt(0));
        }
        old.remove(1);
        Files.write(context.getFileStreamPath("scores.json").toPath(), old.toString().getBytes(StandardCharsets.UTF_8));
        try (ScoreDao dao = new ScoreStore(context)) { assertEquals(1, dao.list(Difficulty.NORMAL).size()); }
    }
    @Test public void databaseKeepsRecordsBeyondFormerFiveHundredLimit() throws Exception {
        try (ScoreDao dao = new ScoreStore(context)) {
            for (int i = 0; i < 505; i++) dao.add(record("r" + i, i, Difficulty.NORMAL, "STANDARD"));
            assertEquals(505, dao.list(Difficulty.NORMAL).size());
            assertEquals(504, dao.list(Difficulty.NORMAL).get(0).getInt("score"));
        }
    }
    @Test public void adapterReusesViewsAndDeletesTheReboundRecord() throws Exception {
        AtomicInteger changes = new AtomicInteger();
        List<String> deleted = new ArrayList<>();
        RankAdapter adapter = new RankAdapter(context, FlightPalette.DAY, new RankAdapter.Actions() {
            public void delete(JSONObject row, Runnable onDeleted) { deleted.add(row.optString("id")); onDeleted.run(); }
            public void upload(JSONObject row) { }
        });
        adapter.registerDataSetObserver(new DataSetObserver() { public void onChanged() { changes.incrementAndGet(); } });
        adapter.replace(Arrays.asList(record("a", 20, Difficulty.NORMAL, "STANDARD"), record("b", 10, Difficulty.NORMAL, "STANDARD")));
        ListView list = new ListView(context);
        View first = adapter.getView(0, null, list);
        View reused = adapter.getView(1, first, list);
        assertSame(first, reused);
        ((ViewGroup) reused).getChildAt(3).performClick();
        assertEquals(Collections.singletonList("b"), deleted);
        assertEquals("a", adapter.getItem(0).getString("id"));
        assertEquals(1, adapter.getCount());
        assertEquals(2, changes.get());
    }
    @Test public void rankingScreenConfirmsDeletionRefreshesAndReopens() throws Exception {
        try (ScoreDao dao = new ScoreStore(context)) {
            dao.add(record("top", 100, Difficulty.NORMAL, "STANDARD"));
            dao.add(record("next", 10, Difficulty.NORMAL, "STANDARD"));
        }
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup();
        try {
            Method show = FlightActivity.class.getDeclaredMethod("showRanks", boolean.class);
            show.setAccessible(true); show.invoke(controller.get(), false);
            View root = controller.get().getWindow().getDecorView();
            root.measure(View.MeasureSpec.makeMeasureSpec(786, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1704, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, 786, 1704);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            ListView list = root.findViewWithTag("rank-list");
            assertNotNull(list);
            assertFalse(list.getParent() instanceof ScrollView);
            RankAdapter adapter = (RankAdapter) ((HeaderViewListAdapter) list.getAdapter()).getWrappedAdapter();
            assertEquals(2, adapter.getCount());
            View row = adapter.getView(0, null, list);
            ((ViewGroup) row).getChildAt(3).performClick();
            AlertDialog dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(2, adapter.getCount());
            ((ViewGroup) row).getChildAt(3).performClick();
            org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, adapter.getCount());
            assertEquals("next", adapter.getItem(0).getString("id"));
        } finally { controller.pause().stop().destroy(); }
        try (ScoreDao dao = new ScoreStore(context)) {
            assertEquals(1, dao.list(Difficulty.NORMAL).size());
            assertEquals("next", dao.list(Difficulty.NORMAL).get(0).getString("id"));
        }
    }
}
