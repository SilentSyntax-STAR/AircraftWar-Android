package edu.hitsz.application;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import edu.hitsz.aircraftwar.R;

/** Decorative art, kept out of the accessibility tree and decoded once per view. */
final class FlightArtView extends View {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  private final Bitmap art;
  private final boolean hero;
  private final int tint;
  private final FlightPalette colors;

  private FlightArtView(Context context, boolean hero, int tint, int resource) {
    super(context);
    this.hero = hero;
    colors = FlightPalette.from(context);
    this.tint = tint;
    BitmapFactory.Options options = new BitmapFactory.Options();
    options.inScaled = false;
    if (hero || resource == R.drawable.hangar_fighter) options.inSampleSize = 2;
    art = BitmapFactory.decodeResource(getResources(), resource, options);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  }

  static FlightArtView hero(Context c) {
    return new FlightArtView(
        c,
        true,
        FlightPalette.FIGHTER_CYAN,
        FlightPalette.from(c).isDay ? R.drawable.home_keyart_day : R.drawable.home_keyart_night);
  }

  static FlightArtView ship(Context c, Loadout.Ship ship) {
    return new FlightArtView(
        c,
        false,
        ship == Loadout.Ship.FIREPOWER
            ? FlightPalette.FIGHTER_BLUE
            : ship == Loadout.Ship.DEFENSE
                ? FlightPalette.FIGHTER_PURPLE
                : FlightPalette.FIGHTER_CYAN,
        shipResource(ship));
  }

  static int shipResource(Loadout.Ship ship) {
    return switch (ship) {
      case SPEED -> R.drawable.hangar_speed;
      case FIREPOWER -> R.drawable.hangar_fighter;
      case DEFENSE -> R.drawable.hangar_defense;
    };
  }

  @Override
  protected void onDraw(Canvas c) {
    super.onDraw(c);
    float w = getWidth(), h = getHeight();
    if (hero) {
      if (art != null) {
        float scale = Math.max(w / art.getWidth(), h / art.getHeight());
        float bw = art.getWidth() * scale, bh = art.getHeight() * scale;
        c.drawBitmap(art, null, new RectF(w - bw, (h - bh) / 2, w, (h + bh) / 2), paint);
      }
      paint.setShader(
          new LinearGradient(
              0,
              0,
              w,
              0,
              new int[] {colors.HERO_START, colors.HERO_MIDDLE, colors.HERO_END},
              new float[] {0, .43f, 1},
              Shader.TileMode.CLAMP));
      c.drawRect(0, 0, w, h, paint);
      paint.setShader(null);
    } else {
      c.drawColor(colors.HANGAR);
      paint.setColor(colors.LINE);
      paint.setAlpha(90);
      paint.setStrokeWidth(1);
      float step = FlightUi.dp(getContext(), 24);
      for (float x = 0; x < w; x += step) c.drawLine(x, 0, x, h, paint);
      for (float y = 0; y < h; y += step) c.drawLine(0, y, w, y, paint);
      paint.setAlpha(255);
      paint.setStyle(Paint.Style.STROKE);
      paint.setColor(colors.isDay ? colors.CYAN : tint);
      paint.setAlpha(colors.isDay ? 70 : 45);
      c.drawCircle(w / 2, h / 2, h * .37f, paint);
      c.drawCircle(w / 2, h / 2, h * .46f, paint);
      paint.setAlpha(255);
      paint.setStyle(Paint.Style.FILL);
      if (art != null) {
        float factor = Math.min(w * .62f / art.getWidth(), h * .88f / art.getHeight());
        float size = art.getWidth() * factor;
        float bh = art.getHeight() * factor;
        c.drawBitmap(
            art,
            null,
            new RectF((w - size) / 2, (h - bh) / 2, (w + size) / 2, (h + bh) / 2),
            paint);
      }
    }
  }
}
