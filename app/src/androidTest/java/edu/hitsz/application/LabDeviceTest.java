package edu.hitsz.application;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.media.MediaPlayer;
import android.os.*;
import android.view.*;
import android.widget.*;
import edu.hitsz.aircraft.*;
import edu.hitsz.bullet.*;
import edu.hitsz.prop.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;

/** Runs only in the separate test APK. Controlled collisions are labeled test fixtures. */
public final class LabDeviceTest extends Instrumentation {
  private int checks;
  private final StringBuilder report = new StringBuilder();
  private MainActivity menu;
  private GameActivity battle;
  private final Map<String,Integer> sounds = new ConcurrentHashMap<>();
  private String lab5Endpoint;

  @Override public void onCreate(Bundle args) {
    super.onCreate(args);
    lab5Endpoint = args == null ? null : args.getString("lab5Endpoint");
    start();
  }
  @Override public void onStart() {
    Bundle result = new Bundle();
    try {
      exercise();
      result.putString("stream", "\nPASS: " + checks + " device checks\n" + report);
      finish(Activity.RESULT_OK, result);
    } catch (Throwable failure) {
      StringWriter trace = new StringWriter(); failure.printStackTrace(new PrintWriter(trace));
      result.putString("stream", "\nFAIL after " + checks + " checks\n" + report + trace);
      finish(1, result);
    }
  }
  private <T> T ui(Callable<T> action) throws Exception {
    Object[] box = new Object[2];
    runOnMainSync(() -> { try { box[0] = action.call(); } catch (Throwable e) { box[1] = e; } });
    if (box[1] != null) throw new RuntimeException((Throwable)box[1]);
    @SuppressWarnings("unchecked") T value = (T)box[0]; return value;
  }
  private Object field(Object object, String name) throws Exception {
    Class<?> type = object.getClass();
    while (type != null) {
      try { Field f = type.getDeclaredField(name); f.setAccessible(true); return f.get(object); }
      catch (NoSuchFieldException next) { type = type.getSuperclass(); }
    }
    throw new NoSuchFieldException(name);
  }
  private void check(boolean ok, String label) {
    if (!ok) throw new AssertionError(label);
    checks++; report.append("PASS ").append(label).append('\n');
  }
  private void await(Callable<Boolean> condition, String label) throws Exception {
    long until = SystemClock.uptimeMillis() + 6000;
    while (SystemClock.uptimeMillis() < until) {
      if (condition.call()) { check(true,label); return; }
      Thread.sleep(50);
    }
    check(false,label);
  }
  private View find(View view, String text) {
    if (view instanceof TextView && text.contentEquals(((TextView)view).getText())) return view;
    if (view instanceof ViewGroup) {
      ViewGroup group=(ViewGroup)view;
      for(int i=0;i<group.getChildCount();i++) { View found=find(group.getChildAt(i),text); if(found!=null)return found; }
    }
    return null;
  }
  private void click(Activity a,String text) throws Exception {
    ui(() -> { View v=find(a.getWindow().getDecorView(),text);
      while (v != null && !v.isClickable() && v.getParent() instanceof View parent) v = parent;
      if(v==null || !v.isEnabled() || !v.performClick()) throw new AssertionError("Control: "+text); return null; });
    waitForIdleSync();
  }
  private void screenshot(String name) throws Exception {
    Thread.sleep(150);
    Bitmap image=getUiAutomation().takeScreenshot();
    if(image==null)throw new AssertionError("Screenshot unavailable");
    File dir=new File(getTargetContext().getFilesDir(),"lab-device-evidence");dir.mkdirs();
    try(OutputStream out=new FileOutputStream(new File(dir,name+".png"))) { image.compress(Bitmap.CompressFormat.PNG,100,out); }
    image.recycle();
  }
  private long loops() {
    return Thread.getAllStackTraces().keySet().stream()
      .filter(t -> t.isAlive() && t.getName().equals("AircraftWar-GameLoop")).count();
  }
  private Game model() throws Exception { return (Game)ui(() -> field(battle,"game")); }
  private void exercise() throws Exception {
    menu=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    check(menu!=null,"MainActivity installed and launched on Android device");
    screenshot("menu");
    for(Difficulty difficulty:Difficulty.values()) {
      click(menu,difficulty.label);
      ui(() -> { ((EditText)field(menu,"nickname")).setText("LAB-DEVICE-TEST");
        ((Spinner)field(menu,"modePicker")).setSelection(GameMode.STANDARD.ordinal());
        ((Switch)find(menu.getWindow().getDecorView(),"音乐与音效")).setChecked(true);return null; });
      ActivityMonitor monitor=addMonitor(GameActivity.class.getName(),null,false);
      click(menu,"开始飞行    →");
      battle=(GameActivity)waitForMonitorWithTimeout(monitor,6000); removeMonitor(monitor);
      check(battle!=null,"Intent launches GameActivity: "+difficulty);
      Game game=model();
      check(game.difficulty==difficulty,"Difficulty extra reaches game: "+difficulty);
      check(ui(() -> (Boolean)field(battle,"sound")),"Sound extra reaches game: "+difficulty);
      await(() -> game.getFrame()>=30,"Worker advances game: "+difficulty);
      check(loops()==1,"Exactly one game loop: "+difficulty);
      synchronized(game) { check(!game.enemies.isEmpty(),"Enemies spawn and move: "+difficulty);
        check(!game.heroBullets.isEmpty(),"Automatic firing: "+difficulty); }
      screenshot("battle-"+difficulty.name().toLowerCase());
      if(difficulty==Difficulty.EASY) fullExercise(game);
      else { synchronized(game) {game.hero.setHp(0);} }
      await(() -> ui(() -> "result".equals(field(battle,"screen"))),"Death returns to result on main thread: "+difficulty);
      await(() -> loops()==0,"Game loop released after result: "+difficulty);
      screenshot("result-"+difficulty.name().toLowerCase());
      click(battle,"返回主菜单");
      await(() -> battle.isDestroyed(),"GameActivity finishes: "+difficulty);
      check(ui(() -> "menu".equals(field(menu,"screen"))),"Return to original menu: "+difficulty);
    }
    // Repeated menu/battle transitions exercise lifecycle independently of game-over fixtures.
    for(int i=0;i<10;i++) {
      ActivityMonitor monitor=addMonitor(GameActivity.class.getName(),null,false);
      click(menu,"开始飞行    →"); battle=(GameActivity)waitForMonitorWithTimeout(monitor,6000);removeMonitor(monitor);
      check(battle!=null,"Repeated start "+(i+1));
      await(() -> loops()==1,"One loop after repeated start "+(i+1));
      ui(() -> {battle.finish();return null;});
      await(() -> loops()==0,"No loop after repeated exit "+(i+1));
      await(() -> battle.isDestroyed(),"Destroyed repeated battle "+(i+1));
    }
    click(menu,"简单");
    ui(() -> { ((Switch)find(menu.getWindow().getDecorView(),"音乐与音效")).setChecked(false);return null; });
    ActivityMonitor monitor=addMonitor(GameActivity.class.getName(),null,false);
    click(menu,"开始飞行    →");battle=(GameActivity)waitForMonitorWithTimeout(monitor,6000);removeMonitor(monitor);
    check(battle!=null,"Muted battle launches");
    Thread.sleep(500);
    Object audio=ui(() -> field(battle,"audio"));
    check(ui(() -> field(audio,"music")==null),"Music switch off prevents BGM playback");
    check(!ui(() -> (Boolean)field(audio,"enabled")),"Sound switch disables short effects");
    ui(() -> {battle.finish();return null;});
    await(() -> battle.isDestroyed(),"Muted battle finishes");
    ui(() -> {menu.finish();return null;});
    menu=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    check(!ui(() -> (Boolean)field(menu,"sound")),"Sound setting persists across Activity relaunch");
    screenshot("menu-after-tests");
    lab4();
    if (lab5Endpoint != null) lab5();
    ui(() -> {menu.finish();return null;});
  }

