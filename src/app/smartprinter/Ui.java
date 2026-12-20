package app.smartprinter;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.ImageView;

/**
 * Composants dessinés à la main pour SmartPrinter v2 : icônes vectorielles
 * originales (aucune ressource tierce), anneaux de niveau d'encre, barres
 * arrondies et aperçu zoomable. Zéro dépendance, Java natif uniquement.
 */
public final class Ui {

    private Ui() {}

    // ---------------------------------------------------------------- icônes

    public static final int HOME = 1;
    public static final int SCAN = 2;
    public static final int PRINT = 3;
    public static final int MORE = 4;
    public static final int SETTINGS = 5;
    public static final int DIAGNOSTIC = 6;
    public static final int INFO = 7;
    public static final int REFRESH = 8;
    public static final int TRASH = 9;
    public static final int PLUS = 10;
    public static final int CHECK = 11;
    public static final int ALERT = 12;
    public static final int FILE = 13;
    public static final int CLOSE = 14;
    public static final int CHEV_R = 15;
    public static final int CHEV_D = 16;
    public static final int SHARE = 17;
    public static final int DOWNLOAD = 18;
    public static final int SHIELD = 19;
    public static final int WIFI_OFF = 20;
    public static final int IMAGE = 21;
    public static final int ARROW_L = 22;
    public static final int ARROW_R = 23;
    public static final int COPY = 24;
    public static final int DROP = 25;
    public static final int STACK = 26;
    public static final int GLOBE = 27;
    public static final int PRINTER = 28;

    /**
     * Icône filaire originale, dessinée dans une grille de 24 unités,
     * traits arrondis. La couleur est posée à la création : pas de teinture
     * d'état à gérer, on recrée l'icône quand l'onglet change d'état.
     */
    public static final class Icon extends Drawable {
        private final int kind;
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float s;      // échelle : pixels par unité de grille
        private float ox, oy; // origine

        public Icon(int kind, int color) {
            this.kind = kind;
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setColor(color);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(color);
        }

        private float x(float v) { return ox + v * s; }
        private float y(float v) { return oy + v * s; }

        private void line(Canvas c, float x1, float y1, float x2, float y2) {
            c.drawLine(x(x1), y(y1), x(x2), y(y2), stroke);
        }

        private void dot(Canvas c, float cx, float cy, float r) {
            c.drawCircle(x(cx), y(cy), r * s, fill);
        }

        private void circle(Canvas c, float cx, float cy, float r) {
            c.drawCircle(x(cx), y(cy), r * s, stroke);
        }

        private void rrect(Canvas c, float l, float t, float r, float b, float rad) {
            c.drawRoundRect(new RectF(x(l), y(t), x(r), y(b)), rad * s, rad * s, stroke);
        }

        /** Polyligne ouverte, coordonnées x,y,x,y… */
        private void poly(Canvas c, boolean close, float... p) {
            Path path = new Path();
            path.moveTo(x(p[0]), y(p[1]));
            for (int i = 2; i + 1 < p.length; i += 2) path.lineTo(x(p[i]), y(p[i + 1]));
            if (close) path.close();
            c.drawPath(path, stroke);
        }

