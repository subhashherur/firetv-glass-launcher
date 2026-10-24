package com.ivantrj.glasslauncher;

import android.content.Context;
import android.graphics.Typeface;
import android.util.SparseArray;

/**
 * Inter (SIL OFL 1.1) is a variable font: one file, any weight, plus an optical
 * size axis. SF Pro is Apple-licensed and cannot ship here; Inter is the closest
 * open substitute for a tvOS-style UI, and the opsz axis is its Display/Text cut.
 */
final class Fonts {
    private static final SparseArray<Typeface> CACHE = new SparseArray<>();

    /** UI text: Display cut for large type, Text cut for labels and pills. */
    static Typeface sans(Context context, int weight) {
        return get(context, weight, weight <= 300 ? 32 : 14);
    }

    private static Typeface get(Context context, int weight, int opticalSize) {
        int key = weight * 100 + opticalSize;
        Typeface t = CACHE.get(key);
        if (t == null) {
            t = new Typeface.Builder(context.getAssets(), "fonts/Inter.ttf")
                    .setFontVariationSettings("'wght' " + weight + ", 'opsz' " + opticalSize)
                    .build();
            CACHE.put(key, t);
        }
        return t;
    }

    private Fonts() {}
}
