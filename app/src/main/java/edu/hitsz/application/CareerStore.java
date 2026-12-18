package edu.hitsz.application;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Persist a new snapshot before publishing it, so failed writes never spend points in memory. */
public final class CareerStore {
    private final AtomicFile file;
    private Career career;
    public CareerStore(Context context) throws IOException {
        file = new AtomicFile(new File(context.getFilesDir(), "career.properties"));
        Properties data = new Properties();
        try (Reader reader = new InputStreamReader(file.openRead(), StandardCharsets.UTF_8)) { data.load(reader); }
        catch (FileNotFoundException empty) { if (file.getBaseFile().exists()) throw empty; }
        catch (IllegalArgumentException invalid) { throw new IOException("进度文件异常，原文件已保留", invalid); }
        try {
            career = new Career(data); career.balance(); career.totalKills(); career.completedGames();
            for (Loadout.Ship ship : Loadout.Ship.values()) career.level(ship);
        } catch (RuntimeException e) { throw new IOException("进度文件异常，原文件已保留", e); }
    }
    public Career get() { return career; }
    public void claimDaily(DailyTask task, String day) throws IOException { Career next = new Career(career.snapshot()); next.claimDaily(task, day); save(next); }
    public void upgrade(Loadout.Ship ship) throws IOException {
        Career next = new Career(career.snapshot()); next.upgrade(ship); save(next);
    }
    public List<String> complete(String id, String mode, Difficulty difficulty, int score, BattleStats stats, String time) throws IOException {
        Career next = new Career(career.snapshot()); List<String> added = next.complete(id, mode, difficulty, score, stats, time); save(next); return added;
    }
    private void save(Career next) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (Writer writer = new OutputStreamWriter(bytes, StandardCharsets.UTF_8)) { next.snapshot().store(writer, "AircraftWar career"); }
        FileOutputStream out = null;
        try { out = file.startWrite(); out.write(bytes.toByteArray()); file.finishWrite(out); career = next; }
        catch (IOException e) { if (out != null) file.failWrite(out); throw e; }
    }
}
