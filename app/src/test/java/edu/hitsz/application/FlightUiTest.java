package edu.hitsz.application;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

/** User-flow checks and previews rendered by Android's native graphics, not HTML mockups. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class FlightUiTest {
  private ActivityController<? extends FlightActivity> controller;
  private FlightActivity activity;
  private ActivityController<? extends FlightActivity> menuController;

  @Before
  public void open() {
    RuntimeEnvironment.getApplication()
        .getSharedPreferences("settings", 0)
        .edit()
        .clear()
        .putBoolean("sound", false)
        .apply();
    controller = Robolectric.buildActivity(MainActivity.class).setup();
    activity = controller.get();
    layout(786, 1704);
  }

  @After
  public void close() {
    if (controller != null) controller.pause().stop().destroy();
    if (menuController != null) menuController.destroy();
  }

  private View root() {
    return activity.getWindow().getDecorView();
  }

  private void layout(int w, int h) {
    root()
        .measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
    root().layout(0, 0, w, h);
    Shadows.shadowOf(Looper.getMainLooper()).idle();
  }

  private void call(String name) throws Exception {
    Method m = FlightActivity.class.getDeclaredMethod(name);
    m.setAccessible(true);
    m.invoke(activity);
    layout(786, 1704);
  }

  private Object field(String name) throws Exception {
    Field f = FlightActivity.class.getDeclaredField(name);
    f.setAccessible(true);
    return f.get(activity);
  }

  @Test
  public void malformedRoomStartReturnsToMenu() throws Exception {
    call("openRoomPage");
    Method event = FlightActivity.class.getDeclaredMethod("roomEvent", org.json.JSONObject.class);
    event.setAccessible(true);
    event.invoke(activity, NetworkClient.json("type", "room", "code", "123456"));
    assertEquals(true, field("inRoom"));
    event.invoke(activity, NetworkClient.json("type", "start", "matchId", "test", "difficulty", "INVALID"));
    assertEquals("menu", field("screen"));
    assertEquals(false, field("inRoom"));
  }

  @Test
  public void interruptedMatchCannotSaveOrUploadTheLocalScore() throws Exception {
    call("openRoomPage");
    Method event = FlightActivity.class.getDeclaredMethod("roomEvent", org.json.JSONObject.class);
    event.setAccessible(true);
    event.invoke(activity, NetworkClient.json("type", "room", "code", "123456"));
    event.invoke(activity, NetworkClient.json("type", "start", "matchId", "test",
        "difficulty", "NORMAL"));
    Game game = (Game) field("game");
    game.finishCompetition(420);
    event.invoke(activity, NetworkClient.json("type", "aborted", "message", "连接中断"));
    layout(786, 1704);

    assertEquals("result", field("screen"));
    assertNotNull(find(root(), "420"));
    assertNull(find(root(), "保存成绩与进度"));
    assertNull(find(root(), "上传本局成绩"));
    call("saveCurrent");
    assertTrue(((ScoreDao) field("store")).list(Difficulty.NORMAL, "MULTIPLAYER").isEmpty());
  }

  private View find(View v, String label) {
    if (v.getContentDescription() != null && label.contentEquals(v.getContentDescription()))
      return v;
    if (v instanceof TextView && label.contentEquals(((TextView) v).getText())) return v;
    if (v instanceof ViewGroup)
      for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
        View found = find(((ViewGroup) v).getChildAt(i), label);
        if (found != null) return found;
      }
    return null;
  }

  private void click(String label) throws Exception {
    View v = find(root(), label);
    assertNotNull("Missing control: " + label, v);
    while (!v.isClickable() && v.getParent() instanceof View) v = (View) v.getParent();
    assertTrue("Disabled control: " + label, v.isEnabled());
    assertTrue("Not clickable: " + label, v.performClick());
    android.content.Intent launch = Shadows.shadowOf(activity).getNextStartedActivity();
    if (launch != null) {
      assertEquals(GameActivity.class.getName(), launch.getComponent().getClassName());
      menuController = controller;
      menuController.pause().stop();
      controller = Robolectric.buildActivity(GameActivity.class, launch).setup();
      activity = controller.get();
      // UI fixtures advance the model explicitly; loop concurrency has separate tests.
      ((GameView) field("gameView")).surfaceDestroyed(((GameView) field("gameView")).getHolder());
    }
    layout(786, 1704);
  }

  private void save(String name) throws Exception {
    File folder = new File("build/outputs/ui-previews");
    assertTrue(folder.isDirectory() || folder.mkdirs());
    Bitmap image =
        Bitmap.createBitmap(root().getWidth(), root().getHeight(), Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(image);
    root().draw(c);
    Object renderer = field("gameView");
    if (renderer instanceof GameView && ((GameView) renderer).getWidth() > 0) {
      GameView view = (GameView) renderer;
      int[] xy = new int[2];
      int[] origin = new int[2];
      view.getLocationInWindow(xy);
      root().getLocationInWindow(origin);
      c.save();
      c.translate(xy[0] - origin[0], xy[1] - origin[1]);
      c.clipRect(0, 0, view.getWidth(), view.getHeight());
      view.renderBattle(c, view.getWidth(), view.getHeight());
      c.restore();
    }
    try (FileOutputStream out =
        new FileOutputStream(
            new File(
                folder,
                (((FlightPalette) field("colors")).isDay ? "day-" : "night-") + name + ".png"))) {
      assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, out));
    }
    image.recycle();
  }

  @Test
  public void nicknameAndDifficultySurviveNavigation() throws Exception {
    ((EditText) field("nickname")).setText("蓝天飞行员");
    click("困难");
    click("机库");
    assertEquals("蓝天飞行员", activity.getSharedPreferences("settings", 0).getString("name", ""));
    assertEquals(Difficulty.HARD, field("selected"));
    click("基地");
    assertEquals("蓝天飞行员", ((EditText) field("nickname")).getText().toString());
    click("开始飞行    →");
    assertEquals(Difficulty.HARD, ((Game) field("game")).difficulty);
  }

  @Test
  public void lockedRoutesAndPauseRemainFunctional() throws Exception {
    click("航线");
    assertFalse(find(root(), "通关第1关后解锁").isEnabled());
    assertFalse(find(root(), "通关第4关后解锁").isEnabled());
    click("进入航线    →");
    Game game = (Game) field("game");
    assertEquals(1, game.campaignStage);
    assertEquals(GameMode.CAMPAIGN, game.mode);
    for (int frame = 0; frame < 60 && !game.isOver(); frame++) game.tick();
    click("暂停");
    assertEquals(true, field("paused"));
    assertFalse(((GameView) field("gameView")).isRunning());
    save("battle-paused");
    click("继续");
    assertEquals(false, field("paused"));
    assertTrue(((GameView) field("gameView")).isRunning());
    save("battle");
  }

  @Test
  public void resultRetainsScoreAndReplayActions() throws Exception {
    click("开始飞行    →");
    Game game = (Game) field("game");
    for (int frame = 0; frame < 120 && !game.isOver(); frame++) game.tick();
    game.finishCompetition(1230);
    Method result = FlightActivity.class.getDeclaredMethod("showResult", String.class, String.class);
    result.setAccessible(true);
    result.invoke(activity, "飞行结束", "界面测试数据，用于检查结算排版");
    layout(786, 1704);
    assertNotNull(find(root(), "1,230"));
    assertTrue(find(root(), "保存成绩与进度").isEnabled());
    assertTrue(find(root(), "再来一局（单机）").isEnabled());
    save("result");
    click("再来一局（单机）");
    assertFalse(((Game) field("game")).isOver());
  }

  @Test
  public void renderNativePages() throws Exception {
    save("home");
    click("航线");
    save("campaign");
    click("机库");
    save("hangar");
    click("基地");
    click("每日任务");
    save("daily");
    click("基地");
    click("多人竞分");
    save("network");
    call("showMenu");
    click("战绩");
    save("records");
  }

  @Test
  public void compactScreenAndLargeTextKeepControlsReadable() throws Exception {
    RuntimeEnvironment.setQualifiers("w360dp-h640dp-xhdpi");
    android.content.res.Configuration cfg =
        new android.content.res.Configuration(activity.getResources().getConfiguration());
    cfg.fontScale = 1.3f;
    activity.getResources().updateConfiguration(cfg, activity.getResources().getDisplayMetrics());
    call("showMenu");
    layout(720, 1280);
    save("home-compact-large-text");
    assertTrue(find(root(), "开始飞行    →").isEnabled());
    verifyButtons(root());
    click("白天");
    layout(720, 1280);
    save("home-compact-large-text");
    verifyButtons(root());
  }

  @Test
  public void themeSwitchPreservesChoicesAndSurvivesRelaunch() throws Exception {
    ((EditText) field("nickname")).setText("昼夜飞行员");
    click("困难");
    ((Spinner) field("modePicker")).setSelection(GameMode.TIMED.ordinal());
    Object progressStore = field("careerStore");
    click("白天");
    assertSame(FlightPalette.DAY, field("colors"));
    assertTrue(find(root(), "白天").isSelected());
    assertEquals("昼夜飞行员", ((EditText) field("nickname")).getText().toString());
    assertEquals(Difficulty.HARD, field("selected"));
    assertEquals(GameMode.TIMED, field("selectedMode"));
    assertSame(progressStore, field("careerStore"));
    android.app.AlertDialog dialog =
        new android.app.AlertDialog.Builder(activity)
            .setMessage("白天对话框")
            .setPositiveButton("好", null)
            .show();
    assertTrue(
        android.graphics.Color.luminance(
                ((TextView) dialog.findViewById(android.R.id.message)).getCurrentTextColor())
            < .1f);
    dialog.dismiss();
    controller.pause().stop().destroy();
    controller = Robolectric.buildActivity(MainActivity.class).setup();
    activity = controller.get();
    layout(786, 1704);
    assertSame(FlightPalette.DAY, field("colors"));
    assertEquals("昼夜飞行员", ((EditText) field("nickname")).getText().toString());
    assertEquals(Difficulty.HARD, field("selected"));
    assertEquals(GameMode.TIMED, field("selectedMode"));
    click("夜晚");
    assertSame(FlightPalette.NIGHT, field("colors"));
    android.app.AlertDialog nightDialog =
        new android.app.AlertDialog.Builder(activity)
            .setMessage("夜晚对话框")
            .setPositiveButton("好", null)
            .show();
    assertTrue(
        android.graphics.Color.luminance(
                ((TextView) nightDialog.findViewById(android.R.id.message)).getCurrentTextColor())
            > .8f);
    nightDialog.dismiss();
    controller.pause().stop().destroy();
    controller = Robolectric.buildActivity(MainActivity.class).setup();
    activity = controller.get();
    layout(786, 1704);
    assertSame(FlightPalette.NIGHT, field("colors"));
    assertTrue(find(root(), "夜晚").isSelected());
  }

  @Test
  public void renderDayPagesAndBattleUseLightPalette() throws Exception {
    click("白天");
    save("home");
    click("航线");
    save("campaign");
    click("机库");
    save("hangar");
    click("基地");
    click("每日任务");
    save("daily");
    click("基地");
    click("多人竞分");
    save("network");
    call("showMenu");
    click("战绩");
    save("records");
    click("基地");
    ((Spinner) field("modePicker")).setSelection(GameMode.STANDARD.ordinal());
    click("开始飞行    →");
    Game game = (Game) field("game");
    for (int frame = 0; frame < 60 && !game.isOver(); frame++) game.tick();
    save("battle");
    click("暂停");
    save("battle-paused");
    game.finishCompetition(1230);
    Method result = FlightActivity.class.getDeclaredMethod("showResult", String.class, String.class);
    result.setAccessible(true);
    result.invoke(activity, "飞行结束", "界面测试数据，用于检查白天结算排版");
    layout(786, 1704);
    save("result");
    assertSame(FlightPalette.DAY, field("colors"));
    assertEquals(
        FlightPalette.DAY.ORANGE, ((TextView) find(root(), "1,230")).getCurrentTextColor());
  }

  @Test
  public void textAndActionContrastAreReadableInBothPalettes() {
    for (FlightPalette p : new FlightPalette[] {FlightPalette.DAY, FlightPalette.NIGHT}) {
      for (int color : new int[] {p.INK, p.MUTED, p.CYAN, p.ORANGE, p.GOLD, p.PURPLE})
        assertContrast(color, p.CARD);
      assertContrast(p.MUTED, p.RAISED);
      assertContrast(p.ON_PRIMARY, p.PRIMARY);
      assertContrast(p.BG, p.CYAN);
    }
  }

  private void assertContrast(int foreground, int background) {
    double a = android.graphics.Color.luminance(foreground),
        b = android.graphics.Color.luminance(background);
    assertTrue(
        "Insufficient text contrast: "
            + Integer.toHexString(foreground)
            + " / "
            + Integer.toHexString(background),
        (Math.max(a, b) + .05) / (Math.min(a, b) + .05) >= 4.5);
  }

  private void verifyButtons(View v) {
    if (v instanceof Button && v.getWidth() > 0 && v.getHeight() > 0) {
      Button b = (Button) v;
      assertTrue(
          "Touch target too short: " + b.getText(), b.getHeight() >= FlightUi.dp(activity, 48));
      if (b.getLayout() != null)
        for (int i = 0; i < b.getLayout().getLineCount(); i++)
          assertTrue(
              "Clipped button label: " + b.getText(), b.getLayout().getEllipsisCount(i) == 0);
    }
    if (v instanceof ViewGroup)
      for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
        verifyButtons(((ViewGroup) v).getChildAt(i));
  }
}
