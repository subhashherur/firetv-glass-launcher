package com.ivantrj.glasslauncher;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;


import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Apple TV style home screen.
 *
 * Everything that scrolls lives in one view, `page`, moved by a spring. All tiles are laid
 * out once, so moving around never creates, binds or measures anything.
 * Focus is handled here, not by Android's focus search: three zones (status bar, dock, grid),
 * Up/Down move exactly one row, and the ends of a row never fall through to another zone.
 */
public class HomeActivity extends Activity {

    private static final int TOP = 0, DOCK = 1, GRID = 2;
    private static final int COLUMNS = 5;
    private static final int ITEM_INPUTS = 0, ITEM_WIFI = 1, ITEM_SETTINGS = 2;

    // Layout in dp on the 960x540 canvas of a 1080p Fire TV
    private static final int GAP = 20, STEP = TileView.W + GAP, LEFT = (960 - COLUMNS * STEP + GAP) / 2;
    private static final int DOCK_Y = 340, DOCK_PAD = 20, DOCK_FOOT = 36, GRID_Y = 506, ROW = TileView.H + 46;

    private FrameLayout root, page;
    private static final float WALL_ALPHA = 0.085f;   // how strongly the pictures behind show through

    private ImageView backA, backB, wallpaper;
    private Bitmap wall;
    private View platter;
    private LinearLayout bar, inputsMenu;
    private ImageView[] items;
    private TextView greeting, title, itemName;
    private final List<TileView> dockTiles = new ArrayList<>(), gridTiles = new ArrayList<>();

    private final List<AppInfo> dockApps = new ArrayList<>();
    private List<AppInfo> gridApps = new ArrayList<>();

    private int zone = DOCK, topIdx = 0, dockIdx = 0, gridIdx = 0;
    private String restoreGridPkg, wifi = "Wi-Fi";
    private SpringValue pageSpring;
    private TileView lifted;
    private AppInfo shownBack;

    private boolean menuOpen;
    private int menuIdx;
    private List<InputsMenu.Entry> menuEntries = new ArrayList<>();

    private boolean stopped = true, stale;
    private long wallpaperStamp = -1;
    private long loadedConfigStamp;
    private float density;
    private SharedPreferences prefs;
    private WifiManager wifiManager;
    private ConnectivityManager connectivity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final DecelerateInterpolator ease = new DecelerateInterpolator(1.8f);

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        density = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("focus", MODE_PRIVATE);
        wifiManager = getApplicationContext().getSystemService(WifiManager.class);
        connectivity = getSystemService(ConnectivityManager.class);

        build();
        getWindow().setBackgroundDrawable(null);   // the backdrop covers everything
        pageSpring = new SpringValue(210f, 1f, v -> page.setTranslationY(-v));

        zone = prefs.getInt("zone", DOCK) == GRID ? GRID : DOCK;
        dockIdx = prefs.getInt("dockIdx", 0);
        topIdx = prefs.getInt("topIdx", 0);
        restoreGridPkg = prefs.getString("gridPkg", null);