        private void arc(Canvas c, float cx, float cy, float r, float start, float sweep) {
            c.drawArc(new RectF(x(cx - r), y(cy - r), x(cx + r), y(cy + r)),
                    start, sweep, false, stroke);
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float size = Math.min(b.width(), b.height());
            if (size <= 0) return;
            s = size / 24f;
            ox = b.left + (b.width() - size) / 2f;
            oy = b.top + (b.height() - size) / 2f;
            stroke.setStrokeWidth(Math.max(1.2f, 1.8f * s));

            switch (kind) {
                case HOME:
                    poly(c, false, 4f, 11f, 12f, 4.2f, 20f, 11f);
                    poly(c, false, 6f, 9.4f, 6f, 19.4f, 18f, 19.4f, 18f, 9.4f);
                    poly(c, false, 9.8f, 19.4f, 9.8f, 14.6f, 14.2f, 14.6f, 14.2f, 19.4f);
                    break;
                case SCAN:
                    poly(c, false, 8f, 4f, 5.4f, 4f, 4f, 5.4f, 4f, 8f);
                    poly(c, false, 16f, 4f, 18.6f, 4f, 20f, 5.4f, 20f, 8f);
                    poly(c, false, 20f, 16f, 20f, 18.6f, 18.6f, 20f, 16f, 20f);
                    poly(c, false, 8f, 20f, 5.4f, 20f, 4f, 18.6f, 4f, 16f);
                    line(c, 7f, 12f, 17f, 12f);
                    break;
                case PRINT:
                case PRINTER:
                    poly(c, false, 7f, 8f, 7f, 4.2f, 17f, 4.2f, 17f, 8f);
                    rrect(c, 4f, 8f, 20f, 16f, 2.4f);
                    poly(c, false, 7f, 13.4f, 7f, 19.8f, 17f, 19.8f, 17f, 13.4f);
                    dot(c, 17.4f, 11f, 1f);
                    line(c, 9.6f, 16.8f, 14.4f, 16.8f);
                    break;
                case MORE:
                    rrect(c, 4.2f, 4.2f, 10.4f, 10.4f, 2f);
                    rrect(c, 13.6f, 4.2f, 19.8f, 10.4f, 2f);
                    rrect(c, 4.2f, 13.6f, 10.4f, 19.8f, 2f);
                    dot(c, 16.7f, 16.7f, 1.6f);
                    break;
                case SETTINGS: // curseurs
                    line(c, 4f, 7f, 20f, 7f);
                    line(c, 4f, 12f, 20f, 12f);
                    line(c, 4f, 17f, 20f, 17f);
                    circle(c, 15f, 7f, 2.2f);
                    circle(c, 8.5f, 12f, 2.2f);
                    circle(c, 13f, 17f, 2.2f);
                    break;
                case DIAGNOSTIC:
                    rrect(c, 3.6f, 5f, 20.4f, 19f, 3f);
                    poly(c, false, 6.4f, 12f, 9.4f, 12f, 11.2f, 8.6f, 13.4f, 15.2f,
                            15f, 12f, 17.8f, 12f);
                    break;
                case INFO:
                    circle(c, 12f, 12f, 8.4f);
                    dot(c, 12f, 8f, 1.15f);
                    line(c, 12f, 11.2f, 12f, 16.4f);
                    break;
                case REFRESH:
                    arc(c, 12f, 12f, 7.6f, -40f, 300f);
                    poly(c, false, 19.8f, 4.6f, 19.6f, 9.2f, 15f, 9f);
                    break;
                case TRASH:
                    line(c, 4.6f, 6.6f, 19.4f, 6.6f);
                    poly(c, false, 6.6f, 6.6f, 7.4f, 19.4f, 16.6f, 19.4f, 17.4f, 6.6f);
                    poly(c, false, 9.4f, 6.6f, 9.4f, 4.2f, 14.6f, 4.2f, 14.6f, 6.6f);
                    line(c, 10f, 10.4f, 10.2f, 15.8f);
                    line(c, 14f, 10.4f, 13.8f, 15.8f);
                    break;
                case PLUS:
                    line(c, 12f, 5f, 12f, 19f);
                    line(c, 5f, 12f, 19f, 12f);
                    break;
                case CHECK:
                    poly(c, false, 4.8f, 12.6f, 9.8f, 17.4f, 19.2f, 6.8f);
                    break;
                case ALERT:
                    poly(c, true, 12f, 4.6f, 20.4f, 19.2f, 3.6f, 19.2f);
                    line(c, 12f, 10f, 12f, 14.2f);
                    dot(c, 12f, 16.8f, 1.05f);
                    break;
                case FILE:
                    poly(c, false, 6.4f, 20.2f, 6.4f, 3.8f, 13.6f, 3.8f, 17.6f, 7.8f,
                            17.6f, 20.2f, 6.4f, 20.2f);
                    poly(c, false, 13.6f, 3.8f, 13.6f, 7.8f, 17.6f, 7.8f);
                    line(c, 9.4f, 12.4f, 14.6f, 12.4f);
                    line(c, 9.4f, 15.8f, 14.6f, 15.8f);
                    break;
                case CLOSE:
                    line(c, 6f, 6f, 18f, 18f);
                    line(c, 18f, 6f, 6f, 18f);
                    break;
                case CHEV_R:
                    poly(c, false, 9f, 5f, 15.6f, 12f, 9f, 19f);
                    break;
                case CHEV_D:
                    poly(c, false, 5f, 9f, 12f, 15.6f, 19f, 9f);
                    break;
                case SHARE:
                    poly(c, false, 12f, 14.6f, 12f, 4.4f);
                    poly(c, false, 7.6f, 8.2f, 12f, 4f, 16.4f, 8.2f);
                    poly(c, false, 5.4f, 11.4f, 5.4f, 19.4f, 18.6f, 19.4f, 18.6f, 11.4f);
                    break;
                case DOWNLOAD:
                    line(c, 12f, 4.2f, 12f, 14.8f);
                    poly(c, false, 7.4f, 10.6f, 12f, 15.2f, 16.6f, 10.6f);
                    line(c, 5f, 19.8f, 19f, 19.8f);
                    break;
                case SHIELD:
                    Path sh = new Path();
                    sh.moveTo(x(12f), y(3.8f));
                    sh.lineTo(x(18.6f), y(6f));
                    sh.lineTo(x(18.6f), y(11.6f));
                    sh.quadTo(x(18.6f), y(17.4f), x(12f), y(20.2f));
                    sh.quadTo(x(5.4f), y(17.4f), x(5.4f), y(11.6f));
                    sh.lineTo(x(5.4f), y(6f));
                    sh.close();
                    c.drawPath(sh, stroke);
                    poly(c, false, 9f, 11.8f, 11.2f, 14f, 15.2f, 9.2f);
                    break;
                case WIFI_OFF:
                    arc(c, 12f, 17.5f, 10.5f, 215f, 110f);
                    arc(c, 12f, 17.5f, 6.4f, 215f, 110f);
                    dot(c, 12f, 17.6f, 1.3f);
                    line(c, 4.6f, 4.6f, 19.4f, 19.4f);
                    break;
                case IMAGE:
                    rrect(c, 4f, 5f, 20f, 19f, 2.6f);
                    dot(c, 8.6f, 9.6f, 1.4f);
                    poly(c, false, 4.8f, 17f, 10f, 12.4f, 13.4f, 15.2f, 15.6f, 13.4f, 19.2f, 16.4f);
                    break;
                case ARROW_L:
                    line(c, 19f, 12f, 5.4f, 12f);
                    poly(c, false, 10.4f, 6.4f, 5f, 12f, 10.4f, 17.6f);
                    break;
                case ARROW_R:
                    line(c, 5f, 12f, 18.6f, 12f);
                    poly(c, false, 13.6f, 6.4f, 19f, 12f, 13.6f, 17.6f);
                    break;
                case COPY:
                    rrect(c, 8.4f, 8.4f, 19.6f, 19.6f, 2.4f);
                    poly(c, false, 15.6f, 8.4f, 15.6f, 6.6f, 13.4f, 4.4f, 6.6f, 4.4f,
                            4.4f, 6.6f, 4.4f, 13.4f, 6.6f, 15.6f, 8.4f, 15.6f);
                    break;
                case DROP:
                    Path d = new Path();
                    d.moveTo(x(12f), y(3.6f));
                    d.quadTo(x(18.4f), y(11f), x(18.4f), y(14.6f));
                    d.arcTo(new RectF(x(5.6f), y(8.2f), x(18.4f), y(21f)), 0f, 180f, false);
                    d.quadTo(x(5.6f), y(11f), x(12f), y(3.6f));
                    c.drawPath(d, stroke);
                    break;
                case STACK:
                    rrect(c, 7.4f, 7.4f, 19.8f, 19.8f, 2.4f);
                    poly(c, false, 16.6f, 7.4f, 16.6f, 4.2f, 4.2f, 4.2f, 4.2f, 16.6f, 7.4f, 16.6f);
                    break;
                case GLOBE:
                    circle(c, 12f, 12f, 8.2f);
                    line(c, 3.8f, 12f, 20.2f, 12f);
                    c.drawOval(new RectF(x(8f), y(3.8f), x(16f), y(20.2f)), stroke);
                    break;
                default:
                    circle(c, 12f, 12f, 7f);
                    break;
            }
        }

