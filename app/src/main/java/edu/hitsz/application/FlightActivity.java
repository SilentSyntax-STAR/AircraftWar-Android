package edu.hitsz.application;

import android.app.*;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.time.Instant;
import java.util.*;
import org.json.*;

/** Shared screens and battle/settlement controller for the two Activity entry points. */
public abstract class FlightActivity extends Activity {
  protected boolean dedicatedBattle() { return false; }
  private boolean awaitingBattle, resumed;
  private FlightPalette colors;
  private int BG, CARD, INK, ACCENT;
  private static final String[] STAGE_NAMES = {"翡翠河谷", "云上海岛", "赤岩峡谷", "深蓝要塞", "最终防线"};
  private static final String[] STAGE_NOTES = {
    "沿着河流，开始第一次巡航", "穿过云海，留意精英敌机", "深入峡谷，突破密集火力", "夜色之下，向要塞推进", "最后一战，击败最终 Boss"
  };
  private SharedPreferences prefs;
  private ScoreDao store;
  private CareerStore careerStore;
  private PlayerIdentity identity;
  private AudioEngine audio;
  private NetworkClient network;
  private LinearLayout layout;
  private EditText nickname, endpoint, roomCode;
  private Spinner modePicker;
  private TextView roomInfo, status;
  private TextView[] liveScores;
  private JSONArray finalRankings;
  private Button readyButton;
  private Button skillButton, startRoomButton, pauseButton;
  private LinearLayout hostControls, kickList;
  private Spinner capacityPicker;
  private JSONObject roomSnapshot;
  private boolean inRoom;
  private int selectedStage = 1, shownCapacity = -1;
  private String displayedDay = "";
  private final android.os.Handler uiClock =
      new android.os.Handler(android.os.Looper.getMainLooper());
  private Runnable matchTicker;
  private int matchDurationSeconds, shownDuration = -1;
  private long matchEndElapsed;
  private boolean timerStopped, timeFinalSent;
  private Spinner durationPicker;
  private static final int[] DURATIONS = {0, 60, 120, 180, 300};
  private static final String[] DURATION_LABELS = {"不限时", "1分钟", "2分钟", "3分钟", "5分钟"};
  private Game game;
  private GameView gameView;
  private String screen = "menu", selfId = "", matchId = "", recordId = "", playerName, base;
  private Difficulty selected = Difficulty.NORMAL;
  private GameMode selectedMode = GameMode.STANDARD;
  private Loadout.Ship selectedShip = Loadout.Ship.FIREPOWER;
  private String battleMode = "STANDARD", boardMode = "STANDARD", rewardMessage = "";
  private boolean progressSaved;
  private boolean multiplayer, ready, paused, saved, finishedSent, sound;
  private static final int MATCH_HEARTBEAT_FRAMES = 10;
  private int seq, page, rankRequest, lastSentFrame, lastSentScore;

  @Override
  public void onCreate(Bundle state) {
    prefs = getSharedPreferences("settings", MODE_PRIVATE);
    colors = FlightPalette.from(this);
    setTheme(
        colors.isDay
            ? edu.hitsz.aircraftwar.R.style.AppThemeDay
            : edu.hitsz.aircraftwar.R.style.AppTheme);
    super.onCreate(state);
    applyUiTheme();
    getWindow()
        .getDecorView()
        .setOnApplyWindowInsetsListener(
            (view, insets) -> {
              view.setPadding(
                  insets.getSystemWindowInsetLeft(),
                  insets.getSystemWindowInsetTop(),
                  insets.getSystemWindowInsetRight(),
                  insets.getSystemWindowInsetBottom());
              return insets.consumeSystemWindowInsets();
            });
    playerName = prefs.getString("name", "飞行员");
    base = prefs.getString("server", "http://10.0.2.2:8080");
    sound = prefs.getBoolean("sound", true);
    network = new NetworkClient();
    audio = new AudioEngine(this, sound);
    identity = new PlayerIdentity(prefs, network);
    try {
      selectedShip = Loadout.Ship.valueOf(prefs.getString("ship", "FIREPOWER"));
    } catch (IllegalArgumentException ignored) {
    }
    try {
      selectedMode = GameMode.valueOf(prefs.getString("mode", "STANDARD"));
      selected = Difficulty.valueOf(prefs.getString("difficulty", "NORMAL"));
    } catch (IllegalArgumentException ignored) {
    }
    try {
      careerStore = new CareerStore(this);
    } catch (IOException e) {
      toast("进度文件读取失败，原文件已保留；升级暂不可用");
    }
    if (android.os.Build.VERSION.SDK_INT >= 33)
      getOnBackInvokedDispatcher()
          .registerOnBackInvokedCallback(
              android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
    try {
      store = new ScoreStore(this);
    } catch (IOException e) {
      toast("本地成绩读取失败，已保留原文件；本次无法保存成绩");
    }
    if (dedicatedBattle()) {
      try {
        android.content.Intent launch = getIntent();
        selected = Difficulty.valueOf(launch.getStringExtra(GameActivity.EXTRA_DIFFICULTY));
        selectedMode = GameMode.valueOf(launch.getStringExtra(GameActivity.EXTRA_MODE));
        selectedShip = Loadout.Ship.valueOf(launch.getStringExtra(GameActivity.EXTRA_SHIP));
        selectedStage = launch.getIntExtra(GameActivity.EXTRA_STAGE, 1);
        if (selectedStage < 1 || selectedStage > 5) throw new IllegalArgumentException("stage");
        playerName = launch.getStringExtra(GameActivity.EXTRA_NAME);
        if (playerName == null || playerName.trim().isEmpty()) playerName = "飞行员";
        sound = launch.getBooleanExtra(GameActivity.EXTRA_SOUND, true);
        audio.setEnabled(sound);
      } catch (IllegalArgumentException | NullPointerException invalid) {
        toast("游戏参数无效，请返回基地重新开始");
        finish();
        return;
      }
      startGame(selected, false);
    } else showMenu();
  }

  private void applyUiTheme() {
    colors = FlightPalette.from(this);
    BG = colors.BG;
    CARD = colors.CARD;
    INK = colors.INK;
    ACCENT = colors.CYAN;
    setTheme(
        colors.isDay
            ? edu.hitsz.aircraftwar.R.style.AppThemeDay
            : edu.hitsz.aircraftwar.R.style.AppTheme);
    getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
    getWindow().setStatusBarColor(BG);
    getWindow().setNavigationBarColor(BG);
    int flags = colors.isDay ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR : 0;
    if (android.os.Build.VERSION.SDK_INT >= 27 && colors.isDay)
      flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
    getWindow().getDecorView().setSystemUiVisibility(flags);
  }

  private void chooseUiTheme(boolean day) {
    if (colors.isDay == day) return;
    selectMenu();
    prefs.edit().putString(FlightPalette.PREFERENCE_KEY, day ? "DAY" : "NIGHT").apply();
    applyUiTheme();
    showMenu();
  }

  private int dp(float n) {
    return FlightUi.dp(this, n);
  }

  private TextView text(String value, int size, int color) {
    return FlightUi.text(this, value, size, color);
  }

  private LinearLayout page(String title, String subtitle) {
    page++;
    screen = title;
    stopGame();
    LinearLayout shell = FlightUi.column(this);
    shell.setBackgroundColor(BG);
    shell.setFocusableInTouchMode(true);
    ScrollView scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    scroll.setClipToPadding(false);
    scroll.setVerticalScrollBarEnabled(false);
    layout = FlightUi.column(this);
    int side = dp(Math.max(20, (getResources().getConfiguration().screenWidthDp - 600) / 2f));
    layout.setPadding(side, dp(14), side, dp(28));
    scroll.addView(layout);
    shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout masthead = new LinearLayout(this);
    masthead.setGravity(Gravity.CENTER_VERTICAL);
    TextView edition = FlightUi.bold(this, "AIRCRAFT WAR  /  飞行档案", 10, colors.MUTED);
    edition.setLetterSpacing(.14f);
    masthead.addView(edition, new LinearLayout.LayoutParams(0, -2, 1));
    boolean home = title.equals("飞行基地");
    if (!home) {
      Button back = FlightUi.button(this, "返回", false, this::handleBack);
      back.setTextSize(12);
      back.setContentDescription("返回上一页");
      masthead.addView(back, new LinearLayout.LayoutParams(dp(66), dp(48)));
    } else {
      LinearLayout appearance = new LinearLayout(this);
      for (boolean day : new boolean[] {true, false}) {
        Button choice =
            FlightUi.button(this, day ? "白天" : "夜晚", colors.isDay == day, () -> chooseUiTheme(day));
        choice.setTextSize(12);
        choice.setPadding(dp(6), dp(12), dp(6), dp(12));
        choice.setSelected(colors.isDay == day);
        choice.setContentDescription(day ? "白天主题" : "夜晚主题");
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(54), -2);
        if (!day) size.leftMargin = dp(6);
        appearance.addView(choice, size);
      }
      masthead.addView(appearance);
    }
    layout.addView(masthead);
    TextView heading = FlightUi.bold(this, title, 29, INK);
    heading.setPadding(0, dp(12), 0, dp(3));
    layout.addView(heading);
    layout.addView(text(subtitle, 12, colors.MUTED));
    if (home
        || title.equals("关卡地图")
        || title.equals("战机机库")
        || title.equals("本地成绩")
        || title.equals("在线排行榜")
        || title.equals("每日任务")
        || title.equals("成就与生涯")) {
      LinearLayout navigation = new LinearLayout(this);
      navigation.setPadding(dp(12), dp(8), dp(12), dp(8));
      navigation.setBackground(FlightUi.shape(this, colors.NAV, colors.LINE, 0));
      String[] names = {"基地", "航线", "机库", "战绩"};
      String[] icons = {"plane", "map", "hangar", "trophy"};
      int current =
          home
              ? 0
              : title.equals("关卡地图")
                  ? 1
                  : title.equals("战机机库")
                      ? 2
                      : title.contains("成绩") || title.contains("排行榜") ? 3 : -1;
      for (int i = 0; i < names.length; i++) {
        final int index = i;
        int color = i == current ? colors.ORANGE : colors.MUTED;
        LinearLayout tab = FlightUi.column(this);
        tab.setGravity(Gravity.CENTER);
        tab.setPadding(0, dp(6), 0, dp(4));
        tab.setMinimumHeight(dp(52));
        tab.setBackground(
            FlightUi.touch(this, i == current ? colors.NAV_SELECTED : Color.TRANSPARENT, 0, 12));
        tab.addView(FlightUi.icon(this, icons[i], color, 21));
        TextView label = FlightUi.bold(this, names[i], 11, color);
        label.setPadding(0, dp(4), 0, 0);
        label.setGravity(Gravity.CENTER);
        tab.addView(label);
        tab.setContentDescription(names[i]);
        tab.setOnClickListener(
            v -> {
              if (screen.equals("menu")) selectMenu();
              if (index == 0) showMenu();
              else if (index == 1) {
                selectedMode = GameMode.CAMPAIGN;
                showCampaign();
              } else if (index == 2) showHangar();
              else showRanks(false);
            });
        navigation.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
      }
      shell.addView(navigation);
    }
    setContentView(shell);
    shell.requestFocus();
    return layout;
  }