        IntentFilter pkgFilter = new IntentFilter();
        pkgFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_REPLACED);
        pkgFilter.addDataScheme("package");
        registerReceiver(packageReceiver, pkgFilter);

        loadApps();
    }

    // ---------------------------------------------------------------- building the screen

    private void build() {
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0B0B0E);
        root.setClipChildren(false);
        backA = fullScreenImage(); backB = fullScreenImage(); wallpaper = fullScreenImage();
        wallpaper.setVisibility(View.GONE);

        page = new FrameLayout(this);
        page.setClipChildren(false);
        root.addView(page, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, px(540)));

        greeting = text(17, 500, 0xB3FFFFFF);
        page.addView(greeting, at(LEFT + 2, 226));
        title = text(46, 650, 0xFFFFFFFF);
        title.setLetterSpacing(-0.025f);
        title.setIncludeFontPadding(false);
        page.addView(title, at(LEFT, 249));

        platter = new View(this);
        platter.setBackground(glass(28, 0x2EFFFFFF, 0x24FFFFFF));
        page.addView(platter, at(0, DOCK_Y - DOCK_PAD));

        // Status bar: Inputs, Wi-Fi, Settings, then the time
        bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        bar.setPadding(px(5), px(5), px(16), px(5));
        bar.setBackground(glass(21, 0x2EFFFFFF, 0x24FFFFFF));
        int[] icons = {R.drawable.ic_input, R.drawable.ic_wifi, R.drawable.ic_settings};
        items = new ImageView[icons.length];
        for (int i = 0; i < icons.length; i++) {
            ImageView v = items[i] = new ImageView(this);
            v.setImageResource(icons[i]);
            v.setPadding(px(7), px(7), px(7), px(7));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(32), px(32));
            lp.rightMargin = px(6);
            bar.addView(v, lp);
        }
        TextClock clock = new TextClock(this);
        clock.setFormat12Hour("EEE d MMM   h:mm");
        clock.setFormat24Hour("EEE d MMM   HH:mm");
        clock.setTypeface(Fonts.sans(this, 500));
        clock.setTextSize(15);
        clock.setTextColor(0xFFFFFFFF);
        clock.setPadding(px(6), 0, 0, 0);
        bar.addView(clock);
        FrameLayout.LayoutParams end = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, px(42), Gravity.TOP | Gravity.END);
        end.topMargin = px(28); end.rightMargin = px(LEFT);
        page.addView(bar, end);

        itemName = text(14, 500, 0xE6FFFFFF);
        itemName.setAlpha(0);
        FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        under.topMargin = px(78); under.rightMargin = px(LEFT + 16);
        page.addView(itemName, under);

        inputsMenu = new LinearLayout(this);
        inputsMenu.setOrientation(LinearLayout.VERTICAL);
        inputsMenu.setMinimumWidth(px(220));
        inputsMenu.setPadding(px(8), px(8), px(8), px(8));
        inputsMenu.setBackground(glass(22, 0xF22A2A30, 0x2EFFFFFF));
        inputsMenu.setVisibility(View.GONE);
        root.addView(inputsMenu, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        setContentView(root);
    }

    private ImageView fullScreenImage() {
        ImageView v = new ImageView(this);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(v, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        return v;
    }

    private TextView text(int size, int weight, int color) {
        TextView v = new TextView(this);
        v.setTextSize(size);
        v.setTypeface(Fonts.sans(this, weight));
        v.setTextColor(color);
        v.setSingleLine(true);
        return v;
    }

    private GradientDrawable glass(int radius, int fill, int edge) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(radius));
        d.setColor(fill);
        d.setStroke(Math.max(1, Math.round(dp(0.6f))), edge);
        return d;
    }

    private FrameLayout.LayoutParams at(float x, float y) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = px(x); lp.topMargin = px(y);
        return lp;
    }

    @Override
    protected void onStart() {
        super.onStart();
        stopped = false;
        IntentFilter timeFilter = new IntentFilter(Intent.ACTION_TIME_TICK);
        timeFilter.addAction(Intent.ACTION_TIME_CHANGED);
        timeFilter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(timeReceiver, timeFilter);
        connectivity.registerDefaultNetworkCallback(networkCallback);
        updateGreeting();
        updateWifi();
        loadWallpaper();
        if (stale || configStamp() != loadedConfigStamp) loadApps(); // dock.txt / hidden.txt edited
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopped = true;
        unregisterReceiver(timeReceiver);
        connectivity.unregisterNetworkCallback(networkCallback);
    }

    @Override
    protected void onPause() {
        super.onPause();
        SharedPreferences.Editor e = prefs.edit()
                .putInt("zone", zone)
                .putInt("dockIdx", dockIdx)
                .putInt("topIdx", topIdx);
        if (gridIdx < gridApps.size()) e.putString("gridPkg", gridApps.get(gridIdx).packageName);
        e.apply();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        unregisterReceiver(packageReceiver);
        io.shutdownNow();
    }

    /** Home pressed. From an app: keep the remembered focus. Already home: go back to the dock. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.getBooleanExtra("reload", false)) { // sent by configure.sh
            loadApps();
            wallpaperStamp = -1;
            loadWallpaper();
            return;
        }
        boolean wasVisible = !stopped;
        closeMenu();
        if (wasVisible && !dockApps.isEmpty()) {
            zone = DOCK;
            applyFocus(true);
        }
    }

    // ---------------------------------------------------------------- apps

    private void loadApps() {
        stale = false;
        loadedConfigStamp = configStamp();
        Context app = getApplicationContext();
        io.execute(() -> {
            AppLoader.Result result = AppLoader.load(app);
            main.post(() -> onAppsLoaded(result));
        });
    }

    private void onAppsLoaded(AppLoader.Result result) {
        String gridPkg = restoreGridPkg;
        if (gridPkg == null && gridIdx < gridApps.size()) gridPkg = gridApps.get(gridIdx).packageName;
        restoreGridPkg = null;

        for (View v : dockTiles) page.removeView(v);
        for (View v : gridTiles) page.removeView(v);
        dockTiles.clear(); gridTiles.clear(); lifted = null;
        dockApps.clear();
        dockApps.addAll(result.dock);
        gridApps = result.grid;
        wall = result.wall;
        shownBack = null;
        int n = dockApps.size();
        float dockX = (960 - n * STEP + GAP) / 2f;
        platter.setVisibility(n == 0 ? View.GONE : View.VISIBLE);
        FrameLayout.LayoutParams plate = new FrameLayout.LayoutParams(px(n * STEP - GAP + 2 * DOCK_PAD), px(DOCK_PAD + TileView.H + DOCK_FOOT));
        plate.leftMargin = px(dockX - DOCK_PAD); plate.topMargin = px(DOCK_Y - DOCK_PAD);
        platter.setLayoutParams(plate);
        // The name starts where the first dock picture does
        greeting.setTranslationX(n == 0 ? 0 : dp(dockX - LEFT));
        title.setTranslationX(n == 0 ? 0 : dp(dockX - LEFT));
        for (int i = 0; i < n; i++) dockTiles.add(addTile(dockApps.get(i), dockX + i * STEP, DOCK_Y));
        for (int i = 0; i < gridApps.size(); i++)
            gridTiles.add(addTile(gridApps.get(i), LEFT + i % COLUMNS * STEP, GRID_Y + i / COLUMNS * ROW));

        dockIdx = clamp(dockIdx, 0, dockApps.size() - 1);
        int found = -1;
        for (int i = 0; gridPkg != null && i < gridApps.size(); i++) {
            if (gridApps.get(i).packageName.equals(gridPkg)) found = i;
        }
        gridIdx = clamp(found >= 0 ? found : gridIdx, 0, gridApps.size() - 1);
        if (zone == GRID && gridApps.isEmpty()) zone = DOCK;
        if (zone == DOCK && dockApps.isEmpty()) zone = TOP;

        applyFocus(false);
    }

    private TileView addTile(AppInfo app, float x, float y) {
        TileView t = new TileView(this, app);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(TileView.W), px(TileView.H + TileView.LABEL));
        lp.leftMargin = px(x); lp.topMargin = px(y);
        page.addView(t, lp);
        return t;
    }

    private final Runnable reload = this::loadApps;
    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            // Updates arrive as a burst of messages: reload once, and only while on screen
            main.removeCallbacks(reload);
            if (stopped) stale = true; else main.postDelayed(reload, 700);
        }
    };

    // ---------------------------------------------------------------- keys

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (!handles(key)) return super.dispatchKeyEvent(event);
        if (event.getAction() != KeyEvent.ACTION_DOWN) return true;
        if (menuOpen) {
            menuKey(key);
            return true;
        }
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT: left(); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: right(); break;
            case KeyEvent.KEYCODE_DPAD_UP: up(); break;
            case KeyEvent.KEYCODE_DPAD_DOWN: down(); break;
            case KeyEvent.KEYCODE_BACK: back(); break;
            case KeyEvent.KEYCODE_MENU: openAppInfo(); break;
            default: if (event.getRepeatCount() == 0) activate(); break;
        }
        return true;
    }

    private static boolean handles(int key) {
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_MENU:
                return true;
            default:
                return false;
        }
    }

    private void left() {
        if (zone == TOP && topIdx > 0) topIdx--;
        else if (zone == DOCK && dockIdx > 0) dockIdx--;
        else if (zone == GRID && gridIdx % COLUMNS > 0) gridIdx--;
        else return;
        applyFocus(true);
    }

    private void right() {
        if (zone == TOP && topIdx < items.length - 1) topIdx++;
        else if (zone == DOCK && dockIdx < dockApps.size() - 1) dockIdx++;
        else if (zone == GRID && gridIdx % COLUMNS < COLUMNS - 1 && gridIdx + 1 < gridApps.size()) gridIdx++;
        else return;
        applyFocus(true);
    }

    private void up() {
        if (zone == TOP) return;
        if (zone == DOCK) {
            zone = TOP;
        } else if (gridIdx >= COLUMNS) {
            gridIdx -= COLUMNS;
        } else if (!dockApps.isEmpty()) {
            zone = DOCK;
            dockIdx = clamp(Math.round(gridIdx % COLUMNS - dockShift()), 0, dockApps.size() - 1);
        } else {
            zone = TOP;
        }
        applyFocus(true);
    }

    private void down() {
        if (zone == TOP && !dockApps.isEmpty()) {
            zone = DOCK;
        } else if ((zone == TOP || zone == DOCK) && !gridApps.isEmpty()) {
            gridIdx = clamp(zone == DOCK ? (int) Math.floor(dockIdx + dockShift()) : 0, 0, gridApps.size() - 1);
            zone = GRID;
        } else if (zone == GRID && gridIdx / COLUMNS < (gridApps.size() - 1) / COLUMNS) {
            // One row down; a short last row catches the focus on its last tile
            gridIdx = Math.min(gridIdx + COLUMNS, gridApps.size() - 1);
        } else {
            return;
        }
        applyFocus(true);
    }

    private void back() {
        if (zone == DOCK || dockApps.isEmpty()) return;
        zone = DOCK;
        applyFocus(true);
    }

    private void activate() {
        if (zone == TOP) {
            if (topIdx == ITEM_INPUTS) openMenu();
            else if (topIdx == ITEM_WIFI) launch(new Intent(Settings.ACTION_WIFI_SETTINGS));
            else launch(new Intent(Settings.ACTION_SETTINGS));
        } else {
            AppInfo app = focusedApp();
            if (app == null) return;
            TileView tile = focusedTile();
            tile.press();
            // The app grows out of its tile
            View from = tile.picture;
            launch(app.launchIntent, ActivityOptions.makeScaleUpAnimation(from, 0, 0, from.getWidth(), from.getHeight()).toBundle());
        }
    }

    /** Menu button on a tile opens that app's system info page (force stop, clear cache...). */
    private void openAppInfo() {
        AppInfo app = focusedApp();
        if (app == null) return;
        launch(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", app.packageName, null)));
    }

    private AppInfo focusedApp() {
        if (zone == DOCK && dockIdx < dockApps.size()) return dockApps.get(dockIdx);
        if (zone == GRID && gridIdx < gridApps.size()) return gridApps.get(gridIdx);
        return null;
    }

    private TileView focusedTile() {
        if (zone == DOCK && dockIdx < dockTiles.size()) return dockTiles.get(dockIdx);
        if (zone == GRID && gridIdx < gridTiles.size()) return gridTiles.get(gridIdx);
        return null;
    }

    private void launch(Intent intent) { launch(intent, null); }

    private void launch(Intent intent, Bundle options) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, "Can't open that here", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- focus visuals

    private void applyFocus(boolean animate) {
        TileView now = focusedTile();
        if (lifted != null && lifted != now) lifted.setLifted(false, animate);
        if (now != null) now.setLifted(true, animate);
        lifted = now;

        for (int i = 0; i < items.length; i++) {
            boolean on = zone == TOP && i == topIdx;
            items[i].setBackground(on ? circle() : null);
            items[i].setColorFilter(on ? 0xFF111114 : 0xFFFFFFFF);
            float s = on ? 1.12f : 1f;
            items[i].animate().scaleX(s).scaleY(s).setDuration(animate ? 180 : 0).setInterpolator(ease).start();
        }
        itemName.setText(topIdx == ITEM_INPUTS ? getString(R.string.inputs) : topIdx == ITEM_WIFI ? wifi : getString(R.string.settings));
        itemName.animate().alpha(zone == TOP ? 1f : 0f).setDuration(animate ? 160 : 0).start();

        // The dock sits at the bottom of the first screen; grid rows scroll to the middle
        float target = 0;
        if (zone == GRID) {
            int rows = (gridApps.size() + COLUMNS - 1) / COLUMNS;
            float centre = GRID_Y + gridIdx / COLUMNS * ROW + TileView.H / 2f - 270;
            target = dp(Math.max(0, Math.min(centre, GRID_Y + rows * ROW + 24 - 540)));
        }
        if (animate) pageSpring.animateTo(target); else pageSpring.snapTo(target);

        if (zone != GRID && dockIdx < dockApps.size()) title.setText(dockApps.get(dockIdx).label);
        float shown = zone == GRID ? 0f : 1f;
        title.animate().alpha(shown).setDuration(animate ? 160 : 0).start();
        greeting.animate().alpha(shown).setDuration(animate ? 160 : 0).start();

        // Colour follows once you pause, so holding a direction stays light work
        main.removeCallbacks(showBack);
        if (animate) main.postDelayed(showBack, 140); else showBack.run();
    }

    private final Runnable showBack = () -> {
        AppInfo app = focusedApp();
        if (app == null && shownBack == null && !dockApps.isEmpty()) app = dockApps.get(dockIdx);
        if (app == null || app == shownBack) return;
        shownBack = app;
        AppInfo wanted = app;
        Bitmap pictures = wall;
        io.execute(() -> {
            Bitmap scene = Art.scene(wanted.backdrop, pictures, WALL_ALPHA);
            main.post(() -> { if (shownBack == wanted) fadeTo(scene); });
        });
    };

    /** The new picture fades in over the old one, which is then replaced so only one layer is left to draw. */
    private void fadeTo(Bitmap scene) {
        backB.animate().cancel();
        if (backA.getDrawable() == null) {
            backA.setImageBitmap(scene);
            root.setBackground(null);
            return;
        }
        backB.setImageBitmap(scene);
        backB.setAlpha(0f);
        backB.setVisibility(View.VISIBLE);
        backB.animate().alpha(1f).setDuration(300).withEndAction(() -> {
            backA.setImageBitmap(scene);
            backB.setVisibility(View.GONE);
            backB.setImageDrawable(null);
        }).start();
    }

    private GradientDrawable circle() {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(0xFFFFFFFF);
        return d;
    }

    /** How many columns the centred dock is shifted from the grid's first column. */
    private float dockShift() { return (COLUMNS - dockApps.size()) / 2f; }

    // ---------------------------------------------------------------- inputs menu

    private void openMenu() {
        menuEntries = InputsMenu.load(this);
        inputsMenu.removeAllViews();
        menuIdx = -1;
        for (int i = 0; i < menuEntries.size(); i++) {
            InputsMenu.Entry entry = menuEntries.get(i);
            TextView row = text(16, 500, 0xFFFFFFFF);
            row.setText(entry.label);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(px(16), 0, px(16), 0);
            row.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(42)));
            if (entry.intent == null) row.setAlpha(0.55f);
            else if (menuIdx < 0) menuIdx = i;
            inputsMenu.addView(row);
        }
        updateMenuSelection();

        inputsMenu.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        float x = Math.min(bar.getLeft(), root.getWidth() - inputsMenu.getMeasuredWidth() - px(LEFT));
        float y = bar.getBottom() + dp(12);
        inputsMenu.setX(x);
        inputsMenu.setY(y - dp(8));
        inputsMenu.setAlpha(0f);
        inputsMenu.setVisibility(View.VISIBLE);
        inputsMenu.animate().alpha(1f).y(y).setDuration(180).setInterpolator(ease).start();
        menuOpen = true;
        itemName.animate().alpha(0f).setDuration(100).start();
    }

    private void closeMenu() {
        if (!menuOpen) return;
        menuOpen = false;
        if (zone == TOP) itemName.animate().alpha(1f).setDuration(160).start();
        inputsMenu.animate().alpha(0f).setDuration(120)
                .withEndAction(() -> inputsMenu.setVisibility(View.GONE)).start();
    }

    private void menuKey(int key) {
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_UP:
                for (int i = menuIdx - 1; i >= 0; i--) if (menuEntries.get(i).intent != null) { menuIdx = i; break; }
                updateMenuSelection();
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                for (int i = menuIdx + 1; i < menuEntries.size(); i++) if (menuEntries.get(i).intent != null) { menuIdx = i; break; }
                updateMenuSelection();
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
                if (menuIdx >= 0) {
                    closeMenu();
                    launch(menuEntries.get(menuIdx).intent);
                }
                break;
            default: // Back, Left, Right, Menu close it
                closeMenu();
        }
    }

    private void updateMenuSelection() {
        for (int i = 0; i < inputsMenu.getChildCount(); i++) {
            TextView row = (TextView) inputsMenu.getChildAt(i);
            row.setBackground(i == menuIdx ? glass(14, 0xFFFFFFFF, 0) : null);
            row.setTextColor(i == menuIdx ? 0xFF111114 : 0xFFFFFFFF);
        }
    }

    // ---------------------------------------------------------------- clock, greeting, wifi, wallpaper

    private final BroadcastReceiver timeReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { updateGreeting(); }
    };

    private void updateGreeting() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        String text = hour < 5 ? "Good night" : hour < 12 ? "Good morning" : hour < 18 ? "Good afternoon"
                : hour < 22 ? "Good evening" : "Good night";
        greeting.setText(text);
    }

    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network n) { main.post(HomeActivity.this::updateWifi); }
        @Override public void onLost(Network n) { main.post(HomeActivity.this::updateWifi); }
        @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { main.post(HomeActivity.this::updateWifi); }
    };

    private void updateWifi() {
        Network network = connectivity.getActiveNetwork();
        NetworkCapabilities caps = network == null ? null : connectivity.getNetworkCapabilities(network);
        String text;
        if (caps == null) {
            text = "Offline";
        } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            text = "Ethernet";
        } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            WifiInfo info = wifiManager.getConnectionInfo();
            String ssid = info == null ? null : info.getSSID();
            if (ssid == null || ssid.equals(WifiManager.UNKNOWN_SSID) || ssid.isEmpty()) {
                text = "Wi-Fi"; // name hidden: location permission or location mode is off
            } else {
                text = ssid.startsWith("\"") && ssid.endsWith("\"") ? ssid.substring(1, ssid.length() - 1) : ssid;
            }
        } else {
            text = "Connected";
        }
        wifi = text;
        if (zone == TOP && topIdx == ITEM_WIFI) itemName.setText(text);
    }

    /** Optional wallpaper: wallpaper.jpg or wallpaper.png in the app's files dir (see configure.sh). */
    private void loadWallpaper() {
        File file = null;
        for (String name : new String[] {"wallpaper.jpg", "wallpaper.png"}) {
            File f = new File(getFilesDir(), name);
            if (f.isFile()) { file = f; break; }
        }
        long stamp = file == null ? 0 : file.lastModified() + file.length();
        if (stamp == wallpaperStamp) return;
        wallpaperStamp = stamp;
        if (file == null) {
            wallpaper.setImageDrawable(null);
            wallpaper.setVisibility(View.GONE);
            backA.setVisibility(View.VISIBLE);
            return;
        }
        String path = file.getAbsolutePath();
        int screenW = getResources().getDisplayMetrics().widthPixels;
        io.execute(() -> {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            o.inSampleSize = 1;
            while (o.outWidth / (o.inSampleSize * 2) >= screenW) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            o.inPreferredConfig = Bitmap.Config.RGB_565; // half the memory, fine for a dimmed photo
            Bitmap bmp = BitmapFactory.decodeFile(path, o);
            main.post(() -> {
                wallpaper.setImageBitmap(bmp);
                wallpaper.setColorFilter(Color.argb(115, 0, 0, 0), PorterDuff.Mode.SRC_ATOP);
                wallpaper.setVisibility(bmp == null ? View.GONE : View.VISIBLE);
                backA.setVisibility(bmp == null ? View.VISIBLE : View.GONE);
            });
        });
    }

    // ---------------------------------------------------------------- helpers

    /** Changes whenever dock.txt or hidden.txt is added, edited or removed. */
    private long configStamp() {
        long stamp = 0;
        for (String name : new String[] {"dock.txt", "hidden.txt"}) {
            File f = new File(getFilesDir(), name);
            if (f.isFile()) stamp = stamp * 31 + f.lastModified() + f.length();
        }
        return stamp;
    }

    private float dp(float v) { return v * density; }

    private int px(float v) { return Math.round(v * density); }

    private static int clamp(int v, int min, int max) { return max < min ? min : Math.max(min, Math.min(max, v)); }
}
