package com.ivantrj.glasslauncher;

import android.content.Intent;
import android.graphics.Bitmap;

final class AppInfo {
    final String packageName;
    final String label;
    Bitmap tile;            // ready-made picture at the exact size shown, so nothing is scaled while scrolling
    final Bitmap backdrop;  // tiny blurred version that fills the screen behind the dock
    final Intent launchIntent;

    AppInfo(String packageName, String label, Bitmap tile, Bitmap backdrop, Intent launchIntent) {
        this.packageName = packageName;
        this.label = label;
        this.tile = tile;
        this.backdrop = backdrop;
        this.launchIntent = launchIntent;
    }
}