  private void lab5() throws Exception {
    click(menu, "多人竞分");
    ui(() -> { ((EditText) field(menu, "endpoint")).setText(lab5Endpoint); return null; });
    click(menu, "创建房间    →");
    await(() -> ui(() -> field(menu, "roomSnapshot") != null), "Android creates a room through WebSocket");
    JSONObject room = ui(() -> (JSONObject) field(menu, "roomSnapshot"));
    check(room.getInt("maxPlayers") == 2 && room.getInt("durationSeconds") == 0,
        "Default match is two-player and ends on deaths");

    NetworkClient peer = new NetworkClient();
    AtomicReference<JSONObject> peerRoom = new AtomicReference<>();
    AtomicReference<JSONObject> peerResult = new AtomicReference<>();
    try {
      ui(() -> {
        peer.connect(lab5Endpoint, NetworkClient.json("type", "join", "name", "实验五对手",
            "code", room.getString("code")), new NetworkClient.Events() {
          public void event(JSONObject message) {
            switch (message.optString("type")) {
              case "room" -> peerRoom.set(message);
              case "result" -> peerResult.set(message);
            }
          }
          public void disconnected(String reason) {}
        });
        return null;
      });
      await(() -> peerRoom.get() != null && peerRoom.get().getJSONArray("players").length() == 2,
          "Second WebSocket client joins the Android player's room");
      click(menu, "准备");
      ui(() -> { peer.send(NetworkClient.json("type", "ready", "ready", true)); return null; });
      await(() -> ui(() -> ((Button) field(menu, "startRoomButton")).isEnabled()),
          "Host can start once both players are ready");
      click(menu, "全员准备后开始游戏");
      await(() -> ui(() -> "game".equals(field(menu, "screen"))), "Android enters network battle");
      await(() -> peerRoom.get().optBoolean("started"), "Peer receives start snapshot");
      String match = peerRoom.get().getString("matchId");
      String androidPlayer = ui(() -> (String) field(menu, "selfId"));
      Game game = ui(() -> (Game) field(menu, "game"));
      synchronized (game) {
        game.enemies.add(new MobEnemy(200, 200, 0, 0, 20));
        game.heroBullets.add(new HeroBullet(200, 200, 0, 0, 30));
      }
      await(() -> playerState(peerRoom.get(), androidPlayer).getInt("score") > 0,
          "Android collision score reaches the peer before match ends");
      ui(() -> {
        peer.send(NetworkClient.json("type", "state", "matchId", match, "seq", 1,
            "score", 370, "hp", 80, "finished", false));
        return null;
      });
      await(() -> ui(() -> Arrays.stream((TextView[]) field(menu, "liveScores"))
          .anyMatch(view -> view.getText().toString().contains("370分"))),
          "Peer score appears on the Android battle HUD");
      synchronized (game) { game.hero.setHp(0); }
      await(() -> playerState(peerRoom.get(), androidPlayer).optBoolean("finished"),
          "Android death reaches the peer");
      check(peerResult.get() == null && ui(() -> "game".equals(field(menu, "screen"))),
          "First death leaves the match open");
      ui(() -> {
        peer.send(NetworkClient.json("type", "state", "matchId", match, "seq", 2,
            "score", 420, "hp", 0, "finished", true));
        return null;
      });
      await(() -> peerResult.get() != null && ui(() -> "result".equals(field(menu, "screen"))),
          "Second death settles both clients");
      JSONArray rankings = ui(() -> (JSONArray) field(menu, "finalRankings"));
      check(rankings.toString().equals(peerResult.get().getJSONArray("players").toString()),
          "Both clients receive identical final scores and ranks");
      check(ui(() -> (Boolean) field(menu, "saved")), "Final Android score is saved locally");
      String recordId = ui(() -> (String) field(menu, "recordId"));
      click(menu, "上传本局成绩");
      AtomicReference<JSONObject> board = new AtomicReference<>();
      await(() -> {
        ui(() -> {
          peer.request(lab5Endpoint, "/api/scores?difficulty=" + game.difficulty.name()
              + "&mode=MULTIPLAYER", null, (data, error) -> { if (data != null) board.set(data); });
          return null;
        });
        JSONObject data = board.get();
        if (data == null) return false;
        JSONArray records = data.getJSONArray("records");
        for (int i = 0; i < records.length(); i++) {
          if (recordId.equals(records.getJSONObject(i).optString("id"))) return true;
        }
        return false;
      }, "Android uploads the completed score to the HTTP leaderboard");
    } finally {
      ui(() -> { peer.release(); return null; });
    }
  }

