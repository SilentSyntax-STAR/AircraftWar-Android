package edu.hitsz.application;

import android.content.Context;

/** Immutable palettes; each Activity and renderer captures its own chosen appearance. */
final class FlightPalette {
  static final String PREFERENCE_KEY = "ui_theme";
  static final FlightPalette DAY = new FlightPalette(true);
  static final FlightPalette NIGHT = new FlightPalette(false);
  static final int FIGHTER_BLUE = 0xffffb477;
  static final int FIGHTER_CYAN = 0xff87e1d1;
  static final int FIGHTER_PURPLE = 0xffb7adff;

  final boolean isDay;
  final int BG, CARD, RAISED, INK, MUTED, LINE, CYAN, ORANGE, GOLD, PURPLE;
  final int PRIMARY, ON_PRIMARY, DISABLED, NAV, NAV_SELECTED, RIPPLE, HANGAR;
  final int HERO_START, HERO_MIDDLE, HERO_END, ROUTE_START, ROUTE_END;
  final int PANEL, PAUSE_PANEL, PAUSE_SCRIM, FIELD_SHADE, DANGER;

  private FlightPalette(boolean day) {
    isDay = day;
    BG = day ? 0xfff1f6fb : 0xff0b1422;
    CARD = day ? 0xffffffff : 0xff142338;
    RAISED = day ? 0xffe8eff7 : 0xff1a2d44;
    INK = day ? 0xff162b45 : 0xfff4f2ed;
    MUTED = day ? 0xff526984 : 0xffa2b4c9;
    LINE = day ? 0xffcbd8e6 : 0xff2a3d55;
    CYAN = day ? 0xff146e77 : 0xff87e1d1;
    ORANGE = day ? 0xffa24b0b : 0xffffb477;
    GOLD = day ? 0xff865a0f : 0xffffd180;
    PURPLE = day ? 0xff6553a0 : 0xffb9b1ff;
    PRIMARY = 0xffffb477;
    ON_PRIMARY = 0xff0b1422;
    DISABLED = day ? 0xffeaf0f6 : 0xff172438;
    NAV = day ? 0xfffafdff : 0xff101e30;
    NAV_SELECTED = day ? 0xffe2ecf6 : 0xff253044;
    RIPPLE = day ? 0x24162b45 : 0x26ffffff;
    HANGAR = day ? 0xffe3edf7 : 0xff102035;
    HERO_START = day ? 0xe8e6f3fd : 0xe80b192b;
    HERO_MIDDLE = day ? 0xa0e6f3fd : 0xa00b192b;
    HERO_END = day ? 0x00e6f3fd : 0x000b192b;
    ROUTE_START = day ? 0xf2eef6fc : 0xf00b1422;
    ROUTE_END = day ? 0x4deef6fc : 0x650b1422;
    PANEL = day ? 0xf2f7fbff : 0xeb0b192b;
    PAUSE_PANEL = day ? 0xfaffffff : 0xf5142338;
    PAUSE_SCRIM = day ? 0x99dce7f2 : 0x99060d18;
    FIELD_SHADE = day ? 0x000b1422 : 0x180b1422;
    DANGER = day ? 0xffb82940 : 0xffff8d93;
  }

  static FlightPalette from(Context context) {
    return "DAY"
            .equals(
                context
                    .getSharedPreferences("settings", Context.MODE_PRIVATE)
                    .getString(PREFERENCE_KEY, "NIGHT"))
        ? DAY
        : NIGHT;
  }

  String preferenceValue() {
    return isDay ? "DAY" : "NIGHT";
  }
}
