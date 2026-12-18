package edu.hitsz.application;

import android.content.Context;
import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.*;
import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.BossEnemy;
import edu.hitsz.basic.AbstractFlyingObject;
import java.util.HashMap;
import java.util.Map;

/** Surface drawing and fixed-step updates run on a worker; UI callbacks use the main Handler. */
public final class GameView extends SurfaceView implements SurfaceHolder.Callback, Runnable {
  public interface Listener {
    void onStep(Game game);

    void onGameOver();
  }

  private final Game game;
  private final FlightPalette colors;
  private final Listener listener;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  private final Map<String, Bitmap> bitmaps = new HashMap<>();
  private final RectF spriteBounds = new RectF();
  private final ColorFilter hitFlash = new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_ATOP);
  private final Typeface mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL);
  private final String background;
  private static final String[] CAMPAIGN_BACKGROUNDS = {"bg", "bg2", "bg3", "bg4", "bg5"};
  private int displayedScore = -1;
  private String scoreText = "";
  private volatile boolean surface, wanted, running, pausedOverlay;
  private boolean ended;
  private volatile long deadlineElapsed;
  private volatile int surfaceWidth, surfaceHeight;
  private Thread worker;
  private final java.util.concurrent.atomic.AtomicBoolean stepPending =
      new java.util.concurrent.atomic.AtomicBoolean();
  private final Runnable stepCallback = this::dispatchStep;
  private final Runnable gameOverCallback = this::dispatchGameOver;
  private int pointer = -1;
  public volatile String opponent = "";

  @Override
  public void run() {
    long next = SystemClock.uptimeMillis();
    while (running && surface) {
      boolean over;
      synchronized (game) {
        if (wanted && !game.isOver()
            && (deadlineElapsed == 0 || SystemClock.elapsedRealtime() < deadlineElapsed)) {
          game.tick();
        }
        over = game.isOver();
      }
      drawSurface();
      if (over) {
        if (wanted) handler.post(gameOverCallback);
        break;
      }
      if (wanted && stepPending.compareAndSet(false, true)) handler.post(stepCallback);
      if (!wanted || (deadlineElapsed > 0 && SystemClock.elapsedRealtime() >= deadlineElapsed)) break;
      next += Game.STEP_MS;
      long delay = next - SystemClock.uptimeMillis();
      // Keep a stable clock, but do not catch up a long suspension in a burst.
      if (delay < -3 * Game.STEP_MS) { next = SystemClock.uptimeMillis(); delay = 0; }
      try { if (delay > 0) Thread.sleep(delay); }
      catch (InterruptedException stopped) { break; }
    }
  }

  private void dispatchStep() {
    stepPending.set(false);
    if (!wanted || !surface) return;
    // This callback reads the model but never stops or joins the worker.
    synchronized (game) { listener.onStep(game); }
  }

  private void dispatchGameOver() {
    if (!wanted || ended) return;
    ended = true;
    listener.onGameOver();
  }

  public GameView(Context context, Game game, Listener listener) {
    super(context);
    this.game = game;
    background = game.mode == GameMode.CAMPAIGN
        ? CAMPAIGN_BACKGROUNDS[game.campaignStage - 1]
        : switch (game.difficulty) {
          case EASY -> "bg";
          case NORMAL -> "bg2";
          case HARD -> "bg3";
        };
    colors = FlightPalette.from(context);
    this.listener = listener;
    getHolder().addCallback(this);
    setContentDescription("游戏区域，拖动手指移动英雄机，自动射击");
    setFocusable(true);
  }

  // Lifecycle methods are called on the UI thread. Never join while holding the model lock.
  public void start() {
    stopWorker();
    wanted = true;
    if (game.isOver()) handler.post(gameOverCallback);
    else if (surface) launchWorker();
  }

  private void launchWorker() {
    running = true;
    worker = new Thread(this, "AircraftWar-GameLoop");
    worker.start();
  }

  private void stopWorker() {
    running = false;
    Thread previous = worker;
    if (previous != null) {
      previous.interrupt();
      // SurfaceHolder requires all rendering to finish before surfaceDestroyed returns.
      boolean interrupted = false;
      while (previous.isAlive()) {
        try { previous.join(); }
        catch (InterruptedException retry) { interrupted = true; }
      }
      if (interrupted) Thread.currentThread().interrupt();
      worker = null;
    }
    handler.removeCallbacks(stepCallback);
    stepPending.set(false);
  }

  public void stop() {
    wanted = false;
    pointer = -1;
    stopWorker();
    handler.removeCallbacks(gameOverCallback);
  }

  public void setPausedOverlay(boolean paused) {
    pausedOverlay = paused;
    drawFrame();
  }

  public boolean isRunning() { return wanted; }

  public void setDeadlineElapsed(long deadline) { deadlineElapsed = deadline; }

  public void activateSkill() {
    synchronized (game) { if (wanted && !game.isOver()) game.activateSkill(); }
  }

  @Override
  public void surfaceCreated(SurfaceHolder holder) {
    surface = true;
    surfaceWidth = getWidth();
    surfaceHeight = getHeight();
    drawFrame();
  }

  @Override
  public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
    surfaceWidth = w;
    surfaceHeight = h;
    drawFrame();
  }

  @Override
  public void surfaceDestroyed(SurfaceHolder holder) {
    surface = false;
    stopWorker();
    pointer = -1;
  }

  private Bitmap bitmap(String resource) {
    Bitmap result = bitmaps.get(resource);
    if (result == null) {
      boolean hero = resource.equals("hero");
      int id = hero
          ? FlightArtView.shipResource(game.loadout.ship)
          : getResources().getIdentifier(resource, "drawable", getContext().getPackageName());
      BitmapFactory.Options options = new BitmapFactory.Options();
      options.inScaled = false;
      options.inSampleSize = hero ? 4 : 1;
      result = BitmapFactory.decodeResource(getResources(), id, options);
      bitmaps.put(resource, result);
    }
    return result;
  }

  private void object(Canvas canvas, AbstractFlyingObject o) {
    Bitmap b = bitmap(o.getImage().resource);
    if (b != null) {
      drawSprite(canvas, b, o.getLocationX(), o.getLocationY(), o.getWidth(), o.getHeight(), o == game.hero);
    }
    paint.setColorFilter(null);
  }

  private void drawSprite(Canvas canvas, Bitmap bitmap, float x, float y, float width, float height,
      boolean preserveAspectRatio) {
    if (preserveAspectRatio) {
      float scale = Math.min(width / bitmap.getWidth(), height / bitmap.getHeight());
      width = bitmap.getWidth() * scale;
      height = bitmap.getHeight() * scale;
    }
    spriteBounds.set(x - width / 2, y - height / 2, x + width / 2, y + height / 2);
    canvas.drawBitmap(bitmap, null, spriteBounds, paint);
  }

  /** Request a draw; even paused/end-state Surface rendering uses a worker. */
  public void drawFrame() {
    if (!surface) return;
    if (worker != null && worker.isAlive()) return;
    launchWorker();
  }

  private void drawSurface() {
    int width = surfaceWidth, height = surfaceHeight;
    if (!surface || width <= 0 || height <= 0) return;
    SurfaceHolder holder = getHolder();
    Canvas canvas;
    try {
      // Buffer acquisition may wait. Keep the model available to touch and UI callbacks.
      canvas = holder.lockHardwareCanvas();
    } catch (IllegalStateException | IllegalArgumentException unavailable) {
      return;
    }
    if (canvas == null) return;
    try {
      renderBattle(canvas, width, height);
    } finally {
      holder.unlockCanvasAndPost(canvas);
    }
  }

  /** Same rendering path used by the live Surface and native screenshot checks. */
  void renderBattle(Canvas canvas, int width, int height) {
    synchronized (game) {
      renderLocked(canvas, width, height);
    }
  }

  private void renderLocked(Canvas canvas, int width, int height) {
    canvas.drawColor(colors.BG);
    float scale = Math.min(width / 512f, height / 768f);
    float left = (width - 512 * scale) / 2;
    float top = (height - 768 * scale) / 2;
    canvas.save();
    canvas.translate(left, top);
    canvas.scale(scale, scale);
    canvas.clipRect(0, 0, 512, 768);
    Bitmap bg = bitmap(background);
    float offset = (game.getFrame() * 2) % 768;
    if (bg != null) {
      spriteBounds.set(0, offset - 768, 512, offset);
      canvas.drawBitmap(bg, null, spriteBounds, paint);
      spriteBounds.offset(0, 768);
      canvas.drawBitmap(bg, null, spriteBounds, paint);
    }
    canvas.drawColor(colors.FIELD_SHADE);
    drawEffects(canvas, true);
    for (AbstractFlyingObject o : game.enemies) object(canvas, o);
    for (AbstractFlyingObject o : game.heroBullets) object(canvas, o);
    for (AbstractFlyingObject o : game.enemyBullets) object(canvas, o);
    for (AbstractFlyingObject o : game.props) object(canvas, o);
    if (game.hero.hitFlashRemaining() > 0 && (game.getFrame() / 2) % 2 == 0)
      paint.setColorFilter(hitFlash);
    object(canvas, game.hero);
    paint.setColorFilter(null);
    drawSkill(canvas);
    drawEffects(canvas, false);
    if (game.hero.hitFlashRemaining() > 0)
      canvas.drawColor(Color.argb((int) (game.hero.hitFlashRemaining() * 35 / 280), 255, 45, 60));
    drawHud(canvas);
    for (AbstractAircraft e : game.enemies)
      if (e instanceof BossEnemy) {
        BossEnemy boss = (BossEnemy) e;
        float y = opponent.isEmpty() ? 136 : 168;
        paint.setColor(colors.PANEL);
        canvas.drawRoundRect(58, y - 17, 454, y + 33, 12, 12, paint);
        paint.setColor(colors.LINE);
        canvas.drawRoundRect(76, y + 14, 436, y + 20, 3, 3, paint);
        paint.setColor(colors.DANGER);
        canvas.drawRoundRect(
            76, y + 14, 76 + 360f * e.getHp() / boss.getMaxHp(), y + 20, 3, 3, paint);
        paint.setTextSize(15);
        paint.setColor(colors.INK);
        canvas.drawText("BOSS  /  " + boss.phaseLabel(), 76, y + 3, paint);
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(e.getHp() + "/" + boss.getMaxHp(), 436, y + 3, paint);
        paint.setTextAlign(Paint.Align.LEFT);
      }
    if (game.getFrame() < 90 && !pausedOverlay) {
      paint.setColor(colors.PANEL);
      canvas.drawRoundRect(128, 718, 384, 752, 17, 17, paint);
      paint.setTextSize(15);
      paint.setColor(colors.INK);
      paint.setTextAlign(Paint.Align.CENTER);
      canvas.drawText("拖动战机 · 自动开火", 256, 740, paint);
      paint.setTextAlign(Paint.Align.LEFT);
    }
    if (pausedOverlay) {
      canvas.drawColor(colors.PAUSE_SCRIM);
      paint.setColor(colors.PAUSE_PANEL);
      canvas.drawRoundRect(76, 292, 436, 456, 22, 22, paint);
      paint.setColor(colors.ORANGE);
      canvas.drawRoundRect(240, 317, 250, 348, 3, 3, paint);
      canvas.drawRoundRect(262, 317, 272, 348, 3, 3, paint);
      paint.setTextAlign(Paint.Align.CENTER);
      paint.setTypeface(mediumTypeface);
      paint.setTextSize(29);
      paint.setColor(colors.INK);
      canvas.drawText("飞行暂停", 256, 392, paint);
      paint.setTypeface(Typeface.DEFAULT);
      paint.setTextSize(16);
      paint.setColor(colors.MUTED);
      canvas.drawText("点击下方「继续」，返回天空", 256, 426, paint);
      paint.setTextAlign(Paint.Align.LEFT);
    }
    canvas.restore();
  }

  private void drawHud(Canvas canvas) {
    paint.setStyle(Paint.Style.FILL);
    paint.setAlpha(255);
    paint.setColor(colors.PANEL);
    canvas.drawRoundRect(12, 12, 500, opponent.isEmpty() ? 111 : 143, 16, 16, paint);
    paint.setColor(colors.MUTED);
    paint.setTextSize(13);
    canvas.drawText("SCORE / 得分", 28, 34, paint);
    paint.setTypeface(mediumTypeface);
    paint.setTextSize(29);
    paint.setColor(colors.INK);
    int score = game.getScore();
    if (score != displayedScore) {
      displayedScore = score;
      scoreText = String.format(java.util.Locale.ROOT, "%06d", score);
    }
    canvas.drawText(scoreText, 28, 66, paint);
    paint.setTypeface(Typeface.DEFAULT);
    paint.setTextSize(13);
    paint.setColor(colors.MUTED);
    canvas.drawText("护甲", 292, 34, paint);
    paint.setTextAlign(Paint.Align.RIGHT);
    paint.setColor(colors.CYAN);
    canvas.drawText(game.difficulty.label, 481, 34, paint);
    paint.setTextSize(18);
    paint.setColor(colors.INK);
    canvas.drawText(game.hero.getHp() + " / " + game.hero.getMaxHp(), 481, 60, paint);
    paint.setTextAlign(Paint.Align.LEFT);
    paint.setColor(colors.LINE);
    canvas.drawRoundRect(292, 69, 482, 76, 3.5f, 3.5f, paint);
    float hp = Math.max(0, Math.min(1, game.hero.getHp() / (float) game.hero.getMaxHp()));
    paint.setColor(hp <= .25f ? colors.DANGER : colors.CYAN);
    canvas.drawRoundRect(292, 69, 292 + 190 * hp, 76, 3.5f, 3.5f, paint);
    String info =
        game.mode.label
            + " · "
            + (game.mode == GameMode.CAMPAIGN
                ? "第"
                    + game.campaignStage
                    + "关 · "
                    + (game.campaignBossActive()
                        ? "Boss 战"
                        : "第" + Math.max(1, game.campaignWave()) + "/3 波")
                : game.mode == GameMode.TIMED
                    ? "剩余 " + ((game.remainingMs() + 999) / 1000) + " 秒"
                    : game.mode == GameMode.BOSS_RUSH
                        ? "Boss " + Math.min(3, game.stats.bossKills + 1) + "/3"
                        : "飞行 " + game.stats.elapsedMs / 1000 + " 秒");
    paint.setTextSize(14);
    paint.setColor(colors.MUTED);
    canvas.drawText(info, 28, 97, paint);
    if (!opponent.isEmpty()) {
      paint.setColor(colors.GOLD);
      canvas.drawText(opponent, 28, 129, paint);
    }
  }

  private void drawSkill(Canvas canvas) {
    if (!game.hero.skillActive()) return;
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(4);
    int color = game.loadout.ship == Loadout.Ship.FIREPOWER ? 0xffffb74d : 0xff51e5ef;
    paint.setColor(color);
    float x = game.hero.getLocationX(), y = game.hero.getLocationY();
    float pulse = 4 * (float) Math.sin(game.getFrame() * .25);
    canvas.drawCircle(x, y, 61 + pulse, paint);
    paint.setAlpha(80);
    canvas.drawCircle(x, y, 68 + pulse, paint);
    paint.setAlpha(255);
    paint.setStyle(Paint.Style.FILL);
  }

  private void drawEffects(Canvas canvas, boolean trails) {
    for (BattleEffect e : game.effects) {
      if ((e.kind == BattleEffect.Kind.TRAIL) != trails) continue;
      float t = e.progress();
      paint.setStyle(Paint.Style.FILL);
      paint.setAlpha(255);
      switch (e.kind) {
        case TRAIL -> {
          Bitmap hero = bitmap("hero");
          paint.setAlpha((int) (110 * (1 - t)));
          if (hero != null) {
            drawSprite(canvas, hero, e.x, e.y, game.hero.getWidth(), game.hero.getHeight(), true);
          }
        }
        case EXPLOSION -> {
          paint.setColor(Color.argb((int) (220 * (1 - t)), 255, 180, 55));
          canvas.drawCircle(e.x, e.y, e.size * (.15f + t * .6f), paint);
          for (int i = 0; i < 12; i++) {
            double angle = i * Math.PI / 6;
            float radius = e.size * t;
            paint.setColor(Color.argb((int) (255 * (1 - t)), 255, i % 2 == 0 ? 235 : 100, 50));
            canvas.drawCircle(
                e.x + (float) Math.cos(angle) * radius,
                e.y + (float) Math.sin(angle) * radius,
                2 + 6 * (1 - t),
                paint);
          }
        }
        case HIT -> {
          paint.setColor(Color.argb((int) (255 * (1 - t)), 255, 245, 180));
          paint.setStrokeWidth(2);
          float r = e.size * (1 + t);
          canvas.drawLine(e.x - r, e.y, e.x + r, e.y, paint);
          canvas.drawLine(e.x, e.y - r, e.x, e.y + r, paint);
        }
        case SKILL -> {
          paint.setColor(Color.argb((int) (180 * (1 - t)), 81, 220, 235));
          paint.setStyle(Paint.Style.STROKE);
          paint.setStrokeWidth(4);
          canvas.drawCircle(e.x, e.y, e.size * (1 + t), paint);
          paint.setStyle(Paint.Style.FILL);
        }
        case WARNING -> {
          int alpha = Math.min(220, (int) (900 * Math.min(t + .1f, 1 - t)));
          paint.setColor(Color.argb(alpha, 20, 25, 40));
          canvas.drawRoundRect(45, e.y - 30, 467, e.y + 30, 12, 12, paint);
          paint.setColor(Color.argb(Math.min(255, alpha + 30), 255, 200, 95));
          paint.setTextSize(25);
          paint.setTextAlign(Paint.Align.CENTER);
          canvas.drawText(e.label, 256, e.y + 9, paint);
          paint.setTextAlign(Paint.Align.LEFT);
        }
      }
    }
    paint.setAlpha(255);
    paint.setStyle(Paint.Style.FILL);
    paint.setColorFilter(null);
  }

  @Override
  public boolean onTouchEvent(MotionEvent event) {
    if (!wanted || game.isOver()) return true;
    int action = event.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) pointer = event.getPointerId(0);
    int i = event.findPointerIndex(pointer);
    if (i >= 0 && (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE)) {
      float scale = Math.min(getWidth() / 512f, getHeight() / 768f);
      if (scale <= 0) return true;
      float left = (getWidth() - 512 * scale) / 2;
      float top = (getHeight() - 768 * scale) / 2;
      float x = (event.getX(i) - left) / scale, y = (event.getY(i) - top) / scale;
      if (x >= 0 && x <= 512 && y >= 0 && y <= 768) {
        synchronized (game) { game.moveHero(x, y); }
      }
    }
    if (action == MotionEvent.ACTION_CANCEL
        || action == MotionEvent.ACTION_UP
        || (action == MotionEvent.ACTION_POINTER_UP
            && event.getPointerId(event.getActionIndex()) == pointer)) pointer = -1;
    if (action == MotionEvent.ACTION_UP) performClick();
    return true;
  }

  @Override
  public boolean performClick() {
    super.performClick();
    return true;
  }
}
