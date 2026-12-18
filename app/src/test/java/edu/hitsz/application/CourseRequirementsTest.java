package edu.hitsz.application;

import static org.junit.Assert.*;
import android.content.Intent;
import android.os.Looper;
import android.view.MotionEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(sdk = 35)
@LooperMode(LooperMode.Mode.PAUSED)
public class CourseRequirementsTest {
  private Object field(Object owner, String name) throws Exception {
    Field f = FlightActivity.class.getDeclaredField(name);
    f.setAccessible(true);
    return f.get(owner);
  }

  @Test public void intentCarriesDifficultyModeShipNameAndSound() throws Exception {
    for (Difficulty difficulty : Difficulty.values()) {
      Intent intent = GameActivity.intent(RuntimeEnvironment.getApplication(), difficulty,
          GameMode.TIMED, Loadout.Ship.DEFENSE, 1, "课程测试", false);
      ActivityController<GameActivity> c = Robolectric.buildActivity(GameActivity.class, intent).setup();
      try {
        GameActivity a = c.get();
        Game model = (Game) field(a, "game");
        assertEquals(difficulty, model.difficulty);
        assertEquals(GameMode.TIMED, model.mode);
        assertEquals(Loadout.Ship.DEFENSE, model.loadout.ship);
        assertEquals("课程测试", field(a, "playerName"));
        assertEquals(false, field(a, "sound"));
        assertEquals("game", field(a, "screen"));
      } finally { c.pause().stop().destroy(); }
    }
  }

  @Test public void invalidIntentDoesNotStartABattle() throws Exception {
    ActivityController<GameActivity> c = Robolectric.buildActivity(GameActivity.class,
        new Intent(RuntimeEnvironment.getApplication(), GameActivity.class)).setup();
    try { assertTrue(c.get().isFinishing()); assertNull(field(c.get(), "game")); }
    finally { c.pause().stop().destroy(); }
  }

  @Test public void returnReloadsCareerAndScoresWithoutLosingRecords() throws Exception {
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class).setup();
    MainActivity a = c.get();
    try {
      Method start = FlightActivity.class.getDeclaredMethod("startGame", Difficulty.class, boolean.class);
      start.setAccessible(true);
      start.invoke(a, Difficulty.HARD, false);
      Intent intent = Shadows.shadowOf(a).getNextStartedActivity();
      assertEquals(GameActivity.class.getName(), intent.getComponent().getClassName());
      assertEquals("HARD", intent.getStringExtra(GameActivity.EXTRA_DIFFICULTY));
      c.pause().stop();
      CareerStore store = new CareerStore(a);
      store.complete("intent-return-test", "STANDARD", Difficulty.HARD, 123,
          new BattleStats(), "2026-11-20T00:00:00Z");
      c.start().resume();
      assertEquals(store.get().balance(), ((CareerStore) field(a, "careerStore")).get().balance());
      assertEquals("menu", field(a, "screen"));
    } finally { c.pause().stop().destroy(); }
  }

  @Test public void workerTicksOffMainAndStopsAcrossSurfaceAndPause() throws Exception {
    Game game = new Game(Difficulty.EASY, new Random(1));
    game.enemyBullets.add(new edu.hitsz.bullet.EnemyBullet(256, 670, 0, 0, 1));
    CountDownLatch hit = new CountDownLatch(1);
    AtomicReference<Thread> tickThread = new AtomicReference<>();
    AtomicReference<Thread> callbackThread = new AtomicReference<>();
    SoundPlayer.Sink sink = name -> { tickThread.set(Thread.currentThread()); hit.countDown(); };
    SoundPlayer.bind(sink);
    GameView view = new GameView(RuntimeEnvironment.getApplication(), game, new GameView.Listener() {
      public void onStep(Game model) { callbackThread.set(Thread.currentThread()); }
      public void onGameOver() {}
    });
    try {
      view.layout(0, 0, 512, 768);
      view.start();
      view.surfaceCreated(view.getHolder());
      assertTrue("Worker did not tick", hit.await(3, TimeUnit.SECONDS));
      assertNotSame(Looper.getMainLooper().getThread(), tickThread.get());
      assertEquals("AircraftWar-GameLoop", tickThread.get().getName());
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
      while (callbackThread.get() == null && System.nanoTime() < end) {
        Shadows.shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10);
      }
      assertSame(Looper.getMainLooper().getThread(), callbackThread.get());
      MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 450, 200, 0);
      view.onTouchEvent(down); down.recycle();
      view.activateSkill();
      end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
      while (System.nanoTime() < end) {
        synchronized (game) { if (game.hero.getLocationX() > 256) break; }
        Thread.sleep(10);
      }
      synchronized (game) {
        assertTrue(game.hero.getLocationX() > 256);
        assertEquals(1, game.stats.skillUses);
      }
      view.stop();
      int frame = game.getFrame();
      Thread.sleep(100);
      assertEquals(frame, game.getFrame());
      assertFalse(tickThread.get().isAlive());
      view.start();
      view.surfaceDestroyed(view.getHolder());
      frame = game.getFrame();
      Thread.sleep(100);
      assertEquals(frame, game.getFrame());
      // Re-created Surface resumes exactly one loop when the Activity still wants to run.
      view.surfaceCreated(view.getHolder());
      end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
      while (game.getFrame() == frame && System.nanoTime() < end) Thread.sleep(10);
      assertTrue(game.getFrame() > frame);
      view.stop();
      assertFalse(view.isRunning());
    } finally { view.stop(); view.surfaceDestroyed(view.getHolder()); SoundPlayer.unbind(sink); }
  }

  @Test public void stopDiscardsQueuedEndCallback() throws Exception {
    Game game = new Game(Difficulty.EASY, new Random(1));
    game.hero.decreaseHp(game.hero.getHp());
    AtomicInteger ends = new AtomicInteger();
    GameView view = new GameView(RuntimeEnvironment.getApplication(), game, new GameView.Listener() {
      public void onStep(Game model) {}
      public void onGameOver() { ends.incrementAndGet(); }
    });
    try {
      view.start(); view.surfaceCreated(view.getHolder());
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
      while (!game.isOver() && System.nanoTime() < deadline) Thread.sleep(10);
      assertTrue(game.isOver());
      view.stop();
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      assertEquals(0, ends.get());
      view.start();
      deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
      while (ends.get() == 0 && System.nanoTime() < deadline) {
        Thread.sleep(10); Shadows.shadowOf(Looper.getMainLooper()).idle();
      }
      assertEquals(1, ends.get());
      view.drawFrame(); Thread.sleep(50);
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      assertEquals(1, ends.get());
    } finally { view.stop(); view.surfaceDestroyed(view.getHolder()); }
  }

  @Test public void destroyingSurfaceDoesNotDiscardCompletedBattle() throws Exception {
    Game game = new Game(Difficulty.EASY, new Random(1));
    game.hero.setHp(0);
    AtomicInteger ends = new AtomicInteger();
    GameView view = new GameView(RuntimeEnvironment.getApplication(), game, new GameView.Listener() {
      public void onStep(Game model) {}
      public void onGameOver() { ends.incrementAndGet(); }
    });
    try {
      view.start();
      view.surfaceCreated(view.getHolder());
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
      while (!game.isOver() && System.nanoTime() < deadline) Thread.sleep(10);
      assertTrue(game.isOver());
      view.surfaceDestroyed(view.getHolder());
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      assertEquals(1, ends.get());
    } finally { view.stop(); }
  }
}
