package edu.hitsz.application;

import java.io.IOException;
import java.util.List;
import org.json.JSONObject;

/** Shared contract for file and SQLite persistence. */
public interface ScoreDao extends AutoCloseable {
    void add(JSONObject record) throws IOException;
    List<JSONObject> list(Difficulty difficulty, String mode) throws IOException;
    default List<JSONObject> list(Difficulty difficulty) throws IOException { return list(difficulty, "STANDARD"); }
    default int bestScore(Difficulty difficulty, String mode) throws IOException {
        List<JSONObject> rows = list(difficulty, mode);
        return rows.isEmpty() ? 0 : rows.get(0).optInt("score");
    }
    void delete(String id) throws IOException;
    @Override void close();
}
