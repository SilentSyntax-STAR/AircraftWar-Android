package edu.hitsz.application;

import android.content.Context;
import android.content.Intent;

/** Single-player battle Activity. Explicit Intent extras are the launch contract. */
public final class GameActivity extends FlightActivity {
  public static final String EXTRA_DIFFICULTY = "edu.hitsz.aircraftwar.DIFFICULTY";
  public static final String EXTRA_MODE = "edu.hitsz.aircraftwar.MODE";
  public static final String EXTRA_SHIP = "edu.hitsz.aircraftwar.SHIP";
  public static final String EXTRA_STAGE = "edu.hitsz.aircraftwar.STAGE";
  public static final String EXTRA_NAME = "edu.hitsz.aircraftwar.NAME";
  public static final String EXTRA_SOUND = "edu.hitsz.aircraftwar.SOUND";

  public static Intent intent(Context context, Difficulty difficulty, GameMode mode,
      Loadout.Ship ship, int stage, String name, boolean sound) {
    return new Intent(context, GameActivity.class)
        .putExtra(EXTRA_DIFFICULTY, difficulty.name())
        .putExtra(EXTRA_MODE, mode.name())
        .putExtra(EXTRA_SHIP, ship.name())
        .putExtra(EXTRA_STAGE, stage)
        .putExtra(EXTRA_NAME, name)
        .putExtra(EXTRA_SOUND, sound);
  }

  @Override protected boolean dedicatedBattle() { return true; }
}