  private static JSONObject playerState(JSONObject room, String playerId) throws Exception {
    JSONArray players = room.getJSONArray("players");
    for (int i = 0; i < players.length(); i++) {
      JSONObject player = players.getJSONObject(i);
      if (playerId.equals(player.getString("id"))) return player;
    }
    throw new AssertionError("Player missing from room snapshot");
  }

  private void lab4() throws Exception {
    String prefix = "lab4-" + UUID.randomUUID();
    String[] ids = {prefix + "-high", prefix + "-low"};
    try (ScoreDao dao = new ScoreStore(getTargetContext())) {
      for (int i = 0; i < ids.length; i++) dao.add(NetworkClient.json("id", ids[i], "name", "实验四测试 " + (i + 1),
          "score", 980 - i * 100, "difficulty", "EASY", "mode", "STANDARD", "time", "2026-11-25T10:00:00Z"));
      check(getTargetContext().getDatabasePath("rank.db").isFile(), "SQLite database exists in app sandbox");
      try {
        ui(() -> {
          Method show = FlightActivity.class.getDeclaredMethod("showRanks", boolean.class);
          show.setAccessible(true); show.invoke(menu, false); return null;
        });
        waitForIdleSync();
        ListView list = ui(() -> menu.getWindow().getDecorView().findViewWithTag("rank-list"));
        check(list != null, "Ranking uses native ListView");
        RankAdapter adapter = ui(() -> (RankAdapter)((HeaderViewListAdapter)list.getAdapter()).getWrappedAdapter());
        check(adapter != null, "Ranking uses custom BaseAdapter");
        int position = ui(() -> {
          for(int i=0;i<adapter.getCount();i++) if(ids[0].equals(adapter.getItem(i).optString("id"))) return i;
          return -1;
        });
        check(position >= 0, "Saved score appears in ranking");
        check(ui(() -> {
          for(int i=1;i<adapter.getCount();i++) if(adapter.getItem(i-1).optInt("score") < adapter.getItem(i).optInt("score"))return false;
          return true;
        }), "Scores sorted descending");
        ui(() -> {list.setSelection(Math.max(0, position)); return null;});
        waitForIdleSync(); screenshot("lab4-ranking");
        int count = ui(adapter::getCount);
        ui(() -> {View row=adapter.getView(position,null,list); ((ViewGroup)row).getChildAt(3).performClick(); return null;});
        waitForIdleSync(); screenshot("lab4-delete");
        android.view.accessibility.AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
        boolean clicked = false;
        for(android.view.accessibility.AccessibilityNodeInfo node:root.findAccessibilityNodeInfosByText("删除")) {
          if("删除".contentEquals(node.getText()) && node.isClickable()) {
            clicked=node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK); break;
          }
        }
        check(clicked, "Delete confirmation button works");
        await(() -> ui(adapter::getCount)==count-1, "Adapter refreshes after deletion");
        check(dao.list(Difficulty.EASY).stream().noneMatch(r -> ids[0].equals(r.optString("id"))), "Deletion is persisted in SQLite");
        ui(() -> {menu.finish();return null;});
        menu=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try(ScoreDao reopened=new ScoreStore(getTargetContext())) {
          check(reopened.list(Difficulty.EASY).stream().anyMatch(r -> ids[1].equals(r.optString("id"))), "Saved score survives Activity relaunch");
          check(reopened.list(Difficulty.EASY).stream().noneMatch(r -> ids[0].equals(r.optString("id"))), "Deleted score stays deleted after relaunch");
        }
      } finally { for(String id:ids) dao.delete(id); }
    }
  }
  private void fullExercise(Game game) throws Exception {
    GameView view=(GameView)ui(() -> field(battle,"gameView"));
    AudioEngine audio=(AudioEngine)ui(() -> field(battle,"audio"));
    await(() -> ui(() -> field(audio,"music")!=null && ((MediaPlayer)field(audio,"music")).isPlaying()),"Normal BGM actively playing via MediaPlayer");
    await(() -> ui(() -> ((Set<?>)field(audio,"loaded")).size()==4),"All four SoundPool effects decoded on device");
    SoundPlayer.bind(name -> {sounds.merge(name,1,Integer::sum); audio.play(name);});
    int[] geometry=ui(() -> {int[] xy=new int[4]; view.getLocationOnScreen(xy); xy[2]=view.getWidth();xy[3]=view.getHeight();return xy;});
    float scale=Math.min(geometry[2]/512f,geometry[3]/768f);
    float left=geometry[0]+(geometry[2]-512*scale)/2,top=geometry[1]+(geometry[3]-768*scale)/2;
    long time=SystemClock.uptimeMillis();
    MotionEvent down=MotionEvent.obtain(time,time,MotionEvent.ACTION_DOWN,left+400*scale,top+600*scale,0);
    sendPointerSync(down);down.recycle();
    MotionEvent move=MotionEvent.obtain(time,SystemClock.uptimeMillis(),MotionEvent.ACTION_MOVE,left+510*scale,top+760*scale,0);
    sendPointerSync(move);move.recycle();
    await(() -> {synchronized(game){return game.hero.getLocationX()>350;}},"Injected touch drag moves hero through actual View input");
    Thread.sleep(300);
    synchronized(game){check(game.hero.getLocationX()<=462 && game.hero.getLocationY()<=726,"Hero stays within logical boundaries");}
    MotionEvent up=MotionEvent.obtain(time,SystemClock.uptimeMillis(),MotionEvent.ACTION_UP,left+510*scale,top+760*scale,0);sendPointerSync(up);up.recycle();
    screenshot("touch");
    click(battle,"暂停");
    int frame=game.getFrame();Thread.sleep(250);
    check(frame==game.getFrame(),"Pause freezes game time");
    check(ui(() -> !((MediaPlayer)field(audio,"music")).isPlaying()),"Pause stops BGM");
    screenshot("paused");click(battle,"继续");
    final int pausedFrame=frame;
    await(() -> game.getFrame()>pausedFrame,"Continue resumes game loop");
    getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME);
    await(() -> ui(() -> (Boolean)field(battle,"paused")),"Home automatically pauses game");
    frame=game.getFrame();Thread.sleep(200);check(frame==game.getFrame(),"No game time advances in background");
    getTargetContext().startActivity(new Intent(getTargetContext(),GameActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    waitForIdleSync();Thread.sleep(200);click(battle,"继续");
    SoundPlayer.bind(name -> {sounds.merge(name,1,Integer::sum); audio.play(name);});
    int score;
    synchronized(game){game.enemies.clear();game.enemyBullets.clear();score=game.getScore();
      game.enemies.add(new MobEnemy(200,200,0,0,20));game.heroBullets.add(new HeroBullet(200,200,0,0,30));}
    final int before=score;
    await(() -> game.getScore()>before,"Controlled fixture: hit destroys enemy and awards score");
    await(() -> sounds.getOrDefault("bullet_hit",0)>0,"Hero bullet hit dispatches real audio event");
    int hits=sounds.getOrDefault("bullet_hit",0),hp;
    synchronized(game){hp=game.hero.getHp();game.enemyBullets.add(new EnemyBullet(game.hero.getLocationX(),game.hero.getLocationY(),0,0,1));}
    final int initialHp=hp, initialHits=hits;
    await(() -> {synchronized(game){return game.hero.getHp()<initialHp;}},"Enemy bullet collision damages hero");
    await(() -> sounds.getOrDefault("bullet_hit",0)>initialHits,"Enemy bullet hit dispatches real audio event");
    synchronized(game){game.enemies.clear();game.enemies.add(new MobEnemy(200,900,0,5,20));}
    await(() -> {synchronized(game){return game.enemies.stream().noneMatch(e -> e.getLocationY()>800);}},"Offscreen enemy is removed");
    synchronized(game){game.enemies.add(new BossEnemy(256,110,0,0,500));}
    await(() -> ui(() -> (Integer)field(audio,"musicId")==edu.hitsz.aircraftwar.R.raw.bgm_boss && ((MediaPlayer)field(audio,"music")).isPlaying()),"Boss BGM replaces normal BGM and plays");
    synchronized(game){game.enemies.clear();}
    await(() -> ui(() -> (Integer)field(audio,"musicId")==edu.hitsz.aircraftwar.R.raw.bgm && ((MediaPlayer)field(audio,"music")).isPlaying()),"Normal BGM resumes after Boss removal");
    synchronized(game){game.props.add(PropFactory.createProp("BLOOD",game.hero.getLocationX(),game.hero.getLocationY(),0,0,game));}
    await(() -> sounds.getOrDefault("get_supply",0)>0,"Supply collision dispatches audio event");
    synchronized(game){game.props.add(PropFactory.createProp("BOMB",game.hero.getLocationX(),game.hero.getLocationY(),0,0,game));}
    await(() -> sounds.getOrDefault("bomb_explosion",0)>0,"Bomb collision dispatches audio event");
    synchronized(game){game.hero.setHp(0);}
    await(() -> sounds.getOrDefault("game_over",0)>0,"Game-over dispatches audio event");
  }
}
