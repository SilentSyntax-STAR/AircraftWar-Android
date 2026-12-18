package edu.hitsz.application;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

/** Shared native controls. Sizes are dp/sp; no game or networking state lives here. */
final class FlightUi {

  private FlightUi() {}

  static int dp(Context c, float n) {
    return Math.round(n * c.getResources().getDisplayMetrics().density);
  }

  static GradientDrawable shape(Context c, int color, int border, float radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(c, radius));
    if (border != 0) d.setStroke(dp(c, 1), border);
    return d;
  }

  static Drawable touch(Context c, int color, int border, float radius) {
    return new RippleDrawable(
        ColorStateList.valueOf(FlightPalette.from(c).RIPPLE),
        shape(c, color, border, radius),
        shape(c, Color.WHITE, 0, radius));
  }

  static TextView text(Context c, String value, float size, int color) {
    TextView t = new TextView(c);
    t.setText(value);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setIncludeFontPadding(false);
    t.setLineSpacing(dp(c, 3), 1);
    t.setPadding(0, dp(c, 6), 0, dp(c, 6));
    return t;
  }

  static TextView bold(Context c, String value, float size, int color) {
    TextView t = text(c, value, size, color);
    t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    return t;
  }

  static LinearLayout column(Context c) {
    LinearLayout p = new LinearLayout(c);
    p.setOrientation(LinearLayout.VERTICAL);
    return p;
  }

  static LinearLayout card(Context c) {
    FlightPalette colors = FlightPalette.from(c);
    LinearLayout p = column(c);
    p.setPadding(dp(c, 18), dp(c, 14), dp(c, 18), dp(c, 16));
    p.setBackground(shape(c, colors.CARD, colors.LINE, 20));
    return p;
  }

  static void addCard(LinearLayout parent, View child) {
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.topMargin = dp(parent.getContext(), 14);
    parent.addView(child, p);
  }

  static Button button(Context c, String label, boolean primary, Runnable action) {
    FlightPalette colors = FlightPalette.from(c);
    Button b = new Button(c);
    b.setText(label);
    b.setAllCaps(false);
    b.setTextSize(15);
    b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    b.setGravity(Gravity.CENTER);
    b.setMinHeight(dp(c, 50));
    b.setMinimumHeight(dp(c, 50));
    b.setMinWidth(0);
    b.setMinimumWidth(0);
    b.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
    b.setStateListAnimator(null);
    b.setTextColor(
        new ColorStateList(
            new int[][] {new int[] {-android.R.attr.state_enabled}, new int[] {}},
            new int[] {colors.MUTED, primary ? colors.ON_PRIMARY : colors.INK}));
    StateListDrawable backgrounds = new StateListDrawable();
    backgrounds.addState(
        new int[] {-android.R.attr.state_enabled}, shape(c, colors.DISABLED, colors.LINE, 14));
    backgrounds.addState(
        new int[] {},
        touch(c, primary ? colors.PRIMARY : colors.RAISED, primary ? 0 : colors.LINE, 14));
    b.setBackground(backgrounds);
    b.setOnClickListener(v -> action.run());
    return b;
  }

  static Button addButton(LinearLayout parent, String label, boolean primary, Runnable action) {
    Button b = button(parent.getContext(), label, primary, action);
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.topMargin = dp(parent.getContext(), 10);
    parent.addView(b, p);
    return b;
  }

  static void styleInput(EditText e) {
    Context c = e.getContext();
    FlightPalette colors = FlightPalette.from(c);
    e.setTextColor(colors.INK);
    e.setHintTextColor(colors.MUTED);
    e.setTextSize(15);
    e.setSingleLine(true);
    e.setMinHeight(dp(c, 50));
    e.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
    e.setBackground(touch(c, colors.RAISED, colors.LINE, 12));
  }

  static void styleSpinner(Spinner spinner, String[] labels) {
    Context c = spinner.getContext();
    FlightPalette colors = FlightPalette.from(c);
    ArrayAdapter<String> adapter =
        new ArrayAdapter<String>(c, android.R.layout.simple_spinner_item, labels) {
          @Override
          public View getView(int position, View convert, ViewGroup parent) {
            return cell(super.getView(position, convert, parent), false);
          }

          @Override
          public View getDropDownView(int position, View convert, ViewGroup parent) {
            return cell(super.getDropDownView(position, convert, parent), true);
          }

          private View cell(View v, boolean popup) {
            TextView t = (TextView) v;
            t.setTextColor(colors.INK);
            t.setTextSize(15);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(dp(c, 14), dp(c, 12), dp(c, 32), dp(c, 12));
            t.setMinHeight(dp(c, 50));
            t.setSingleLine(false);
            if (popup) t.setBackgroundColor(colors.RAISED);
            return t;
          }
        };
    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    spinner.setAdapter(adapter);
    spinner.setPopupBackgroundDrawable(shape(c, colors.RAISED, colors.LINE, 12));
    spinner.setBackground(new PickerBackground(c));
    spinner.setPadding(0, 0, 0, 0);
  }

  static View icon(Context c, String name, int color, int size) {
    ImageView v = new ImageView(c);
    v.setImageDrawable(new Icon(name, color));
    v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, size), dp(c, size)));
    return v;
  }

  static void progress(LinearLayout parent, float ratio, int color) {
    FlightPalette colors = FlightPalette.from(parent.getContext());
    ProgressBar bar =
        new ProgressBar(parent.getContext(), null, android.R.attr.progressBarStyleHorizontal);
    bar.setMax(1000);
    bar.setProgress(Math.round(1000 * Math.max(0, Math.min(1, ratio))));
    bar.setProgressTintList(ColorStateList.valueOf(color));
    bar.setProgressBackgroundTintList(ColorStateList.valueOf(colors.LINE));
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(parent.getContext(), 8));
    p.topMargin = dp(parent.getContext(), 7);
    p.bottomMargin = dp(parent.getContext(), 8);
    parent.addView(bar, p);
  }

  /** Explicit clipping also works when views are rendered into a software screenshot Canvas. */
  static final class ArtFrame extends FrameLayout {
    private final Path clip = new Path();
    private final boolean topOnly;

    ArtFrame(Context context, boolean topOnly) {
      super(context);
      this.topOnly = topOnly;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
      super.onSizeChanged(w, h, oldW, oldH);
      float r = dp(getContext(), 20);
      float bottom = topOnly ? 0 : r;
      clip.reset();
      clip.addRoundRect(
          new RectF(0, 0, w, h),
          new float[] {r, r, r, r, bottom, bottom, bottom, bottom},
          Path.Direction.CW);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
      int save = canvas.save();
      canvas.clipPath(clip);
      super.dispatchDraw(canvas);
      canvas.restoreToCount(save);
    }
  }

  static final class PickerBackground extends Drawable {
    private final FlightPalette colors;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Drawable background;

    PickerBackground(Context c) {
      colors = FlightPalette.from(c);
      background = shape(c, colors.RAISED, colors.LINE, 12);
    }

    @Override
    public void draw(Canvas c) {
      background.setBounds(getBounds());
      background.draw(c);
      Rect b = getBounds();
      float d = b.height() / 50f, x = b.right - 20 * d, y = b.exactCenterY();
      p.setColor(colors.CYAN);
      p.setStyle(Paint.Style.STROKE);
      p.setStrokeWidth(1.7f * d);
      p.setStrokeCap(Paint.Cap.ROUND);
      Path path = new Path();
      path.moveTo(x - 4 * d, y - 2 * d);
      path.lineTo(x, y + 2 * d);
      path.lineTo(x + 4 * d, y - 2 * d);
      c.drawPath(path, p);
    }

    @Override
    public void setAlpha(int a) {
      p.setAlpha(a);
    }

    @Override
    public void setColorFilter(ColorFilter f) {
      p.setColorFilter(f);
    }

    @Override
    public int getOpacity() {
      return PixelFormat.TRANSLUCENT;
    }
  }

  static final class Icon extends Drawable {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String name;

    Icon(String name, int color) {
      this.name = name;
      p.setColor(color);
      p.setStyle(Paint.Style.STROKE);
      p.setStrokeWidth(1.65f);
      p.setStrokeCap(Paint.Cap.ROUND);
      p.setStrokeJoin(Paint.Join.ROUND);
    }

    private void line(Canvas c, float... xy) {
      Path path = new Path();
      path.moveTo(xy[0], xy[1]);
      for (int i = 2; i < xy.length; i += 2) path.lineTo(xy[i], xy[i + 1]);
      c.drawPath(path, p);
    }

    @Override
    public void draw(Canvas c) {
      Rect b = getBounds();
      c.save();
      c.translate(b.left, b.top);
      c.scale(b.width() / 24f, b.height() / 24f);
      switch (name) {
        case "plane":
          line(
              c, 12, 2, 15, 10, 22, 14, 22, 16, 14, 14, 14, 19, 17, 21, 17, 22, 12, 20, 7, 22, 7,
              21, 10, 19, 10, 14, 2, 16, 2, 14, 9, 10, 12, 2);
          break;
        case "map":
          line(c, 3, 5, 8, 3, 16, 6, 21, 4, 21, 19, 16, 21, 8, 18, 3, 20, 3, 5);
          line(c, 8, 3, 8, 18);
          line(c, 16, 6, 16, 21);
          break;
        case "hangar":
          line(c, 2, 10, 12, 3, 22, 10);
          line(c, 4, 9, 4, 21, 20, 21, 20, 9);
          line(c, 8, 21, 8, 13, 16, 13, 16, 21);
          break;
        case "trophy":
          line(c, 7, 3, 17, 3, 17, 11, 15, 15, 9, 15, 7, 11, 7, 3);
          line(c, 7, 6, 3, 6, 3, 10, 7, 12);
          line(c, 17, 6, 21, 6, 21, 10, 17, 12);
          line(c, 12, 15, 12, 21);
          line(c, 8, 21, 16, 21);
          break;
        case "people":
          c.drawCircle(9, 8, 3, p);
          c.drawCircle(18, 9, 2, p);
          c.drawArc(3, 13, 15, 25, 180, 180, false, p);
          c.drawArc(15, 14, 23, 23, 180, 160, false, p);
          break;
        case "tasks":
          c.drawRoundRect(5, 4, 20, 22, 2, 2, p);
          line(c, 9, 3, 15, 3, 15, 6, 9, 6, 9, 3);
          line(c, 8, 12, 10, 14, 14, 10);
          line(c, 9, 18, 16, 18);
          break;
        case "medal":
          c.drawCircle(12, 10, 6, p);
          line(c, 8, 15, 6, 22, 12, 19, 18, 22, 16, 15);
          line(
              c, 12, 7, 13, 9, 15, 9, 13.5f, 11, 14, 13, 12, 12, 10, 13, 10.5f, 11, 9, 9, 11, 9, 12,
              7);
          break;
        case "mail":
          c.drawRoundRect(3, 5, 21, 19, 2, 2, p);
          line(c, 3, 7, 12, 13, 21, 7);
          break;
        case "coin":
          c.drawCircle(12, 12, 9, p);
          line(c, 15, 7, 10, 7, 8, 10, 15, 14, 14, 17, 9, 17);
          line(c, 12, 5, 12, 19);
          break;
        case "back":
          line(c, 14, 5, 7, 12, 14, 19);
          break;
        case "arrow":
          line(c, 4, 12, 20, 12);
          line(c, 14, 6, 20, 12, 14, 18);
          break;
        case "lock":
          c.drawRoundRect(5, 10, 19, 22, 2, 2, p);
          c.drawArc(8, 2, 16, 17, 180, 180, false, p);
          line(c, 12, 15, 12, 18);
          break;
        case "sound":
          line(c, 3, 9, 7, 9, 12, 5, 12, 19, 7, 15, 3, 15, 3, 9);
          c.drawArc(12, 6, 21, 18, -65, 130, false, p);
          break;
        case "shield":
          line(c, 12, 2, 21, 6, 19, 16, 12, 22, 5, 16, 3, 6, 12, 2);
          line(c, 8, 12, 11, 15, 16, 9);
          break;
        default:
          c.drawCircle(12, 12, 8, p);
          line(c, 12, 8, 12, 13);
          c.drawPoint(12, 17, p);
      }
      c.restore();
    }

    @Override
    public void setAlpha(int a) {
      p.setAlpha(a);
    }

    @Override
    public void setColorFilter(ColorFilter f) {
      p.setColorFilter(f);
    }

    @Override
    public int getOpacity() {
      return PixelFormat.TRANSLUCENT;
    }
  }
}
