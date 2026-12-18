package edu.hitsz.application;

import android.content.Context;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class FileScoreStore implements ScoreDao {
    private final AtomicFile file;
    private JSONArray records = new JSONArray();
    public FileScoreStore(Context context) throws IOException {
        file = new AtomicFile(new File(context.getFilesDir(), "scores.json"));
            try (InputStream in = file.openRead(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096]; int n;
                while ((n = in.read(buffer)) != -1) bytes.write(buffer, 0, n);
                records = new JSONArray(bytes.toString(StandardCharsets.UTF_8.name()));
                for (int i = 0; i < records.length(); i++) if (records.optJSONObject(i) == null || records.optJSONObject(i).optString("id").isEmpty()) throw new JSONException("Invalid score row");
            }
            catch (FileNotFoundException empty) { if (file.getBaseFile().exists()) throw empty; }
            catch (JSONException e) { throw new IOException("成绩文件格式异常，已保留原文件", e); }
    }
    public void add(JSONObject record) throws IOException {
        for (int i = 0; i < records.length(); i++) if (records.optJSONObject(i).optString("id").equals(record.optString("id"))) return;
        JSONArray next = new JSONArray();
        for (int i = 0; i < records.length(); i++) next.put(records.optJSONObject(i));
        next.put(record); save(next);
    }
    public List<JSONObject> list(Difficulty difficulty, String mode) {
        String board = GameMode.boardMode(mode);
        List<JSONObject> result = new ArrayList<>();
        for (int i = 0; i < records.length(); i++) {
            JSONObject r = records.optJSONObject(i);
            if (r.optString("difficulty").equals(difficulty.name()) && GameMode.boardMode(r.optString("mode")).equals(board)) result.add(r);
        }
        result.sort(Comparator.<JSONObject>comparingInt(r -> r.optInt("score")).reversed()
                .thenComparing(r -> r.optString("time")).thenComparing(r -> r.optString("id")));
        return result;
    }
    public void delete(String id) throws IOException {
        JSONArray next = new JSONArray();
        for (int i = 0; i < records.length(); i++) if (!records.optJSONObject(i).optString("id").equals(id)) next.put(records.optJSONObject(i));
        save(next);
    }
    List<JSONObject> allRecords() {
        List<JSONObject> result = new ArrayList<>();
        for (int i = 0; i < records.length(); i++) result.add(records.optJSONObject(i));
        return result;
    }
    @Override public void close() { }
    private void save(JSONArray next) throws IOException {
        FileOutputStream out = null;
        try { out = file.startWrite(); out.write(next.toString().getBytes(StandardCharsets.UTF_8)); file.finishWrite(out); records = next; }
        catch (IOException e) { if (out != null) file.failWrite(out); throw e; }
    }
}