        @Override public void setAlpha(int alpha) {
            stroke.setAlpha(alpha);
            fill.setAlpha(alpha);
        }

        @Override public void setColorFilter(ColorFilter f) {
            stroke.setColorFilter(f);
            fill.setColorFilter(f);
        }

        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    // ------------------------------------------------------- anneau d'encre

    /**
     * Anneau de niveau : une couleur pour une cartouche simple, trois arcs
     * cyan / magenta / jaune pour une cartouche couleur. Le pourcentage est
     * écrit en grand au centre. percent &lt; 0 = niveau inconnu (« — »).
     */
    public static final class Ring extends View {
        private final int percent;
        private final int[] colors;
        private final int trackColor;
        private final int textColor;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float animated = 0f; // 0..1, progression de l'apparition

        public Ring(Context ctx, int percent, int[] colors, int trackColor, int textColor) {
            super(ctx);
            this.percent = percent;
            this.colors = colors;
            this.trackColor = trackColor;
            this.textColor = textColor;
            if (percent > 0) {
                ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
                a.setDuration(750);
                a.setStartDelay(80);
                a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    public void onAnimationUpdate(ValueAnimator v) {
                        animated = (Float) v.getAnimatedValue();
                        invalidate();
                    }
                });
                a.start();
            } else {
                animated = 1f;
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            float size = Math.min(w, h);
            if (size <= 0) return;
            float thick = size * 0.115f;
            float inset = thick / 2f + 1f;
            RectF box = new RectF((w - size) / 2f + inset, (h - size) / 2f + inset,
                    (w + size) / 2f - inset, (h + size) / 2f - inset);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(thick);
            paint.setColor(trackColor);
            c.drawArc(box, 0f, 360f, false, paint);

            if (percent > 0) {
                float sweep = 360f * Math.min(100, percent) / 100f * animated;
                int n = Math.max(1, colors.length);
                // Petit espace entre segments quand il y en a plusieurs,
                // sinon un arc continu à bouts ronds.
                float gap = n > 1 ? 5f : 0f;
                for (int i = 0; i < n; i++) {
                    float seg = sweep / n;
                    float start = -90f + i * seg + (i > 0 ? gap / 2f : 0f);
                    float len = seg - (n > 1 ? gap : 0f);
                    if (len <= 0.5f) continue;
                    paint.setColor(colors[i]);
                    c.drawArc(box, start, len, false, paint);
                }
            }

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(textColor);
            paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            paint.setTextAlign(Paint.Align.CENTER);
            String label = percent >= 0 ? Math.min(100, percent) + " %" : "—";
            paint.setTextSize(size * (label.length() > 4 ? 0.21f : 0.25f));
            Paint.FontMetrics fm = paint.getFontMetrics();
            c.drawText(label, w / 2f, h / 2f - (fm.ascent + fm.descent) / 2f, paint);
        }
    }