  private Button button(String label, Runnable action) {
    boolean primary =
        label.startsWith("开始")
            || label.startsWith("进入")
            || label.startsWith("挑战下一")
            || label.equals("准备")
            || label.startsWith("领取");
    return FlightUi.addButton(layout, label, primary, action);
  }

  private EditText input(String hint, String value) {
    EditText e = new EditText(this);
    e.setText(value);
    e.setHint(hint);
    FlightUi.styleInput(e);
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.topMargin = dp(6);
    p.bottomMargin = dp(8);
    layout.addView(e, p);
    return e;
  }

  private Spinner difficulty() {
    return spinner(new String[] {"简单 · 轻松巡航", "普通 · 标准任务", "困难 · 极限挑战"}, selected.ordinal());
  }

  private Spinner spinner(String[] labels, int selection) {
    Spinner spinner = new Spinner(this);
    FlightUi.styleSpinner(spinner, labels);
    spinner.setSelection(selection);
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.topMargin = dp(4);
    p.bottomMargin = dp(9);
    layout.addView(spinner, p);
    return spinner;
  }

  private void section(String title, String note) {
    LinearLayout line = new LinearLayout(this);
    line.setGravity(Gravity.CENTER_VERTICAL);
    line.addView(FlightUi.bold(this, title, 18, INK), new LinearLayout.LayoutParams(0, -2, 1));
    if (!note.isEmpty()) line.addView(text(note, 11, colors.MUTED));
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.topMargin = dp(18);
    layout.addView(line, p);
  }

  private LinearLayout card() {
    LinearLayout card = FlightUi.card(this);
    FlightUi.addCard(layout, card);
    return card;
  }

  private void statRow(LinearLayout parent, String[] values, String[] labels) {
    LinearLayout row = new LinearLayout(this);
    for (int i = 0; i < values.length; i++) {
      LinearLayout stat = FlightUi.column(this);
      stat.setGravity(Gravity.CENTER);
      stat.addView(FlightUi.bold(this, values[i], 23, INK));
      stat.addView(text(labels[i], 11, colors.MUTED));
      for (int j = 0; j < stat.getChildCount(); j++)
        ((TextView) stat.getChildAt(j)).setGravity(Gravity.CENTER);
      row.addView(stat, new LinearLayout.LayoutParams(0, -2, 1));
    }
    parent.addView(row);
  }

  private void menuTile(
      LinearLayout row, String icon, String title, String note, int color, Runnable action) {
    LinearLayout tile = FlightUi.card(this);
    tile.setPadding(dp(14), dp(14), dp(12), dp(12));
    tile.setBackground(FlightUi.touch(this, CARD, colors.LINE, 18));
    tile.addView(FlightUi.icon(this, icon, color, 26));
    TextView heading = FlightUi.bold(this, title, 16, INK);
    heading.setPadding(0, dp(12), 0, dp(4));
    tile.addView(heading);
    tile.addView(text(note, 11, colors.MUTED));
    tile.setContentDescription(title + "，" + note);
    tile.setOnClickListener(
        v -> {
          selectMenu();
          action.run();
        });
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
    if (row.getChildCount() > 0) p.leftMargin = dp(12);
    row.addView(tile, p);
  }

  private LinearLayout tileRow() {
    LinearLayout row = new LinearLayout(this);
    row.setBaselineAligned(false);
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.topMargin = dp(12);
    layout.addView(row, p);
    return row;
  }

  private Career career() {
    return careerStore == null ? new Career() : careerStore.get();
  }

  private void selectMenu() {
    saveName();
    selectedMode = GameMode.values()[modePicker.getSelectedItemPosition()];
    boardMode =
        selectedMode == GameMode.CAMPAIGN ? "CAMPAIGN_" + selectedStage : selectedMode.name();
    prefs
        .edit()
        .putString("mode", selectedMode.name())
        .putString("difficulty", selected.name())
        .apply();
  }

