package com.ivantrj.glasslauncher;

import android.content.Context;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/** One app: a rounded picture that lifts towards you when selected, with its name underneath. */
final class TileView extends FrameLayout {
    static final int W = 152, H = 86, LABEL = 40;   // dp
    private static final float LIFT = 1.15f;
    private static final Interpolator UP = new PathInterpolator(0.2f, 1.35f, 0.4f, 1f), DOWN = new PathInterpolator(0.3f, 0f, 0.2f, 1f);

    final ImageView picture;
    private final TextView name;
    private final GradientDrawable shine;
    private final float density;
    private boolean lifted;

    TileView(Context context, AppInfo app) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        setClipChildren(false);
        setContentDescription(app.label);

        picture = new ImageView(context);
        picture.setScaleType(ImageView.ScaleType.FIT_XY);
        picture.setImageBitmap(app.tile);
        picture.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 14 * density); }
        });
        picture.setClipToOutline(true);
        // Light falling on the top edge, as if the tile had tilted towards the screen
        shine = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {0x52FFFFFF, 0x14FFFFFF, 0x00FFFFFF});
        shine.setCornerRadius(14 * density);
        shine.setStroke(Math.round(density), 0x40FFFFFF);
        shine.setAlpha(0);
        picture.setForeground(shine);
        addView(picture, new LayoutParams(px(W), px(H)));

        name = new TextView(context);
        name.setText(app.label);
        name.setTypeface(Fonts.sans(context, 500));
        name.setTextSize(13);
        name.setTextColor(0xFFFFFFFF);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER_HORIZONTAL);
        name.setAlpha(0);
        LayoutParams lp = new LayoutParams(px(W + 16), LayoutParams.WRAP_CONTENT);
        lp.topMargin = px(H + 12);
        lp.leftMargin = -px(8);
        addView(name, lp);
    }

    void setLifted(boolean on, boolean animate) {
        if (on == lifted && animate) return;
        lifted = on;
        setZ(on ? 1 : 0);                     // above its neighbours, so the shadow falls on them
        float scale = on ? LIFT : 1f, z = on ? 16 * density : 0;
        picture.animate().cancel();
        name.animate().cancel();
        if (!animate) {
            picture.setScaleX(scale); picture.setScaleY(scale); picture.setTranslationZ(z);
            shine.setAlpha(on ? 255 : 0); name.setAlpha(on ? 1 : 0);
            return;
        }
        int from = shine.getAlpha(), to = on ? 255 : 0;
        picture.animate().scaleX(scale).scaleY(scale).translationZ(z).setDuration(on ? 260 : 180).setInterpolator(on ? UP : DOWN)
                .setUpdateListener(a -> shine.setAlpha(from + Math.round((to - from) * a.getAnimatedFraction()))).start();
        name.animate().alpha(on ? 1 : 0).setDuration(on ? 200 : 90).start();
    }

    /** A quick dip when OK is pressed. */
    void press() {
        picture.animate().cancel();
        picture.setScaleX(LIFT * 0.94f); picture.setScaleY(LIFT * 0.94f);
        picture.animate().scaleX(LIFT).scaleY(LIFT).setDuration(180).setInterpolator(UP).setUpdateListener(null).start();
    }

    private int px(float dp) { return Math.round(dp * density); }
}
