package com.ivantrj.glasslauncher;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import java.util.List;
import java.util.Random;

/** Draws app pictures once, off the main thread. The original full-size artwork is then let go. */
final class Art {
    static final int TILE_W = 352, TILE_H = 198;   // a focused tile on a 1080p screen
    private static final int BACK_W = 64, BACK_H = 36, OUT_W = 240, OUT_H = 135;

    /** TV banner cropped to fill, or the plain icon on a gradient of its own colour. */
    static Bitmap tile(Drawable banner, Drawable icon) {
        Bitmap bmp = Bitmap.createBitmap(TILE_W, TILE_H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        if (banner != null) {
            c.drawColor(0xFF1C1C1F);
            int w = banner.getIntrinsicWidth(), h = banner.getIntrinsicHeight();
            float s = w > 0 && h > 0 ? Math.max(TILE_W / (float) w, TILE_H / (float) h) : 0;
            int dw = s > 0 ? Math.round(w * s) : TILE_W, dh = s > 0 ? Math.round(h * s) : TILE_H;
            draw(c, banner, (TILE_W - dw) / 2, (TILE_H - dh) / 2, dw, dh);
        } else {
            float[] hsv = new float[3];
            Color.colorToHSV(mainColor(icon), hsv);
            Paint p = new Paint(Paint.DITHER_FLAG);
            p.setShader(new LinearGradient(0, 0, 0, TILE_H,
                    Color.HSVToColor(new float[] {hsv[0], hsv[1] * 0.75f, 0.52f}),
                    Color.HSVToColor(new float[] {hsv[0], hsv[1] * 0.85f, 0.26f}), Shader.TileMode.CLAMP));
            c.drawRect(0, 0, TILE_W, TILE_H, p);
            int size = 116;
            if (icon != null) draw(c, icon, (TILE_W - size) / 2, (TILE_H - size) / 2, size, size);
        }
        return bmp;
    }

    /**
     * The tile's colours, blurred and dimmed until white text always reads on top.
     * White, grey and black areas take on the logo's own colour, so a white banner doesn't turn the screen grey.
     */
    static Bitmap backdrop(Bitmap tile) {
        Bitmap small = Bitmap.createBitmap(BACK_W, BACK_H, Bitmap.Config.ARGB_8888);
        new Canvas(small).drawBitmap(tile, null, new Rect(0, 0, BACK_W, BACK_H), new Paint(Paint.FILTER_BITMAP_FLAG));
        int n = BACK_W * BACK_H, main = mainColor(new BitmapDrawable(null, small));
        int[] px = new int[n];
        small.getPixels(px, 0, BACK_W, 0, 0, BACK_W, BACK_H);
        small.recycle();
        float[][] ch = new float[3][n];
        float[] hsv = new float[3];
        float mr = Color.red(main) * 0.5f, mg = Color.green(main) * 0.5f, mb = Color.blue(main) * 0.5f;
        for (int i = 0; i < n; i++) {
            Color.colorToHSV(px[i], hsv);
            float own = Math.min(1f, hsv[1] * 2f);       // how colourful this spot is by itself
            ch[0][i] = Color.red(px[i]) * own + mr * (1 - own);
            ch[1][i] = Color.green(px[i]) * own + mg * (1 - own);
            ch[2][i] = Color.blue(px[i]) * own + mb * (1 - own);
        }
        float lum = 0;
        for (int k = 0; k < 3; k++) {
            for (int pass = 0; pass < 3; pass++) { blur(ch[k], 9, true); blur(ch[k], 7, false); }
            for (float v : ch[k]) lum += v * (k == 0 ? 0.3f : k == 1 ? 0.59f : 0.11f);
        }
        float dim = Math.min(0.85f, 62f / Math.max(1f, lum / n));
        // Enlarge smoothly, with a little noise so dark gradients show no bands on a TV
        int[] out = new int[OUT_W * OUT_H];
        Random noise = new Random(1);
        for (int y = 0; y < OUT_H; y++) {
            float fy = y * (BACK_H - 1f) / (OUT_H - 1), ty = fy - (int) fy;
            int y0 = (int) fy, y1 = Math.min(BACK_H - 1, y0 + 1);
            float k = dim * (1f - 0.6f * y / OUT_H);      // darker towards the bottom
            for (int x = 0; x < OUT_W; x++) {
                float fx = x * (BACK_W - 1f) / (OUT_W - 1), tx = fx - (int) fx, grain = noise.nextFloat();
                int x0 = (int) fx, x1 = Math.min(BACK_W - 1, x0 + 1), c = 0xFF;
                for (float[] m : ch) {
                    float v = (m[y0 * BACK_W + x0] * (1 - tx) + m[y0 * BACK_W + x1] * tx) * (1 - ty)
                            + (m[y1 * BACK_W + x0] * (1 - tx) + m[y1 * BACK_W + x1] * tx) * ty;
                    c = c << 8 | Math.min(255, (int) (9 + v * k + grain));
                }
                out[y * OUT_W + x] = c;
            }
        }
        return Bitmap.createBitmap(out, OUT_W, OUT_H, Bitmap.Config.ARGB_8888);
    }


    /** Every app picture in slanted rows, like a wall of posters. Drawn once; the view shows it faintly. */
    static Bitmap wall(List<Bitmap> pictures) {
        int w = 960, h = 540, tw = 208, th = 117, gap = 16, n = pictures.size();
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.rotate(-9, w / 2f, h / 2f);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        Matrix m = new Matrix();
        for (int row = 0; row < 7; row++) for (int col = 0; col < 7; col++) {
            BitmapShader s = new BitmapShader(pictures.get((row * 5 + col) % n), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            float x = -260 + col * (tw + gap) - (row % 2) * (tw + gap) / 2f, y = -150 + row * (th + gap);
            m.setScale(tw / (float) TILE_W, th / (float) TILE_H);
            m.postTranslate(x, y);
            s.setLocalMatrix(m);
            p.setShader(s);
            c.drawRoundRect(x, y, x + tw, y + th, 14, 14, p);
        }
        // Strongest at the top, nearly gone behind the dock and grid
        c.setMatrix(null);
        p.setShader(new LinearGradient(0, h * 0.35f, 0, h, 0xFF000000, 0x40000000, Shader.TileMode.CLAMP));
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        c.drawRect(0, 0, w, h, p);
        return bmp;
    }

    /** Colours and faint pictures flattened into one solid image, so the TV only ever draws a single full-screen layer. */
    static Bitmap scene(Bitmap backdrop, Bitmap wall, float strength) {
        Bitmap bmp = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        c.drawBitmap(backdrop, null, new Rect(0, 0, 960, 540), p);
        if (wall != null) {
            p.setAlpha(Math.round(255 * strength));
            c.drawBitmap(wall, 0, 0, p);
        }
        bmp.setHasAlpha(false);
        Bitmap gpu = bmp.copy(Bitmap.Config.HARDWARE, false);
        if (gpu == null) return bmp;
        bmp.recycle();
        return gpu;
    }

    private static void blur(float[] a, int r, boolean across) {
        int len = across ? BACK_W : BACK_H, lines = across ? BACK_H : BACK_W, step = across ? 1 : BACK_W;
        float[] line = new float[len];
        for (int l = 0; l < lines; l++) {
            int start = across ? l * BACK_W : l;
            float sum = 0;
            for (int i = 0; i < len; i++) line[i] = a[start + i * step];
            for (int i = -r; i <= r; i++) sum += line[Math.max(0, Math.min(len - 1, i))];
            for (int i = 0; i < len; i++) {
                a[start + i * step] = sum / (2 * r + 1);
                sum += line[Math.min(len - 1, i + r + 1)] - line[Math.max(0, i - r)];
            }
        }
    }

    private static void draw(Canvas c, Drawable d, int l, int t, int w, int h) {
        Rect old = new Rect(d.getBounds());
        d.setBounds(l, t, l + w, t + h);
        d.draw(c);
        d.setBounds(old);
    }

    /** Weighted mean of the colourful pixels; slate grey when the icon has none. */
    private static int mainColor(Drawable d) {
        if (d == null) return 0xFF5A5A66;
        Bitmap bmp = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888);
        draw(new Canvas(bmp), d, 0, 0, 24, 24);
        double sx = 0, sy = 0, ss = 0, sum = 0;
        float[] hsv = new float[3];
        for (int y = 0; y < 24; y++) for (int x = 0; x < 24; x++) {
            int c = bmp.getPixel(x, y);
            if (Color.alpha(c) < 128) continue;
            Color.colorToHSV(c, hsv);
            double w = hsv[1] * hsv[2], rad = Math.toRadians(hsv[0]);
            sx += Math.cos(rad) * w; sy += Math.sin(rad) * w; ss += hsv[1] * w; sum += w;
        }
        bmp.recycle();
        if (sum < 12) return 0xFF5A5A66;
        float hue = (float) ((Math.toDegrees(Math.atan2(sy, sx)) + 360) % 360);
        return Color.HSVToColor(new float[] {hue, (float) Math.min(0.9, ss / sum), 0.9f});
    }

    private Art() {}
}