  private void showMenu() {
    if (dedicatedBattle()) { stopGame(); finish(); return; }
    network.close();
    multiplayer = false;
    inRoom = false;
    roomSnapshot = null;
    page("飞行基地", "每一次出发，都有新的纪录。");
    screen = "menu";
    FrameLayout hero = new FlightUi.ArtFrame(this, false);
    hero.setMinimumHeight(dp(225));
    hero.setBackground(FlightUi.shape(this, CARD, 0, 22));
    hero.setClipToOutline(true);
    hero.addView(FlightArtView.hero(this), new FrameLayout.LayoutParams(-1, -1));
    LinearLayout copy = FlightUi.column(this);
    copy.setPadding(dp(20), dp(19), dp(16), dp(16));
    TextView kicker = FlightUi.bold(this, "READY FOR TAKEOFF", 10, ACCENT);
    kicker.setLetterSpacing(.14f);
    copy.addView(kicker);
    TextView headline = FlightUi.bold(this, "天空，\n交给你了。", 29, INK);
    headline.setLineSpacing(dp(4), 1);
    copy.addView(headline);
    TextView instruction = text("拖动战机 · 自动开火", 11, INK);
    copy.addView(instruction);
    TextView ship =
        FlightUi.bold(
            this,
            selectedShip.label.split(" · ")[0] + "  /  Lv." + career().level(selectedShip),
            11,
            colors.GOLD);
    ship.setPadding(0, dp(16), 0, 0);
    copy.addView(ship);
    hero.addView(copy, new FrameLayout.LayoutParams(-1, -2));
    LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
    hp.topMargin = dp(16);
    layout.addView(hero, hp);
    button(
        "开始飞行    →",
        () -> {
          selectMenu();
          if (selectedMode == GameMode.CAMPAIGN) showCampaign();
          else startGame(selected, false);
        });
    LinearLayout settings = FlightUi.card(this);
    LinearLayout pilot = new LinearLayout(this);
    pilot.setGravity(Gravity.CENTER_VERTICAL);
    pilot.addView(FlightUi.icon(this, "shield", ACCENT, 22));
    TextView pilotLabel = text("  飞行员", 13, colors.MUTED);
    pilot.addView(pilotLabel);
    nickname = new EditText(this);
    nickname.setText(playerName);
    nickname.setHint("你的昵称");
    FlightUi.styleInput(nickname);
    nickname.setTextSize(14);
    nickname.setFilters(
        new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(20)});
    nickname.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
    LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -2, 1);
    np.leftMargin = dp(12);
    pilot.addView(nickname, np);
    settings.addView(pilot);
    settings.addView(text("任务难度", 12, colors.MUTED));
    LinearLayout choices = new LinearLayout(this);
    Button[] chips = new Button[3];
    for (Difficulty d : Difficulty.values()) {
      Button chip = FlightUi.button(this, d.label, d == selected, () -> {});
      chips[d.ordinal()] = chip;
      chip.setTextSize(13);
      LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
      if (d.ordinal() > 0) cp.leftMargin = dp(8);
      choices.addView(chip, cp);
    }
    Runnable paintSelection =
        () -> {
          for (Difficulty d : Difficulty.values()) {
            Button chip = chips[d.ordinal()];
            chip.setSelected(d == selected);
            chip.setTextColor(d == selected ? BG : colors.MUTED);
            chip.setBackground(
                FlightUi.touch(
                    this,
                    d == selected ? ACCENT : colors.RAISED,
                    d == selected ? 0 : colors.LINE,
                    12));
          }
        };
    for (Difficulty d : Difficulty.values())
      chips[d.ordinal()].setOnClickListener(
          v -> {
            selected = d;
            paintSelection.run();
          });
    paintSelection.run();
    settings.addView(choices);
    settings.addView(text("挑战玩法", 12, colors.MUTED));
    modePicker = new Spinner(this);
    FlightUi.styleSpinner(
        modePicker, Arrays.stream(GameMode.values()).map(m -> m.label).toArray(String[]::new));
    modePicker.setSelection(selectedMode.ordinal());
    settings.addView(modePicker, new LinearLayout.LayoutParams(-1, -2));
    TextView description = text(selectedMode.description, 11, colors.MUTED);
    settings.addView(description);
    modePicker.setOnItemSelectedListener(
        new AdapterView.OnItemSelectedListener() {
          public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
            description.setText(GameMode.values()[pos].description);
          }

          public void onNothingSelected(AdapterView<?> p) {}
        });
    section("下一站，去哪里？", "飞行计划");
    LinearLayout row = tileRow();
    menuTile(
        row,
        "map",
        "关卡地图",
        "5条航线 · 逐关解锁",
        ACCENT,
        () -> {
          selectedMode = GameMode.CAMPAIGN;
          showCampaign();
        });
    menuTile(row, "people", "多人竞分", "2—8人 · 同场比拼", colors.ORANGE, this::showNetwork);
    row = tileRow();
    menuTile(row, "hangar", "战机机库", "选择战机与升级", colors.PURPLE, this::showHangar);
    menuTile(row, "tasks", "每日任务", "完成任务，领取积分", colors.GOLD, this::showDaily);
    section("飞行设置", "难度与玩法");
    FlightUi.addCard(layout, settings);
    section("我的飞行档案", career().balance() + " 积分");
    LinearLayout archive = card();
    statRow(
        archive,
        new String[] {
          String.valueOf(career().completedGames()),
          String.valueOf(career().totalKills()),
          career().unlockedStage() + "/5"
        },
        new String[] {"完成对局", "累计击落", "解锁关卡"});
    row = tileRow();
    menuTile(row, "trophy", "排行榜", "在线 / 本周 / 好友", colors.GOLD, () -> showRanks(true));
    menuTile(row, "medal", "成就与生涯", "记录每次突破", ACCENT, this::showAchievements);
    row = tileRow();
    menuTile(row, "people", "我的好友", "玩家编号与关注", colors.PURPLE, this::showFriends);
    menuTile(row, "mail", "房间邀请", "查看好友发来的邀请", colors.ORANGE, this::showInvitations);
    LinearLayout audioCard = card();
    Switch toggle = new Switch(this);
    toggle.setText("音乐与音效");
    toggle.setTextSize(14);
    toggle.setTextColor(INK);
    toggle.setChecked(sound);
    toggle.setMinHeight(dp(48));
    toggle.setThumbTintList(android.content.res.ColorStateList.valueOf(ACCENT));
    toggle.setOnCheckedChangeListener(
        (v, checked) -> {
          sound = checked;
          prefs.edit().putBoolean("sound", sound).apply();
          audio.setEnabled(sound);
        });
    audioCard.addView(toggle);
    layout.addView(text("收集补给，留意弹幕。准备好了，就出发。", 11, colors.MUTED));
  }

  private void saveName() {
    playerName = nickname.getText().toString().trim();
    if (playerName.isEmpty()) playerName = "飞行员";
    prefs.edit().putString("name", playerName).apply();
  }

  private void startGame(Difficulty difficulty, boolean online) {
    if (!online) {
      network.close();
      inRoom = false;
      roomSnapshot = null;
      matchDurationSeconds = 0;
      matchEndElapsed = 0;
    }
    if (!online && selectedMode == GameMode.CAMPAIGN && selectedStage > career().unlockedStage()) {
      toast("请先通关前一关");
      if (dedicatedBattle()) finish();
      return;
    }
    if (!online && !dedicatedBattle()) {
      stopGame();
      page++;
      awaitingBattle = true;
      startActivity(GameActivity.intent(this, difficulty, selectedMode, selectedShip,
          selectedStage, playerName, sound));
      return;
    }
    page++;
    stopGame();
    screen = "game";
    multiplayer = online;
    paused = false;
    saved = false;
    progressSaved = false;
    finishedSent = false;
    seq = 0;
    lastSentFrame = 0;
    lastSentScore = 0;
    rewardMessage = "";
    finalRankings = null;
    liveScores = null;
    timerStopped = false;
    timeFinalSent = false;
    battleMode =
        online
            ? matchDurationSeconds > 0 ? "MULTI_TIMED_" + matchDurationSeconds : "MULTIPLAYER"
            : selectedMode == GameMode.CAMPAIGN ? "CAMPAIGN_" + selectedStage : selectedMode.name();
    Loadout loadout =
        online ? Loadout.competition() : new Loadout(selectedShip, career().level(selectedShip));
    game =
        new Game(
            difficulty,
            online ? GameMode.STANDARD : selectedMode,
            loadout,
            new Random(),
            selectedStage);
    recordId = UUID.randomUUID().toString();
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setBackgroundColor(BG);
    status =
        text(
            online
                ? "联网竞分 · 统一战机属性 · 升级不生效"
                : loadout.ship.label + " Lv." + loadout.level + " · " + game.mode.label,
            14,
            ACCENT);
    status.setPadding(dp(16), dp(8), dp(16), dp(8));
    root.addView(status);
    if (online) {
      liveScores = new TextView[8];
      LinearLayout board = new LinearLayout(this);
      board.setOrientation(LinearLayout.VERTICAL);
      board.setPadding(dp(12), 0, dp(12), dp(6));
      for (int row = 0; row < 4; row++) {
        LinearLayout line = new LinearLayout(this);
        for (int col = 0; col < 2; col++) {
          TextView cell = text("", 12, INK);
          cell.setPadding(dp(3), dp(2), dp(3), dp(2));
          cell.setSingleLine(true);
          cell.setEllipsize(android.text.TextUtils.TruncateAt.END);
          liveScores[row * 2 + col] = cell;
          line.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        }
        board.addView(line);
      }
      root.addView(board);
    }
    gameView =
        new GameView(
            this,
            game,
            new GameView.Listener() {
              @Override
              public void onStep(Game model) {
                if (model.isOver()) return;
                audio.update(model.hasBoss());
                updateSkillButton();
                if (multiplayer
                    && (model.getScore() != lastSentScore
                        || model.getFrame() - lastSentFrame >= MATCH_HEARTBEAT_FRAMES)) {
                  sendState(false);
                }
              }

              @Override
              public void onGameOver() {
                audio.pause();
                if (!multiplayer) saveCurrent();
                if (multiplayer) {
                  sendState(true);
                  status.setText("本局已结束，等待其余玩家完成……");
                } else showResult(game.endReason(), saved ? "本局成绩已记录" : "本局成绩尚未保存");
              }
            });
    root.addView(gameView, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout actions = new LinearLayout(this);
    actions.setGravity(Gravity.CENTER_VERTICAL);
    actions.setPadding(dp(14), dp(10), dp(14), dp(12));
    actions.setBackground(FlightUi.shape(this, colors.NAV, colors.LINE, 0));
    skillButton =
        FlightUi.button(
            this,
            game.hero.skillName(),
            true,
            () -> {
              if (!paused && !timerStopped && gameView != null && !game.isOver()) {
                gameView.activateSkill();
                updateSkillButton();
              }
            });
    actions.addView(skillButton, new LinearLayout.LayoutParams(0, -2, 1));
    pauseButton =
        FlightUi.button(
            this,
            online ? "退出对局" : "暂停",
            false,
            () -> {
              if (multiplayer) confirmLeave();
              else togglePause();
            });
    LinearLayout.LayoutParams pauseParams = new LinearLayout.LayoutParams(dp(108), -2);
    pauseParams.leftMargin = dp(10);
    actions.addView(pauseButton, pauseParams);
    root.addView(actions);
    setContentView(root);
    if (online && matchDurationSeconds > 0) {
      gameView.setDeadlineElapsed(matchEndElapsed);
      startMatchClock();
    }
    gameView.start();
  }

  private void startMatchClock() {
    final String id = matchId;
    matchTicker =
        new Runnable() {
          public void run() {
            if (!screen.equals("game") || !multiplayer || timerStopped || !id.equals(matchId)) return;
            long remaining =
                Math.max(0, matchEndElapsed - android.os.SystemClock.elapsedRealtime());
            if (remaining == 0) {
              stopTimedBattle();
              return;
            }
            status.setText(
                "限时竞分 · 剩余 "
                    + ((remaining + 999) / 1000)
                    + "秒"
                    + (game.isOver() ? " · 本机已结束，等待统一结算" : ""));
            uiClock.postDelayed(this, 200);
          }
        };
    uiClock.post(matchTicker);
  }

  private void stopTimedBattle() {
    if (timerStopped) return;
    timerStopped = true;
    if (matchTicker != null) uiClock.removeCallbacks(matchTicker);
    if (gameView != null) gameView.stop();
    audio.pause();
    status.setText("时间到，等待服务器统一结算……");
    updateSkillButton();
  }

  private void finalTimedState() {
    if (timeFinalSent || game == null) return;
    stopTimedBattle();
    game.finishCompetition(game.getScore());
    network.send(
        NetworkClient.json(
            "type",
            "state",
            "matchId",
            matchId,
            "seq",
            ++seq,
            "score",
            game.getScore(),
            "hp",
            game.hero.getHp(),
            "finished",
            true,
            "final",
            true));
    finishedSent = true;
    timeFinalSent = true;
  }

  private void updateSkillButton() {
    if (game == null) return;
    synchronized (game) {
      if (skillButton == null || game == null) return;
      long cooldown = game.hero.cooldownRemaining();
      String label =
          game.hero.skillName()
              + (game.hero.skillActive()
                  ? " · 生效中"
                  : cooldown > 0 ? " · " + ((cooldown + 999) / 1000) + "秒" : " · 就绪");
      if (!label.contentEquals(skillButton.getText())) skillButton.setText(label);
      skillButton.setEnabled(!paused && !timerStopped && !game.isOver() && cooldown == 0);

    }
  }

  private void sendState(boolean done) {
    if (game == null || finishedSent) return;
    synchronized (game) {
      lastSentFrame = game.getFrame();
      lastSentScore = game.getScore();
      network.send(
          NetworkClient.json(
              "type",
              "state",
              "matchId",
              matchId,
              "seq",
              ++seq,
              "score",
              lastSentScore,
              "hp",
              game.hero.getHp(),
              "finished",
              done));
      if (done) finishedSent = true;

    }
  }

  private void togglePause() {
    if (gameView == null || game.isOver()) return;
    if (!paused) {
      gameView.stop();
      if (game.isOver()) {
        gameView.start();
        return;
      }
      paused = true;
      gameView.setPausedOverlay(true);
      audio.pause();
      status.setText("飞行已暂停 · 休息一下，随时继续");
      if (pauseButton != null) pauseButton.setText("继续");
    } else {
      paused = false;
      gameView.setPausedOverlay(false);
      gameView.start();
      status.setText("拖动战机移动 · 自动射击");
      if (pauseButton != null) pauseButton.setText("暂停");
    }
    updateSkillButton();
  }

  private void stopGame() {
    if (matchTicker != null) uiClock.removeCallbacks(matchTicker);
    if (gameView != null) {
      gameView.stop();
      gameView = null;
    }
    if (audio != null) audio.pause();
  }

  private JSONObject currentRecord() {
    return NetworkClient.json(
        "id",
        recordId,
        "name",
        playerName,
        "difficulty",
        game.difficulty.name(),
        "score",
        game.getScore(),
        "time",
        Instant.now().toString(),
        "mode",
        battleMode,
        "ship",
        game.loadout.ship.name(),
        "upgrade",
        game.loadout.level,
        "kills",
        game.stats.kills,
        "bossKills",
        game.stats.bossKills,
        "shots",
        game.stats.shots,
        "hits",
        game.stats.hits,
        "props",
        game.stats.props,
        "elapsedMs",
        game.stats.elapsedMs,
        "skillUses",
        game.stats.skillUses,
        "campaignStage",
        game.stats.campaignStage,
        "campaignCleared",
        game.stats.campaignCleared,
        "campaignStars",
        game.stats.campaignStars);
  }

  private boolean isNetworkBattle() {
    return battleMode.equals("MULTIPLAYER") || battleMode.startsWith("MULTI_TIMED_");
  }

  private boolean hasFinalScore() {
    return game != null && game.isOver() && (!isNetworkBattle() || finalRankings != null);
  }

  private void saveCurrent() {
    if (!hasFinalScore()) return;
    if (!progressSaved && careerStore != null)
      try {
        List<String> added =
            careerStore.complete(
                recordId,
                battleMode,
                game.difficulty,
                game.getScore(),
                game.stats,
                Instant.now().toString());
        progressSaved = true;
        rewardMessage = "获得 " + game.getScore() + " 积分";
        for (String id : added) rewardMessage += "\n解锁：" + Career.title(id);
      } catch (IOException e) {
        toast("生涯进度保存失败，可在结算页重试");
      }
    if (!saved && store != null)
      try {
        store.add(currentRecord());
        saved = true;
      } catch (IOException e) {
        toast("成绩保存失败，请检查存储空间");
      }
  }

  private void showResult(String title, String details) {
    stopGame();
    Difficulty retryDifficulty = game.difficulty;
    boolean finalScore = hasFinalScore();
    page(title, details);
    screen = "result";
    if (finalScore && resumed) audio.finish();
    LinearLayout scoreCard = card();
    scoreCard.setGravity(Gravity.CENTER_HORIZONTAL);
    scoreCard.addView(text((finalScore ? "本局得分" : "本地统计 · 未结算")
        + "  /  " + game.difficulty.label, 12, colors.MUTED));
    scoreCard.addView(
        FlightUi.bold(
            this, String.format(Locale.CHINA, "%,d", game.getScore()), 56, colors.ORANGE));
    scoreCard.addView(
        text(GameMode.boardLabel(battleMode) + " · " + game.loadout.ship.label, 12, ACCENT));
    long historical = career().best(battleMode, game.difficulty);
    if (store != null) {
      try {
        historical = Math.max(historical, store.bestScore(game.difficulty, battleMode));
      } catch (IOException e) {
        toast("本地历史最高分读取失败");
      }
    }
    scoreCard.addView(text("历史最佳  " + historical + " 分", 12, colors.GOLD));
    for (int i = 0; i < scoreCard.getChildCount(); i++)
      ((TextView) scoreCard.getChildAt(i)).setGravity(Gravity.CENTER);
    section("本次飞行", "战斗报告");
    LinearLayout report = card();
    statRow(
        report,
        new String[] {
          String.valueOf(game.stats.kills),
          String.valueOf(game.stats.bossKills),
          String.format(Locale.CHINA, "%.1f%%", game.stats.accuracy())
        },
        new String[] {"击落敌机", "击败 Boss", "命中率"});
    statRow(
        report,
        new String[] {
          String.format(
              Locale.CHINA,
              "%d:%02d",
              game.stats.elapsedMs / 60000,
              game.stats.elapsedMs / 1000 % 60),
          String.valueOf(game.stats.props),
          String.valueOf(game.stats.skillUses)
        },
        new String[] {"飞行时长", "获得道具", "使用技能"});
    report.addView(
        text("发射子弹 " + game.stats.shots + "  ·  命中 " + game.stats.hits, 12, colors.MUTED));
    if (!rewardMessage.isEmpty()) {
      LinearLayout reward = card();
      reward.addView(text(rewardMessage, 14, ACCENT));
    }
    if (game.stats.campaignCleared) {
      layout.addView(
          text(
              "本次 "
                  + CampaignRating.stars(game.stats.campaignStars)
                  + " · 该难度最高 "
                  + CampaignRating.stars(career().stageStars(game.campaignStage, game.difficulty)),
              22,
              ACCENT));
      layout.addView(
          text(
              "满足几项得几星，通关至少1星：\n"
                  + (CampaignRating.timeMet(game.stats) ? "✓" : "○")
                  + " 用时≤"
                  + CampaignRating.parTimeMs(game.campaignStage) / 1000
                  + "秒\n"
                  + (CampaignRating.healthMet(game.hero.getHp(), game.hero.getMaxHp()) ? "✓" : "○")
                  + " 剩余生命≥50%\n"
                  + (CampaignRating.accuracyMet(game.stats) ? "✓" : "○")
                  + " 命中率≥40%",
              16,
              INK));
    }
    if (finalRankings != null) {
      layout.addView(text("本局完整排名（同分并列）", 20, ACCENT));
      for (int i = 0; i < finalRankings.length(); i++) {
        JSONObject p = finalRankings.optJSONObject(i);
        if (p != null)
          layout.addView(
              text(
                  (p.optBoolean("forfeited") ? "弃权" : "第" + p.optInt("rank") + "名")
                      + "  "
                      + p.optString("name")
                      + (p.optString("id").equals(selfId) ? "（我）" : "")
                      + "  "
                      + p.optInt("score")
                      + "分",
                  16,
                  p.optString("id").equals(selfId) ? ACCENT : INK));
      }
    }
    if (finalScore) {
      JSONObject record = currentRecord();
      button(
          "保存成绩与进度",
          () -> {
            saveCurrent();
            toast(saved && progressSaved ? "成绩与进度已保存" : "部分数据尚未保存，请检查存储");
          });
      button("上传本局成绩", () -> upload(record));
    }
    if (game.stats.campaignCleared && game.campaignStage < 5)
      button(
          "挑战下一关",
          () -> {
            if (career().unlockedStage() <= game.campaignStage) {
              toast("请先保存成绩与进度");
              return;
            }
            selectedStage = game.campaignStage + 1;
            selectedMode = GameMode.CAMPAIGN;
            startGame(retryDifficulty, false);
          });
    if (isNetworkBattle() && inRoom)
      button(
          "返回原房间再来一局",
          () -> {
            if (!inRoom || roomSnapshot == null) {
              toast("已离开原房间，请从联网大厅重新加入");
              return;
            }
            openRoomPage();
            roomEvent(roomSnapshot);
          });
    button(
        "再来一局（单机）",
        () -> {
          network.close();
          startGame(retryDifficulty, false);
        });
    button("返回主菜单", this::showMenu);
  }

  private void showCampaign() {
    page("关卡地图", "五条航线，逐一突破。每关三波敌机，最后迎战 Boss。");
    screen = "campaign";
    Spinner filter = difficulty();
    filter.setOnItemSelectedListener(
        new AdapterView.OnItemSelectedListener() {
          public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
            Difficulty next = Difficulty.values()[pos];
            if (next != selected) {
              selected = next;
              showCampaign();
            }
          }

          public void onNothingSelected(AdapterView<?> p) {}
        });
    int[] backgrounds = {
      edu.hitsz.aircraftwar.R.drawable.bg,
      edu.hitsz.aircraftwar.R.drawable.bg2,
      edu.hitsz.aircraftwar.R.drawable.bg3,
      edu.hitsz.aircraftwar.R.drawable.bg4,
      edu.hitsz.aircraftwar.R.drawable.bg5
    };
    for (int stage = 1; stage <= 5; stage++) {
      final int target = stage;
      boolean unlocked = stage <= career().unlockedStage();
      LinearLayout route = card();
      route.setPadding(0, 0, 0, 0);
      route.setClipToOutline(true);
      FrameLayout cover = new FlightUi.ArtFrame(this, true);
      cover.setMinimumHeight(dp(130));
      ImageView image = new ImageView(this);
      image.setImageResource(backgrounds[stage - 1]);
      image.setScaleType(ImageView.ScaleType.CENTER_CROP);
      image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      cover.addView(image, new FrameLayout.LayoutParams(-1, -1));
      View shade = new View(this);
      shade.setBackground(
          new GradientDrawable(
              GradientDrawable.Orientation.LEFT_RIGHT,
              new int[] {colors.ROUTE_START, colors.ROUTE_END}));
      cover.addView(shade, new FrameLayout.LayoutParams(-1, -1));
      LinearLayout names = FlightUi.column(this);
      names.setPadding(dp(18), dp(14), dp(14), dp(12));
      TextView number =
          FlightUi.bold(
              this,
              String.format(Locale.ROOT, "SECTOR %02d  /  第%d关", stage, stage),
              10,
              unlocked ? ACCENT : colors.MUTED);
      number.setLetterSpacing(.1f);
      names.addView(number);
      names.addView(FlightUi.bold(this, STAGE_NAMES[stage - 1], 22, INK));
      names.addView(text(STAGE_NOTES[stage - 1], 11, colors.MUTED));
      cover.addView(names, new FrameLayout.LayoutParams(-1, -2));
      route.addView(
          cover,
          new LinearLayout.LayoutParams(
              -1, dp(138 * Math.max(1f, getResources().getConfiguration().fontScale))));
      LinearLayout info = FlightUi.column(this);
      info.setPadding(dp(16), dp(10), dp(16), dp(16));
      LinearLayout state = new LinearLayout(this);
      state.setGravity(Gravity.CENTER_VERTICAL);
      state.addView(
          FlightUi.bold(
              this,
              CampaignRating.stars(career().stageStars(stage, selected)),
              19,
              unlocked ? colors.GOLD : colors.MUTED),
          new LinearLayout.LayoutParams(0, -2, 1));
      state.addView(
          text(
              career().stageCleared(stage) ? "已通关" : unlocked ? "等待出发" : "尚未解锁",
              12,
              unlocked ? ACCENT : colors.MUTED));
      info.addView(state);
      Button entry =
          FlightUi.addButton(
              info,
              unlocked ? "进入航线    →" : "通关第" + (stage - 1) + "关后解锁",
              unlocked,
              () -> {
                selectedStage = target;
                selectedMode = GameMode.CAMPAIGN;
                startGame(selected, false);
              });
      entry.setEnabled(unlocked);
      route.addView(info);
    }
    layout.addView(text("星级记录按难度保存。重新挑战，只保留最高评价。", 12, colors.MUTED));
  }

  private void showDaily() {
    String day = Career.beijingDay(Instant.now().toString());
    displayedDay = day;
    page("每日任务", day + "  /  北京时间零点刷新");
    screen = "daily";
    LinearLayout wallet = card();
    wallet.addView(text("可用升级积分", 12, colors.MUTED));
    wallet.addView(FlightUi.bold(this, String.valueOf(career().balance()), 32, colors.ORANGE));
    for (DailyTask task : DailyTask.values()) {
      long progress = career().dailyProgress(task, day);
      boolean claimed = career().dailyClaimed(task, day);
      LinearLayout item = card();
      LinearLayout title = new LinearLayout(this);
      title.setGravity(Gravity.CENTER_VERTICAL);
      title.addView(FlightUi.icon(this, "tasks", claimed ? colors.MUTED : ACCENT, 24));
      TextView name = FlightUi.bold(this, "  " + task.label, 16, INK);
      title.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
      item.addView(title);
      item.addView(text("奖励 +" + task.reward + " 积分", 12, colors.GOLD));
      FlightUi.progress(item, (float) progress / task.target, claimed ? colors.MUTED : ACCENT);
      item.addView(
          text(
              Math.min(task.target, progress)
                  + " / "
                  + task.target
                  + "  ·  "
                  + (claimed ? "奖励已领取" : progress >= task.target ? "已完成，领取奖励" : "飞行结束后累计进度"),
              12,
              colors.MUTED));
      Button claim =
          FlightUi.addButton(
              item,
              claimed ? "已领取" : progress >= task.target ? "领取 " + task.reward + " 积分" : "任务尚未完成",
              true,
              () -> {
                if (!day.equals(Career.beijingDay(Instant.now().toString()))) {
                  showDaily();
                  toast("日期已更新，请查看新任务");
                  return;
                }
                try {
                  careerStore.claimDaily(task, day);
                  showDaily();
                } catch (IOException | IllegalStateException e) {
                  toast(e.getMessage());
                }
              });
      claim.setEnabled(careerStore != null && !claimed && progress >= task.target);
    }
    layout.addView(text("完整结算后才会累计任务进度。挑战任务包含限时、Boss、无道具和关卡玩法。", 12, colors.MUTED));
    button("刷新今日任务", this::showDaily);
  }

  private void showHangar() {
    page("战机机库", "选一架合拍的战机。升级可提升生命、火力与速度。");
    screen = "hangar";
    LinearLayout wallet = card();
    LinearLayout balance = new LinearLayout(this);
    balance.setGravity(Gravity.CENTER_VERTICAL);
    balance.addView(FlightUi.icon(this, "coin", colors.GOLD, 24));
    balance.addView(FlightUi.bold(this, "  " + career().balance() + " 积分", 22, colors.GOLD));
    wallet.addView(balance);
    wallet.addView(text("飞行得分可兑换等额积分 · 每架最高 Lv.5", 11, colors.MUTED));
    for (Loadout.Ship ship : Loadout.Ship.values()) {
      Loadout loadout = new Loadout(ship, career().level(ship));
      boolean chosen = ship == selectedShip;
      int color =
          ship == Loadout.Ship.FIREPOWER
              ? colors.ORANGE
              : ship == Loadout.Ship.DEFENSE ? colors.PURPLE : ACCENT;
      LinearLayout item = card();
      item.setPadding(0, 0, 0, 0);
      item.setClipToOutline(true);
      FrameLayout display = new FlightUi.ArtFrame(this, true);
      display.addView(FlightArtView.ship(this, ship), new FrameLayout.LayoutParams(-1, -1));
      TextView type =
          FlightUi.bold(
              this, "Lv." + loadout.level + "  /  " + (chosen ? "当前出战" : "待命"), 11, color);
      type.setPadding(dp(16), dp(12), dp(16), dp(8));
      display.addView(type);
      item.addView(display, new LinearLayout.LayoutParams(-1, dp(138)));
      LinearLayout detail = FlightUi.column(this);
      detail.setPadding(dp(16), dp(10), dp(16), dp(16));
      detail.addView(FlightUi.bold(this, ship.label, 20, INK));
      detail.addView(
          text(
              ship == Loadout.Ship.SPEED
                  ? "主动技能 · 疾风冲刺，短暂加速并免伤"
                  : ship == Loadout.Ship.FIREPOWER ? "主动技能 · 爆发射击，提升射速与伤害" : "主动技能 · 能量护盾，抵挡子弹与碰撞",
              11,
              colors.MUTED));
      statRow(
          detail,
          new String[] {
            String.valueOf(loadout.hp),
            String.valueOf(loadout.power),
            String.format(Locale.CHINA, "%.1f", loadout.speed)
          },
          new String[] {"生命", "火力", "速度 / 步"});
      Button select =
          FlightUi.addButton(
              detail,
              chosen ? "已选为出战战机" : "选择这架战机",
              chosen,
              () -> {
                selectedShip = ship;
                prefs.edit().putString("ship", ship.name()).apply();
                showHangar();
              });
      select.setEnabled(!chosen);
      int cost = career().upgradeCost(ship);
      Button upgrade =
          FlightUi.addButton(
              detail,
              cost == 0 ? "已达最高等级" : "升级 Lv." + (loadout.level + 1) + "  ·  " + cost + " 积分",
              false,
              () -> {
                if (careerStore == null) {
                  toast("生涯存档不可用");
                  return;
                }
                new AlertDialog.Builder(this)
                    .setTitle("升级战机")
                    .setMessage("使用 " + cost + " 积分，获得生命+12、火力+3、速度+1.2。")
                    .setPositiveButton(
                        "升级",
                        (d, w) -> {
                          try {
                            careerStore.upgrade(ship);
                            showHangar();
                          } catch (IOException | IllegalStateException e) {
                            toast(e.getMessage());
                          }
                        })
                    .setNegativeButton("再想想", null)
                    .show();
              });
      upgrade.setEnabled(careerStore != null && cost > 0 && career().balance() >= cost);
      item.addView(detail);
    }
    layout.addView(text("多人竞分统一使用 Lv.0 火力型战机，所有玩家从相同属性开始。", 12, colors.MUTED));
  }

  private void showAchievements() {
    page("成就与生涯", "把每次突破，留在你的飞行档案里。");
    screen = "achievements";
    LinearLayout summary = card();
    statRow(
        summary,
        new String[] {
          String.valueOf(career().completedGames()),
          String.valueOf(career().totalKills()),
          String.valueOf(career().balance())
        },
        new String[] {"完成对局", "累计击落", "可用积分"});
    for (String id : Career.ACHIEVEMENTS) {
      boolean unlocked = career().unlocked(id);
      LinearLayout item = card();
      LinearLayout row = new LinearLayout(this);
      row.setGravity(Gravity.CENTER_VERTICAL);
      row.addView(FlightUi.icon(this, "medal", unlocked ? colors.GOLD : colors.MUTED, 32));
      TextView label =
          FlightUi.bold(
              this, "  " + (unlocked ? "已解锁" : "未解锁"), 12, unlocked ? colors.GOLD : colors.MUTED);
      row.addView(label);
      item.addView(row);
      item.addView(FlightUi.bold(this, Career.title(id), 18, INK));
      String progress =
          id.equals("KILLS_100")
              ? "累计击落 " + Math.min(100, career().totalKills()) + " / 100"
              : "完成目标后解锁";
      item.addView(
          text(unlocked ? career().unlockedAt(id).replace('T', ' ') : progress, 12, colors.MUTED));
      if (id.equals("KILLS_100")) FlightUi.progress(item, career().totalKills() / 100f, ACCENT);
    }
    button("去机库看看", this::showHangar);
  }

  private void showFriends() {
    page("玩家与好友", "公开编号用于添加关注；好友榜包含自己和已关注玩家，无需对方确认。");
    screen = "friends";
    final int token = page;
    final String server = base;
    TextView profile = text("正在连接玩家身份……", 19, ACCENT);
    layout.addView(profile);
    button(
        "复制我的8位编号",
        () -> {
          String code = identity.get(server).optString("friendCode");
          if (code.isEmpty()) {
            toast("请先成功连接服务器");
            return;
          }
          ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
              .setPrimaryClip(android.content.ClipData.newPlainText("玩家编号", code));
          toast("编号已复制");
        });
    EditText friendCode = input("输入好友的8位玩家编号", "");
    friendCode.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    friendCode.setFilters(
        new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(8)});
    button(
        "添加关注",
        () -> {
          String code = friendCode.getText().toString().trim();
          if (!code.matches("[0-9]{8}")) {
            toast("请输入8位玩家编号");
            return;
          }
          identity.ensure(
              server,
              playerName,
              (data, error) -> {
                if (page != token) return;
                if (error != null) {
                  toast(error);
                  return;
                }
                network.request(
                    server,
                    "/api/friends",
                    NetworkClient.json("friendCode", code),
                    identity.token(server),
                    (r, e) -> {
                      if (page != token) return;
                      if (e != null) toast(e);
                      else showFriends();
                    });
              });
        });
    LinearLayout friends = new LinearLayout(this);
    friends.setOrientation(LinearLayout.VERTICAL);
    layout.addView(friends);
    identity.ensure(
        server,
        playerName,
        (data, error) -> {
          if (page != token) return;
          if (error != null) {
            profile.setText(error + "\n可在联网大厅设置服务器地址。");
            return;
          }
          network.request(
              server,
              "/api/me",
              null,
              identity.token(server),
              (me, problem) -> {
                if (page != token) return;
                if (problem != null) {
                  profile.setText(problem);
                  return;
                }
                profile.setText("我的玩家编号  " + me.optString("friendCode") + "\n身份按服务器保存，重开应用保持不变。");
              });
          network.request(
              server,
              "/api/friends",
              null,
              identity.token(server),
              (r, e) -> {
                if (page != token) return;
                if (e != null) {
                  friends.addView(text(e, 16, INK));
                  return;
                }
                JSONArray rows = r.optJSONArray("friends");
                if (rows == null || rows.length() == 0) friends.addView(text("尚未关注好友", 16, INK));
                if (rows != null)
                  for (int i = 0; i < rows.length(); i++) {
                    JSONObject friend = rows.optJSONObject(i);
                    friends.addView(
                        text(
                            friend.optString("name") + " · " + friend.optString("friendCode"),
                            17,
                            INK));
                    Button invite =
                        roomControl(
                            friends,
                            "邀请到当前房间",
                            () -> {
                              if (!inRoom
                                  || roomSnapshot == null
                                  || roomSnapshot.optBoolean("started")) {
                                toast("请先创建或加入一个等候房间");
                                return;
                              }
                              network.request(
                                  server,
                                  "/api/invites",
                                  NetworkClient.json(
                                      "friendId",
                                      friend.optString("id"),
                                      "roomCode",
                                      roomSnapshot.optString("code")),
                                  identity.token(server),
                                  (value, problem) -> {
                                    if (page == token)
                                      toast(problem == null ? "邀请已发送，请好友打开收到的邀请" : problem);
                                  });
                            });
                    invite.setEnabled(
                        inRoom && roomSnapshot != null && !roomSnapshot.optBoolean("started"));
                    Button row = FlightUi.button(this, "移除此好友关注", false, () -> {});
                    friends.addView(row);
                    row.setOnClickListener(
                        v ->
                            new AlertDialog.Builder(this)
                                .setMessage("移除此好友关注？")
                                .setPositiveButton(
                                    "移除",
                                    (d, w) ->
                                        network.request(
                                            server,
                                            "/api/friends/remove",
                                            NetworkClient.json(
                                                "friendCode", friend.optString("friendCode")),
                                            identity.token(server),
                                            (value, problem) -> {
                                              if (page != token) return;
                                              if (problem != null) toast(problem);
                                              else showFriends();
                                            }))
                                .setNegativeButton("取消", null)
                                .show());
                  }
              });
        });
    layout.addView(text("先创建或加入等候房间，再从好友列表发送邀请；好友在收到的邀请中点击即可入房。", 14, ACCENT));
    button("收到的房间邀请", this::showInvitations);
    if (inRoom)
      button(
          "返回当前房间",
          () -> {
            if (inRoom && roomSnapshot != null) {
              openRoomPage();
              roomEvent(roomSnapshot);
            } else showMenu();
          });
    button("查看好友榜", () -> showRanks(true));
    button("服务器设置", this::showNetwork);
    button(
        "重新建立服务器身份",
        () ->
            new AlertDialog.Builder(this)
                .setMessage("仅在服务器数据重置后使用。重新建立身份会获得新编号，原好友关系不会转移；本机战机和成就不受影响。继续？")
                .setPositiveButton(
                    "重新建立",
                    (d, w) -> {
                      identity.forget(server);
                      showFriends();
                    })
                .setNegativeButton("取消", null)
                .show());
    button("返回主菜单", this::showMenu);
  }

  private void showInvitations() {
    page("收到的房间邀请", "邀请有效期2分钟；手动刷新查看，点击接受即可加入。");
    screen = "invitations";
    final int token = page;
    final String server = base;
    LinearLayout list = new LinearLayout(this);
    list.setOrientation(LinearLayout.VERTICAL);
    layout.addView(list);
    identity.ensure(
        server,
        playerName,
        (profile, error) -> {
          if (page != token) return;
          if (error != null) {
            list.addView(text(error, 16, INK));
            return;
          }
          network.request(
              server,
              "/api/invites",
              null,
              identity.token(server),
              (data, problem) -> {
                if (page != token) return;
                if (problem != null) {
                  list.addView(text(problem, 16, INK));
                  return;
                }
                JSONArray rows = data.optJSONArray("invites");
                if (rows == null || rows.length() == 0) list.addView(text("暂无有效邀请", 17, INK));
                if (rows != null)
                  for (int i = 0; i < rows.length(); i++) {
                    JSONObject invitation = rows.optJSONObject(i);
                    list.addView(
                        text(
                            invitation.optString("senderName")
                                + " 邀请你加入房间 "
                                + invitation.optString("roomCode"),
                            17,
                            ACCENT));
                    roomControl(
                        list,
                        "接受并加入房间",
                        () -> {
                          Runnable accept =
                              () -> {
                                if (inRoom
                                    && roomSnapshot != null
                                    && roomSnapshot.optBoolean("started")) {
                                  toast("当前对局已开始，请先退出后再接受邀请");
                                  return;
                                }
                                connectRoom(
                                    "join",
                                    invitation.optString("roomCode"),
                                    selected,
                                    8,
                                    0,
                                    invitation.optString("id"));
                              };
                          if (inRoom)
                            new AlertDialog.Builder(this)
                                .setMessage("接受邀请将离开当前房间，是否继续？")
                                .setPositiveButton("接受", (d, w) -> accept.run())
                                .setNegativeButton("取消", null)
                                .show();
                          else accept.run();
                        });
                    roomControl(
                        list,
                        "忽略这条邀请",
                        () ->
                            network.request(
                                server,
                                "/api/invites/dismiss",
                                NetworkClient.json("inviteId", invitation.optString("id")),
                                identity.token(server),
                                (r, e) -> {
                                  if (page != token) return;
                                  if (e != null) toast(e);
                                  else showInvitations();
                                }));
                  }
              });
        });
    button("刷新邀请", this::showInvitations);
    button(
        inRoom ? "返回当前房间" : "返回主菜单",
        () -> {
          if (inRoom && roomSnapshot != null) {
            openRoomPage();
            roomEvent(roomSnapshot);
          } else showMenu();
        });
  }

  private void showRanks(boolean online) {
    page(online ? "在线排行榜" : "本地成绩",
        online ? "每人取最佳一局 · 本周按北京时间周一00:00起算"
            : "按玩法、难度排序 · 行末删除 · 点击记录可上传");
    screen = "ranks";
    // The page content becomes a ListView header, not a nested scrolling container.
    ScrollView scroll = (ScrollView) layout.getParent();
    LinearLayout shell = (LinearLayout) scroll.getParent();
    scroll.removeView(layout);
    shell.removeView(scroll);
    ListView rankList = new ListView(this);
    rankList.setTag("rank-list");
    rankList.setDivider(null);
    rankList.addHeaderView(layout, null, false);
    shell.addView(rankList, 0, new LinearLayout.LayoutParams(-1, 0, 1));
    TextView message = text("", 14, colors.MUTED);
    RankAdapter adapter = new RankAdapter(this, colors, online ? null : new RankAdapter.Actions() {
      public void delete(JSONObject record, Runnable onDeleted) {
        new AlertDialog.Builder(FlightActivity.this)
            .setMessage("确认删除这条本地成绩？")
            .setPositiveButton("删除", (dialog, which) -> {
              try {
                if (store == null) throw new IOException("成绩存储不可用");
                store.delete(record.optString("id"));
                onDeleted.run();
              } catch (IOException e) { toast("删除失败，记录已保留"); }
            })
            .setNegativeButton("取消", null).show();
      }
      public void upload(JSONObject record) {
        new AlertDialog.Builder(FlightActivity.this).setTitle("成绩记录")
            .setItems(new String[]{"上传在线排行榜"}, (dialog, which) -> FlightActivity.this.upload(record))
            .show();
      }
    });
    adapter.registerDataSetObserver(new android.database.DataSetObserver() {
      @Override public void onChanged() {
        if (!online) message.setText(store == null ? "成绩读取失败，请重新打开页面" :
            adapter.getCount() == 0 ? "暂无成绩，完成一局游戏后会自动保存" : "共 " + adapter.getCount() + " 条成绩");
      }
    });
    rankList.setAdapter(adapter);
    layout.addView(text("难度", 13, ACCENT));
    Spinner filter = difficulty();
    String[] modes = {"STANDARD", "TIMED", "BOSS_RUSH", "NO_PROPS", "MULTIPLAYER",
        "MULTI_TIMED_60", "MULTI_TIMED_120", "MULTI_TIMED_180", "MULTI_TIMED_300",
        "CAMPAIGN_1", "CAMPAIGN_2", "CAMPAIGN_3", "CAMPAIGN_4", "CAMPAIGN_5"};
    layout.addView(text("玩法", 13, ACCENT));
    Spinner modeFilter = spinner(Arrays.stream(modes).map(GameMode::boardLabel).toArray(String[]::new),
        Math.max(0, Arrays.asList(modes).indexOf(boardMode)));
    Spinner period = online ? spinner(new String[]{"全部时间", "本周"}, 0) : null;
    Spinner scope = online ? spinner(new String[]{"全服榜", "好友榜（含自己）"}, 0) : null;
    final int token = page;
    Runnable load = () -> {
      if (page != token || filter.getSelectedItemPosition() < 0
          || modeFilter.getSelectedItemPosition() < 0) return;
      Difficulty rankDifficulty = Difficulty.values()[filter.getSelectedItemPosition()];
      boardMode = modes[modeFilter.getSelectedItemPosition()];
      if (!online) {
        try {
          adapter.replace(store == null ? Collections.emptyList() : store.list(rankDifficulty, boardMode));
        } catch (IOException e) {
          adapter.replace(Collections.emptyList());
          message.setText("成绩读取失败，请重新打开页面");
        }
        return;
      }
      adapter.replace(Collections.emptyList());
      int request = ++rankRequest;
      final String server = base;
      final String query = "/api/scores?difficulty=" + rankDifficulty.name() + "&mode=" + boardMode
          + "&period=" + (period.getSelectedItemPosition() == 1 ? "week" : "all")
          + "&scope=" + (scope.getSelectedItemPosition() == 1 ? "friends" : "all");
      message.setText("正在获取排行榜……");
      identity.ensure(server, playerName, (profile, failure) -> {
        if (page != token || rankRequest != request) return;
        if (failure != null) { message.setText(failure + "\n可在联网大厅设置服务器地址。"); return; }
        network.request(server, query, null, identity.token(server), (data, error) -> {
          if (page != token || rankRequest != request) return;
          if (error != null) { message.setText(error); return; }
          JSONArray rows = data.optJSONArray("records");
          List<JSONObject> records = new ArrayList<>();
          if (rows != null) for (int i = 0; i < rows.length(); i++)
            if (rows.optJSONObject(i) != null) records.add(rows.optJSONObject(i));
          adapter.replace(records);
          message.setText(records.isEmpty() ? "暂无成绩" : data.isNull("myRank")
              ? "我尚未入榜 · 请上传该玩法与难度的成绩"
              : "我的名次：" + data.optInt("myRank") + " / " + data.optInt("totalPlayers")
                  + "  最佳：" + data.optInt("myBest") + "分");
        });
      });
    };
    AdapterView.OnItemSelectedListener refresh = new AdapterView.OnItemSelectedListener() {
      public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { load.run(); }
      public void onNothingSelected(AdapterView<?> parent) { }
    };
    filter.setOnItemSelectedListener(refresh);
    modeFilter.setOnItemSelectedListener(refresh);
    if (online) { period.setOnItemSelectedListener(refresh); scope.setOnItemSelectedListener(refresh); }
    button("刷新", load);
    if (online) {
      button("玩家与好友", this::showFriends);
      button("服务器设置", this::showNetwork);
    }
    layout.addView(message);
    TextView columns = text("排名        姓名 / 时间               分数" + (online ? "" : "    删除"), 12, ACCENT);
    columns.setPadding(0, dp(12), 0, 0);
    layout.addView(columns);
    load.run();
  }

  private void upload(JSONObject record) {
    final String server = base;
    identity.ensure(
        server,
        playerName,
        (profile, error) -> {
          if (error != null) {
            toast(error + "，本地记录保留");
            return;
          }
          try {
            JSONObject copy = new JSONObject(record.toString());
            copy.put("playerId", profile.optString("id"));
            copy.put("mode", GameMode.boardMode(copy.optString("mode")));
            network.request(
                server,
                "/api/scores",
                copy,
                identity.token(server),
                (data, problem) -> toast(problem == null ? "成绩上传成功" : problem + "，本地记录保留，可稍后重试"));
          } catch (JSONException e) {
            toast("成绩格式异常，未上传");
          }
        });
  }

  private void showNetwork() {
    network.close();
    multiplayer = false;
    inRoom = false;
    roomSnapshot = null;
    page("联网大厅", "双人对战 · 实时同步双方得分");
    screen = "network";
    LinearLayout intro = card();
    intro.addView(FlightUi.icon(this, "people", ACCENT, 30));
    intro.addView(FlightUi.bold(this, "约好朋友，一起起飞", 22, INK));
    intro.addView(text("默认双人不限时；双方阵亡后同时结算。也可设置多人或限时竞分。", 13, colors.MUTED));
    section("连接服务器", "同一个地址，才能相遇");
    LinearLayout address = card();
    address.addView(text("服务器地址", 12, colors.MUTED));
    endpoint = new EditText(this);
    endpoint.setHint("http://电脑局域网IP:8080");
    endpoint.setText(base);
    FlightUi.styleInput(endpoint);
    endpoint.setInputType(
        android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
    address.addView(endpoint);
    FlightUi.addButton(
        address,
        "测试并保存连接",
        false,
        () -> {
          if (!saveEndpoint()) return;
          network.request(
              base, "/health", null, (data, error) -> toast(error == null ? "服务器连接正常" : error));
        });
    address.addView(text("手机填写电脑的局域网 IP；Android 模拟器可使用 10.0.2.2。", 11, colors.MUTED));
    section("创建房间", "你来当房主");
    LinearLayout create = card();
    create.addView(text("难度", 12, colors.MUTED));
    Spinner diff = new Spinner(this);
    FlightUi.styleSpinner(diff, new String[] {"简单", "普通", "困难"});
    diff.setSelection(selected.ordinal());
    create.addView(diff);
    create.addView(text("人数上限", 12, colors.MUTED));
    Spinner capacity = new Spinner(this);
    FlightUi.styleSpinner(capacity, new String[] {"2人", "3人", "4人", "5人", "6人", "7人", "8人"});
    create.addView(capacity);
    create.addView(text("竞分时长", 12, colors.MUTED));
    Spinner duration = new Spinner(this);
    FlightUi.styleSpinner(duration, DURATION_LABELS);
    create.addView(duration);
    FlightUi.addButton(
        create,
        "创建房间    →",
        true,
        () -> {
          if (saveEndpoint())
            connectRoom(
                "create",
                "",
                Difficulty.values()[diff.getSelectedItemPosition()],
                capacity.getSelectedItemPosition() + 2,
                DURATIONS[duration.getSelectedItemPosition()],
                "");
        });
    section("加入房间", "输入朋友的房间号");
    LinearLayout join = card();
    roomCode = new EditText(this);
    roomCode.setHint("6位房间号");
    FlightUi.styleInput(roomCode);
    roomCode.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    roomCode.setFilters(
        new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(6)});
    join.addView(roomCode);
    FlightUi.addButton(
        join,
        "加入朋友的房间",
        false,
        () -> {
          String code = roomCode.getText().toString().trim();
          if (!code.matches("[0-9]{6}")) {
            toast("请输入6位房间号");
            return;
          }
          if (saveEndpoint()) connectRoom("join", code, selected, 8);
        });
    layout.addView(text("全员准备后，由房主开始对局。结束后可以留在原房间继续玩。", 12, colors.MUTED));
  }

  private boolean saveEndpoint() {
    try {
      base = NetworkClient.normalize(endpoint.getText().toString());
      prefs.edit().putString("server", base).apply();
      return true;
    } catch (IllegalArgumentException e) {
      toast(e.getMessage());
      return false;
    }
  }

  private Button roomControl(LinearLayout parent, String label, Runnable action) {
    return FlightUi.addButton(parent, label, false, action);
  }

  private void openRoomPage() {
    page("竞分房间", "至少2人全员准备后，由房主手动开局。成员或人数设置变化会清空准备；结算后可返回本房间。");
    screen = "room";
    ready = false;
    shownCapacity = -1;
    shownDuration = -1;
    roomInfo = text("正在连接……", 19, ACCENT);
    layout.addView(roomInfo);
    readyButton =
        button(
            "准备",
            () -> {
              ready = !ready;
              network.send(NetworkClient.json("type", "ready", "ready", ready));
              readyButton.setText(ready ? "取消准备" : "准备");
            });
    readyButton.setEnabled(false);
    hostControls = new LinearLayout(this);
    hostControls.setOrientation(LinearLayout.VERTICAL);
    layout.addView(hostControls);
    hostControls.setVisibility(View.GONE);
    hostControls.addView(text("房主管理", 19, ACCENT));
    capacityPicker = new Spinner(this);
    FlightUi.styleSpinner(capacityPicker, new String[] {"2人", "3人", "4人", "5人", "6人", "7人", "8人"});
    hostControls.addView(capacityPicker);
    durationPicker = new Spinner(this);
    FlightUi.styleSpinner(durationPicker, DURATION_LABELS);
    hostControls.addView(durationPicker);
    roomControl(
        hostControls,
        "更新人数与时长（清空准备）",
        () ->
            network.send(
                NetworkClient.json(
                    "type",
                    "configure",
                    "maxPlayers",
                    capacityPicker.getSelectedItemPosition() + 2,
                    "durationSeconds",
                    DURATIONS[durationPicker.getSelectedItemPosition()])));
    startRoomButton =
        roomControl(
            hostControls, "全员准备后开始游戏", () -> network.send(NetworkClient.json("type", "start")));
    startRoomButton.setEnabled(false);
    kickList = new LinearLayout(this);
    kickList.setOrientation(LinearLayout.VERTICAL);
    hostControls.addView(kickList);
    button("从好友列表邀请入房", this::showFriends);
    button("离开房间", this::showMenu);
  }

  private static int durationIndex(int seconds) {
    for (int i = 0; i < DURATIONS.length; i++) if (DURATIONS[i] == seconds) return i;
    return 0;
  }

  private void connectRoom(String action, String code, Difficulty diff, int capacity) {
    connectRoom(action, code, diff, capacity, 0, "");
  }

  private void connectRoom(
      String action, String code, Difficulty diff, int capacity, int duration, String inviteId) {
    network.close();
    roomSnapshot = null;
    inRoom = false;
    openRoomPage();
    final int view = page;
    final String server = base;
    identity.ensure(
        server,
        playerName,
        (profile, failure) -> {
          if (page != view || !screen.equals("room")) return;
          if (failure != null) {
            roomInfo.setText(failure);
            return;
          }
          network.connect(
              server,
              NetworkClient.json(
                  "type",
                  action,
                  "code",
                  code,
                  "name",
                  playerName,
                  "difficulty",
                  diff.name(),
                  "maxPlayers",
                  capacity,
                  "durationSeconds",
                  duration,
                  "inviteId",
                  inviteId,
                  "token",
                  identity.token(server)),
              new NetworkClient.Events() {
                public void event(JSONObject message) {
                  roomEvent(message);
                }

                public void disconnected(String reason) {
                  onRoomDisconnected(reason);
                }
              });
        });
  }

  private void onRoomDisconnected(String reason) {
    inRoom = false;
    roomSnapshot = null;
    if (multiplayer && game != null && screen.equals("game")) {
      multiplayer = false;
      showResult("对局中止", reason);
    } else if (screen.equals("result")) {
      toast(reason + "，原房间连接已关闭");
    } else {
      showMenu();
      toast(reason);
    }
  }

  private void startRoomBattle(JSONObject message) {
    if (!inRoom || screen.equals("game")) return;
    String id = message.optString("matchId");
    int duration = message.optInt("durationSeconds");
    Difficulty difficulty;
    try {
      difficulty = Difficulty.valueOf(message.optString("difficulty"));
    } catch (IllegalArgumentException invalidDifficulty) {
      difficulty = null;
    }
    if (id.isEmpty() || difficulty == null || DURATIONS[durationIndex(duration)] != duration) {
      network.close();
      onRoomDisconnected("服务器返回了无效的开局信息");
      return;
    }
    matchId = id;
    matchDurationSeconds = duration;
    long remaining = Math.max(0, message.optLong("endsAt") - message.optLong("serverNow"));
    matchEndElapsed = duration > 0
        ? android.os.SystemClock.elapsedRealtime() + Math.min(duration * 1000L, remaining)
        : 0;
    startGame(difficulty, true);
  }

  private void roomEvent(JSONObject m) {
    String type = m.optString("type");
    if (type.equals("hello")) selfId = m.optString("id");
    else if (type.equals("error")) {
      toast(m.optString("message"));
      if (screen.equals("room") && !inRoom) roomInfo.setText(m.optString("message"));
    } else if (type.equals("room")) {
      roomSnapshot = m;
      inRoom = true;
      JSONArray players = m.optJSONArray("players");
      boolean host = m.optString("hostId").equals(selfId);
      int count = players == null ? 0 : players.length(), active = 0, myRank = 0;
      StringBuilder description =
          new StringBuilder(
              "房间号  "
                  + m.optString("code")
                  + "\n难度  "
                  + m.optString("difficulty")
                  + "  人数 "
                  + count
                  + "/"
                  + m.optInt("maxPlayers", 8)
                  + "\n时长 "
                  + DURATION_LABELS[durationIndex(m.optInt("durationSeconds"))]
                  + "\n");
      if (players != null)
        for (int i = 0; i < count; i++) {
          JSONObject p = players.optJSONObject(i);
          if (p == null) continue;
          boolean mine = p.optString("id").equals(selfId);
          description
              .append("\n")
              .append(p.optString("name"))
              .append(mine ? "（我）" : "")
              .append(p.optString("id").equals(m.optString("hostId")) ? "[房主]" : "")
              .append(p.optBoolean("ready") ? " · 已准备" : " · 未准备");
          if (mine) {
            ready = p.optBoolean("ready");
            myRank = p.optInt("rank");
          }
          if (!p.optBoolean("finished")) active++;
          if (screen.equals("game") && liveScores != null && i < liveScores.length) {
            String state =
                p.optBoolean("forfeited") ? "弃权" : p.optBoolean("finished") ? "结束" : "战斗中";
            liveScores[i].setText(
                (p.optBoolean("forfeited") ? "—" : String.valueOf(p.optInt("rank")))
                    + " "
                    + p.optString("name")
                    + (mine ? "(我)" : "")
                    + " "
                    + p.optInt("score")
                    + "分·"
                    + state);
            liveScores[i].setTextColor(mine ? ACCENT : INK);
          }
        }
      if (screen.equals("room")) {
        roomInfo.setText(description);
        readyButton.setEnabled(true);
        readyButton.setText(ready ? "取消准备" : "准备");
        hostControls.setVisibility(host ? View.VISIBLE : View.GONE);
        if (host) {
          int capacity = m.optInt("maxPlayers", 8);
          if (shownCapacity != capacity) {
            shownCapacity = capacity;
            capacityPicker.setSelection(capacity - 2);
          }
          int seconds = m.optInt("durationSeconds");
          if (shownDuration != seconds) {
            shownDuration = seconds;
            durationPicker.setSelection(durationIndex(seconds));
          }
          boolean allReady = count >= 2;
          kickList.removeAllViews();
          if (players != null)
            for (int i = 0; i < count; i++) {
              JSONObject p = players.optJSONObject(i);
              if (p == null) continue;
              allReady &= p.optBoolean("ready");
              if (!p.optString("id").equals(selfId) && !p.optBoolean("ready"))
                roomControl(
                    kickList,
                    "移除未准备玩家：" + p.optString("name"),
                    () ->
                        network.send(
                            NetworkClient.json("type", "kick", "playerId", p.optString("id"))));
            }
          startRoomButton.setEnabled(allReady);
        }
      }
      if (screen.equals("game") && gameView != null) {
        if (liveScores != null)
          for (int i = count; i < liveScores.length; i++) liveScores[i].setText("");
        gameView.opponent = "当前第" + myRank + "/" + count + "名 · " + active + "人仍在战斗";
        if (game.isOver()) {
          if (matchDurationSeconds == 0) status.setText("本局已结束，等待剩余" + active + "人完成……");
          gameView.drawFrame();
        }
      }
    } else if (type.equals("start")) {
      startRoomBattle(m);
    } else if (type.equals("time_up")) {
      if (multiplayer && screen.equals("game") && m.optString("matchId").equals(matchId))
        finalTimedState();
    } else if (type.equals("notice")) {
      toast(m.optString("message"));
    } else if (type.equals("result")) {
      settleRoomBattle(m);
    } else if (type.equals("kicked")) {
      inRoom = false;
      roomSnapshot = null;
      network.close();
      if (!screen.equals("result")) showMenu();
      toast(m.optString("message"));
    } else if (type.equals("aborted")) {
      inRoom = false;
      roomSnapshot = null;
      network.close();
      if (multiplayer && game != null) {
        multiplayer = false;
        showResult("对局中止", m.optString("message"));
      } else {
        showMenu();
        toast(m.optString("message"));
      }
    }
  }

  private void settleRoomBattle(JSONObject message) {
    if (!multiplayer || !screen.equals("game") || !matchId.equals(message.optString("matchId"))) {
      return;
    }
    JSONArray players = message.optJSONArray("players");
    int place = 0, winners = 0, ownScore = -1;
    if (players != null) {
      for (int i = 0; i < players.length(); i++) {
        JSONObject player = players.optJSONObject(i);
        if (player == null || player.optBoolean("forfeited")) continue;
        int rank = player.optInt("rank");
        if (rank == 1) winners++;
        if (player.optString("id").equals(selfId)) {
          place = rank;
          ownScore = player.optInt("score", -1);
        }
      }
    }
    if (place < 1 || ownScore < 0) {
      network.close();
      onRoomDisconnected("服务器返回了无效的结算信息");
      return;
    }
    finalRankings = players;
    if (gameView != null) gameView.stop();
    game.finishCompetition(ownScore);
    saveCurrent();
    String title = place == 1 ? (winners > 1 ? "并列第一" : "竞分获胜") : "竞分结束 · 第" + place + "名";
    showResult(title, matchDurationSeconds > 0 ? "统一倒计时结束，以下为本局排名" : "全员已结束，以下为本局完整排名");
  }

  private void confirmLeave() {
    new AlertDialog.Builder(this)
        .setMessage("离开后其他玩家继续；未完成的对局按弃权处理。是否离开？")
        .setPositiveButton(
            "离开",
            (d, w) -> {
              network.close();
              showMenu();
            })
        .setNegativeButton("取消", null)
        .show();
  }

  @Override
  public void onBackPressed() {
    handleBack();
  }

  private void handleBack() {
    if (screen.equals("game") && multiplayer) confirmLeave();
    else if (screen.equals("game")) {
      if (!paused && !game.isOver()) togglePause();
      new AlertDialog.Builder(this)
          .setMessage("退出当前任务？")
          .setPositiveButton("退出", (d, w) -> showMenu())
          .setNegativeButton("取消", null)
          .show();
    } else if ((screen.equals("friends") || screen.equals("invitations"))
        && inRoom
        && roomSnapshot != null) {
      openRoomPage();
      roomEvent(roomSnapshot);
    } else if (!screen.equals("menu")) showMenu();
    else finish();
  }

  @Override
  protected void onPause() {
    resumed = false;
    super.onPause();
    if (multiplayer && screen.equals("game")) {
      network.close();
      inRoom = false;
      roomSnapshot = null;
      multiplayer = false;
      showResult("已退出竞分", "应用进入后台，已离开房间，其他玩家可继续");
    } else if (screen.equals("room")) {
      network.close();
      showMenu();
    } else if (screen.equals("result") && inRoom) {
      network.close();
      inRoom = false;
      roomSnapshot = null;
    } else if (inRoom) {
      network.close();
      inRoom = false;
      roomSnapshot = null;
      showMenu();
    } else if (gameView != null && !paused && !game.isOver()) togglePause();
    audio.pause();
  }

  @Override
  protected void onResume() {
    super.onResume();
    resumed = true;
    audio.bind();
    if (awaitingBattle) {
      awaitingBattle = false;
      try { if (store != null) store.close(); store = new ScoreStore(this); }
      catch (IOException e) { store = null; toast("成绩重新读取失败，请检查存档"); }
      try { careerStore = new CareerStore(this); }
      catch (IOException e) { careerStore = null; toast("进度重新读取失败，请检查存档"); }
      if (screen.equals("campaign")) showCampaign(); else showMenu();
    }
    if (screen.equals("game") && !multiplayer && gameView != null && game.isOver())
      gameView.start();
    if (screen.equals("daily") && !displayedDay.equals(Career.beijingDay(Instant.now().toString())))
      showDaily();
  }

  @Override
  protected void onDestroy() {
    stopGame();
    network.release();
    audio.release();
    if (store != null) store.close();
    super.onDestroy();
  }

  private void toast(String message) {
    if (!isFinishing() && !isDestroyed()) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
  }
}