    // --------------------------------------------------------- barre arrondie

    /** Barre de progression épaisse, arrondie, en dégradé, animée à l'entrée. */
    public static final class Bar extends View {
        private final float fraction;
        private final int from, to, trackColor;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float animated = 0f;

        public Bar(Context ctx, float fraction, int from, int to, int trackColor) {
            super(ctx);
            this.fraction = Math.max(0f, Math.min(1f, fraction));
            this.from = from;
            this.to = to;
            this.trackColor = trackColor;
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            a.setDuration(700);
            a.setStartDelay(60);
            a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(ValueAnimator v) {
                    animated = (Float) v.getAnimatedValue();
                    invalidate();
                }
            });
            a.start();
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = h / 2f;
            paint.setShader(null);
            paint.setColor(trackColor);
            c.drawRoundRect(new RectF(0, 0, w, h), r, r, paint);
            float filled = w * fraction * animated;
            if (filled < 1f) return;
            // Jamais moins qu'une pastille, pour que 1 % reste visible.
            filled = Math.max(filled, h);
            paint.setShader(new LinearGradient(0, 0, w, 0, from, to, Shader.TileMode.CLAMP));
            c.drawRoundRect(new RectF(0, 0, filled, h), r, r, paint);
            paint.setShader(null);
        }
    }

    // -------------------------------------------------------- aperçu zoomable

    /**
     * Aperçu plein écran : pincement pour zoomer, glisser pour déplacer,
     * double-tap pour zoomer / revenir à la page entière. Volontairement
     * simple et sans inertie : fiable plutôt que spectaculaire.
     */
    public static final class ZoomView extends ImageView {
        private final Matrix matrix = new Matrix();
        private final ScaleGestureDetector scaler;
        private final GestureDetector tapper;
        private float fitScale = 1f;
        private float lastX, lastY;
        private boolean ready = false;

        public ZoomView(Context ctx) {
            super(ctx);
            setScaleType(ScaleType.MATRIX);
            scaler = new ScaleGestureDetector(ctx,
                    new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        @Override
                        public boolean onScale(ScaleGestureDetector d) {
                            float current = currentScale();
                            float wanted = current * d.getScaleFactor();
                            float clamped = Math.max(fitScale, Math.min(fitScale * 6f, wanted));
                            if (current > 0) {
                                float f = clamped / current;
                                matrix.postScale(f, f, d.getFocusX(), d.getFocusY());
                                clamp();
                                setImageMatrix(matrix);
                            }
                            return true;
                        }
                    });
            tapper = new GestureDetector(ctx, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onDoubleTap(MotionEvent e) {
                    if (currentScale() > fitScale * 1.15f) {
                        fit();
                    } else {
                        matrix.postScale(2.6f, 2.6f, e.getX(), e.getY());
                        clamp();
                        setImageMatrix(matrix);
                    }
                    return true;
                }
            });
        }

        private float currentScale() {
            float[] v = new float[9];
            matrix.getValues(v);
            return v[Matrix.MSCALE_X];
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            if (w > 0 && h > 0) fit();
        }

        /** Recentre la page entière dans l'écran. */
        public void fit() {
            Drawable d = getDrawable();
            if (d == null || getWidth() == 0 || getHeight() == 0) return;
            float iw = d.getIntrinsicWidth();
            float ih = d.getIntrinsicHeight();
            if (iw <= 0 || ih <= 0) return;
            fitScale = Math.min(getWidth() / iw, getHeight() / ih);
            matrix.reset();
            matrix.postScale(fitScale, fitScale);
            matrix.postTranslate((getWidth() - iw * fitScale) / 2f,
                    (getHeight() - ih * fitScale) / 2f);
            setImageMatrix(matrix);
            ready = true;
        }

        /** Empêche de perdre la page hors de l'écran. */
        private void clamp() {
            Drawable d = getDrawable();
            if (d == null) return;
            RectF r = new RectF(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
            matrix.mapRect(r);
            float dx = 0f, dy = 0f;
            if (r.width() <= getWidth()) dx = (getWidth() - r.width()) / 2f - r.left;
            else if (r.left > 0) dx = -r.left;
            else if (r.right < getWidth()) dx = getWidth() - r.right;
            if (r.height() <= getHeight()) dy = (getHeight() - r.height()) / 2f - r.top;
            else if (r.top > 0) dy = -r.top;
            else if (r.bottom < getHeight()) dy = getHeight() - r.bottom;
            matrix.postTranslate(dx, dy);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (!ready) fit();
            scaler.onTouchEvent(e);
            tapper.onTouchEvent(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastX = e.getX();
                    lastY = e.getY();
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!scaler.isInProgress() && e.getPointerCount() == 1
                            && currentScale() > fitScale * 1.01f) {
                        matrix.postTranslate(e.getX() - lastX, e.getY() - lastY);
                        clamp();
                        setImageMatrix(matrix);
                    }
                    lastX = e.getX();
                    lastY = e.getY();
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_POINTER_UP:
                    lastX = e.getX();
                    lastY = e.getY();
                    break;
                default:
                    break;
            }
            return true;
        }
    }
}
