package edu.hitsz.application;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

public final class RankDbHelper extends SQLiteOpenHelper {
    public RankDbHelper(Context context) {
        super(context.getApplicationContext(), "rank.db", null, 1);
    }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE rank (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, "
                + "score INTEGER NOT NULL, time TEXT NOT NULL, difficulty TEXT NOT NULL, "
                + "mode TEXT NOT NULL, payload TEXT NOT NULL)");
        db.execSQL("CREATE INDEX rank_board ON rank(difficulty, mode, score DESC, time, id)");
        db.execSQL("CREATE TABLE migration (name TEXT PRIMARY KEY NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Future versions must migrate the existing scores instead of dropping the table.
        throw new IllegalStateException("Missing rank migration: " + oldVersion + " -> " + newVersion);
    }
}
