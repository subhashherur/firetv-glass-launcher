package com.ivantrj.glasslauncher;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Finds launchable apps and splits them into the dock and the grid. Runs off the main thread. */
final class AppLoader {

    static final int MAX_DOCK = 5;

    static final class Result {
        final List<AppInfo> dock = new ArrayList<>();
        final List<AppInfo> grid = new ArrayList<>();
        Bitmap wall;   // all the app pictures, shown faintly behind everything
    }

    static Result load(Context context) {
        PackageManager pm = context.getPackageManager();
        Map<String, ActivityInfo> activities = new LinkedHashMap<>();
        // TV (leanback) activities win over phone-style ones from the same package
        collect(pm, Intent.CATEGORY_LEANBACK_LAUNCHER, activities);
        collect(pm, Intent.CATEGORY_LAUNCHER, activities);
        activities.remove(context.getPackageName());
        for (String pkg : context.getResources().getStringArray(R.array.hidden_packages)) activities.remove(pkg);
        for (String pkg : readList(context, "hidden.txt")) activities.remove(pkg);

        Map<String, AppInfo> apps = new LinkedHashMap<>();
        for (ActivityInfo ai : activities.values()) {
            AppInfo app = toApp(pm, ai);
            if (app != null) apps.put(app.packageName, app);
        }

        Result result = new Result();
        List<String> dock = readList(context, "dock.txt");
        if (dock.isEmpty()) dock = Arrays.asList(context.getResources().getStringArray(R.array.dock_packages));
        for (String pkg : dock) {
            AppInfo app = apps.remove(pkg);
            if (app != null && result.dock.size() < MAX_DOCK) result.dock.add(app);
        }
        result.grid.addAll(apps.values());
        Collator collator = Collator.getInstance();
        result.grid.sort((a, b) -> collator.compare(a.label, b.label));
        List<Bitmap> pictures = new ArrayList<>();
        for (AppInfo app : result.dock) pictures.add(app.tile);
        for (AppInfo app : result.grid) pictures.add(app.tile);
        if (!pictures.isEmpty()) result.wall = Art.wall(pictures);
        for (List<AppInfo> list : Arrays.asList(result.dock, result.grid)) for (AppInfo app : list) {
            Bitmap gpu = app.tile.copy(Bitmap.Config.HARDWARE, false);   // lives in graphics memory only
            if (gpu != null) { app.tile.recycle(); app.tile = gpu; }
        }
        return result;
    }

    /**
     * One package per line from a file in the app's private files dir. configure.sh
     * writes these over ADB: dock.txt replaces the dock from res/values/config.xml,
     * hidden.txt adds to the built-in hidden list.
     */
    static List<String> readList(Context context, String fileName) {
        List<String> pkgs = new ArrayList<>();
        File file = new File(context.getFilesDir(), fileName);
        if (!file.isFile()) return pkgs;
        try (BufferedReader r = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty() && !line.startsWith("#")) pkgs.add(line);
            }
        } catch (Exception ignored) {
        }
        return pkgs;
    }

    private static void collect(PackageManager pm, String category, Map<String, ActivityInfo> out) {
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(category);
        for (ResolveInfo ri : pm.queryIntentActivities(intent, 0)) {
            if (!out.containsKey(ri.activityInfo.packageName)) out.put(ri.activityInfo.packageName, ri.activityInfo);
        }
    }

    private static AppInfo toApp(PackageManager pm, ActivityInfo ai) {
        try {
            Intent launch = pm.getLeanbackLaunchIntentForPackage(ai.packageName);
            if (launch == null) launch = pm.getLaunchIntentForPackage(ai.packageName);
            if (launch == null) return null;
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            String label = String.valueOf(ai.loadLabel(pm));
            Drawable banner = ai.loadBanner(pm);
            if (banner == null) banner = ai.applicationInfo.loadBanner(pm);
            Bitmap tile = Art.tile(banner, banner == null ? ai.loadIcon(pm) : null), back = Art.backdrop(tile);
            return new AppInfo(ai.packageName, label, tile, back, launch);
        } catch (Exception e) {
            return null;
        }
    }

    private AppLoader() {}
}
