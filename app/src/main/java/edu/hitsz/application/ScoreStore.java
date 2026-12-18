package edu.hitsz.application;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/** SQLite DAO; payload preserves extra fields used by uploads and battle statistics. */
public final class ScoreStore implements ScoreDao {
    private static final String BOARD_FILTER = "difficulty=? AND mode=?";
    private static final String BOARD_ORDER = "score DESC, time ASC, id ASC";
    private final RankDbHelper helper;
    public ScoreStore(Context context) throws IOException {
        helper = new RankDbHelper(context);
        try { migrateFile(context.getApplicationContext()); }
        catch (IOException | RuntimeException e) {
            helper.close();
            throw new IOException("成绩数据库打开或迁移失败，原文件已保留", e);
        }
    }
    private void migrateFile(Context context) throws IOException {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            try (Cursor cursor = db.query("migration", new String[]{"name"}, "name=?",
                    new String[]{"scores.json"}, null, null, null)) {
                if (cursor.moveToFirst()) { db.setTransactionSuccessful(); return; }
            }
            try (FileScoreStore legacy = new FileScoreStore(context)) {
                for (JSONObject record : legacy.allRecords()) insert(db, record);
            }
            ContentValues marker = new ContentValues();
            marker.put("name", "scores.json");
            db.insertOrThrow("migration", null, marker);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
    private void insert(SQLiteDatabase db, JSONObject record) throws IOException {
        try {
            String id = record.getString("id");
            if (id.trim().isEmpty()) throw new JSONException("Empty score ID");
            // Repeated settlement must not duplicate or overwrite the original record.
            try (Cursor existing = db.query("rank", new String[]{"id"}, "id=?",
                    new String[]{id}, null, null, null)) {
                if (existing.moveToFirst()) return;
            }
            ContentValues values = new ContentValues();
            values.put("id", id);
            values.put("name", record.getString("name"));
            values.put("score", record.getInt("score"));
            values.put("time", record.getString("time"));
            values.put("difficulty", Difficulty.valueOf(record.getString("difficulty")).name());
            values.put("mode", GameMode.boardMode(record.optString("mode")));
            values.put("payload", record.toString());
            db.insertOrThrow("rank", null, values);
        } catch (JSONException | IllegalArgumentException e) { throw new IOException("成绩格式无效", e); }
    }
    @Override public void add(JSONObject record) throws IOException {
        try {
            SQLiteDatabase db = helper.getWritableDatabase();
            db.beginTransaction();
            try { insert(db, record); db.setTransactionSuccessful(); }
            finally { db.endTransaction(); }
        } catch (SQLiteException e) { throw new IOException("保存成绩失败", e); }
    }
    @Override public List<JSONObject> list(Difficulty difficulty, String mode) throws IOException {
        List<JSONObject> result = new ArrayList<>();
        try (Cursor cursor = helper.getReadableDatabase().query("rank", new String[]{"payload"},
                BOARD_FILTER, boardArgs(difficulty, mode), null, null, BOARD_ORDER)) {
            while (cursor.moveToNext()) result.add(new JSONObject(cursor.getString(0)));
        } catch (SQLiteException | JSONException e) { throw new IOException("成绩读取失败", e); }
        return result;
    }
    @Override public int bestScore(Difficulty difficulty, String mode) throws IOException {
        try (Cursor cursor = helper.getReadableDatabase().query("rank", new String[]{"score"},
                BOARD_FILTER, boardArgs(difficulty, mode), null, null, BOARD_ORDER, "1")) {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } catch (SQLiteException e) { throw new IOException("历史最高分读取失败", e); }
    }
    private static String[] boardArgs(Difficulty difficulty, String mode) {
        return new String[]{difficulty.name(), GameMode.boardMode(mode)};
    }
    @Override public void delete(String id) throws IOException {
        try { helper.getWritableDatabase().delete("rank", "id=?", new String[]{id}); }
        catch (SQLiteException e) { throw new IOException("删除成绩失败", e); }
    }
    @Override public void close() { helper.close(); }
}
