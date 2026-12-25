package com.cleantv.launcher;

import android.animation.ArgbEvaluator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int TOP = 0, DOCK = 1, GRID = 2, MENU = 3;
    private static final float LIFT = 1.08f;

    private static final class Input {
        String id;
        CharSequence label;
        boolean tuner, hdmi, connected;
    }

    private AppRepository repo = new AppRepository();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<Input> inputs = new ArrayList<>();

    private FrameLayout root;
    private ScrollView scroll;
    private View hero, dockBand, glow, bottomSpace;
    private RecyclerView dockRv, gridRv;
    private TextView clock, date, gridTitle;
    private TextView[] pills;
    private TextView wifiPill;
    private LinearLayout inputsMenu;
    private GlassHighlight highlight;
    private ImageView wallpaper;

    // Rotating background pictures: online (Bing daily) cached in files/wallpapers/online/, local
    // pictures in files/wallpapers/, and the bundled assets copied there when the dir is empty.
    private int wpIndex;
    private long wpIntervalMs, wpLastChange;
    private boolean wpLoading, onlineWallpapers;
    private Runnable wpTick;
    private final ExecutorService netIo = Executors.newSingleThreadExecutor();
    private static final long WP_MIN_GAP_MS = 15000;
    private static final String BING_URL =
            "https://www.bing.com/HPImageArchive.aspx?format=js&idx=0&n=8&mkt=ru-RU";
    private static final long ONLINE_CHECK_MS = 60L * 60L * 1000L;
    private static final int ONLINE_KEEP = 16;

    private float dp, radius;
    private int columns, cardH, gap;
    private Typeface thin, regular;

    private int zone = DOCK, topIdx, dockIdx, gridIdx, menuIdx;
    private String shownOrder;
    private View lifted;
    private ObjectAnimator scrollAnim;
    private ValueAnimator glowAnim;
    private int glowColor = Color.TRANSPARENT;
    private boolean resumed, dpiLaunching;
    private SkeletonAdapter.Shimmer shimmer;
    private List<String> dpiApps;
    private SharedPreferences prefs;
    private ConnectivityManager cm;

    private final BroadcastReceiver timeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            updateClock();
        }
    };

    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            reloadApps();
        }
    };

    private final ConnectivityManager.NetworkCallback netCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onCapabilitiesChanged(Network n, NetworkCapabilities caps) {
            main.post(() -> updateNetwork(caps));
        }

        @Override
        public void onLost(Network n) {
            main.post(() -> updateNetwork(null));
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        dp = getResources().getDisplayMetrics().density;
        columns = getResources().getInteger(R.integer.columns);
        prefs = getSharedPreferences("launcher", MODE_PRIVATE);
        dpiApps = Arrays.asList(getResources().getStringArray(R.array.dpi_apps));

        root = findViewById(R.id.root);
        scroll = findViewById(R.id.scroll);
        hero = findViewById(R.id.hero);
        dockBand = findViewById(R.id.dockBand);
        glow = findViewById(R.id.glow);
        bottomSpace = findViewById(R.id.bottomSpace);
        dockRv = findViewById(R.id.dock);
        gridRv = findViewById(R.id.grid);
        clock = findViewById(R.id.clock);
        date = findViewById(R.id.date);
        gridTitle = findViewById(R.id.gridTitle);
        inputsMenu = findViewById(R.id.inputsMenu);
        highlight = findViewById(R.id.highlight);
        wallpaper = findViewById(R.id.wallpaper);
        pills = new TextView[]{findViewById(R.id.pillInputs), findViewById(R.id.pillWifi),
                findViewById(R.id.pillApps), findViewById(R.id.pillSettings)};
        wifiPill = pills[1];
        // A stick or box with no TV inputs has nothing to list: drop the Inputs pill instead of showing
        // a button that opens nothing.
        loadInputs();
        if (inputs.isEmpty()) {
            pills[0].setVisibility(View.GONE);
            pills = new TextView[]{pills[1], pills[2], pills[3]};
        }
        wpIntervalMs = getResources().getInteger(R.integer.wallpaper_interval_sec) * 1000L;
        onlineWallpapers = getResources().getBoolean(R.bool.online_wallpapers);

        thin = font(R.integer.clock_weight);
        regular = font(R.integer.body_weight);
        clock.setTypeface(thin);
        for (TextView t : new TextView[]{date, gridTitle}) t.setTypeface(regular);

        layoutGeometry();
        styleChrome();
        ensureBundledWallpapers();
        loadWallpaper();
        maybeRefreshOnline();
        showSkeletons();
        reloadApps();

        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pf.addDataScheme("package");
        registerReceiver(packageReceiver, pf);

        cm = getSystemService(ConnectivityManager.class);
        cm.registerDefaultNetworkCallback(netCallback);
        updateNetwork(cm.getNetworkCapabilities(cm.getActiveNetwork()));
    }

    @Override
    protected void onDestroy() {
        stopWallpaperTimer();
        unregisterReceiver(packageReceiver);
        cm.unregisterNetworkCallback(netCallback);
        if (shimmer != null) shimmer.stop();
        netIo.shutdownNow();
        io.shutdown();
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        IntentFilter tf = new IntentFilter(Intent.ACTION_TIME_TICK);
        tf.addAction(Intent.ACTION_TIME_CHANGED);
        tf.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(timeReceiver, tf);
        updateClock();
        startWallpaperTimer();
        maybeRefreshOnline();
        // Returning from the icon settings screen: rebuild the row if the owner changed the list/order.
        if (shownOrder != null && !shownOrder.equals(AppRepository.orderKey(this))) reloadApps();
        // Back home from an app that needed the DPI bypass: switch it off. The flag lives in prefs
        // so it survives the launcher being killed while the app was open.
        if (!dpiLaunching && prefs.getBoolean("dpi_on", false)) {
            prefs.edit().putBoolean("dpi_on", false).apply();
            dpi("only_stop");
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        stopWallpaperTimer();
        unregisterReceiver(timeReceiver);
        rememberFocus();
        super.onPause();
    }

    /** Home pressed while already home: close menus and return to the dock. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!resumed) return;
        if (zone == MENU) hideMenu();
        if (!repo.dock.isEmpty()) zone = DOCK;
        applyFocus(true);
        // Coming back to Home after a while shows a fresh background picture.
        if (SystemClock.uptimeMillis() - wpLastChange > WP_MIN_GAP_MS) nextWallpaper();
    }

    @Override
    public void onBackPressed() {
        // Home has nowhere to go back to.
    }

    // ---- layout ----

    private Typeface font(int weightRes) {
        try {
            return new Typeface.Builder(getAssets(), getString(R.string.font_file))
                    .setFontVariationSettings("'wght' " + getResources().getInteger(weightRes))
                    .build();
        } catch (RuntimeException e) {
            return Typeface.DEFAULT;
        }
    }

    private void layoutGeometry() {
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int side = px(64), bandMargin = px(40);
        gap = px(28);
        boolean iconTiles = getResources().getBoolean(R.bool.tiles_no_background);
        radius = iconTiles ? px(20) : px(14);
        int natural = (screenW - 2 * side - (columns - 1) * gap) / columns;
        // App icons are 4:3 glass tiles capped at 150dp wide; wide banner cards cap at 180dp. Either way
        // the row is centered instead of stretching three apps across the whole screen.
        int tileW = Math.min(natural, px(iconTiles ? 150 : 180));
        cardH = iconTiles ? tileW * 3 / 4 : tileW * 9 / 16;
        int rowW = Math.min(columns * (tileW + gap), screenW - 2 * bandMargin);
        dockRv.setPadding(0, 0, 0, 0);
        gridRv.setPadding(0, 0, 0, 0);
        FrameLayout.LayoutParams dlp = (FrameLayout.LayoutParams) dockRv.getLayoutParams();
        dlp.width = rowW;
        dlp.gravity = Gravity.CENTER_HORIZONTAL;
        LinearLayout.LayoutParams glp = (LinearLayout.LayoutParams) gridRv.getLayoutParams();
        glp.width = rowW;
        glp.gravity = Gravity.CENTER_HORIZONTAL;
        for (RecyclerView rv : new RecyclerView[]{dockRv, gridRv}) {
            rv.setLayoutManager(new GridLayoutManager(this, columns));
            rv.setNestedScrollingEnabled(false);
            rv.setItemAnimator(null);
            rv.setFocusable(false);
            rv.setDescendantFocusability(RecyclerView.FOCUS_BLOCK_DESCENDANTS);
        }

        int labelSpace = px(10) + px(30);
        int bandH = dockBand.getPaddingTop() + dockBand.getPaddingBottom() + cardH + labelSpace;
        // Use the whole height above the dock for the hero: on Android 9 font metrics are taller, and
        // leaving a gap below used to push the focused app title onto the date line.
        hero.getLayoutParams().height = Math.max(bandH, screenH - bandH);
        bottomSpace.getLayoutParams().height = screenH;
    }

    private void styleChrome() {
        if (getResources().getBoolean(R.bool.tiles_no_background)) {
            // Icons only: no dock band, so the wallpaper shows through.
            dockBand.setBackground(null);
        } else {
            GradientDrawable band = new GradientDrawable();
            band.setColor(0xB3161619);
            band.setCornerRadius(px(30));
            band.setStroke(Math.max(1, px(1) / 2), 0x14FFFFFF);
            dockBand.setBackground(band);
        }

        for (TextView p : pills) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0x24FFFFFF);
            bg.setCornerRadius(px(24));
            p.setBackground(bg);
            p.setTypeface(regular);
        }

        GradientDrawable menu = new GradientDrawable();
        menu.setColor(0xFA1C1C1F);
        menu.setCornerRadius(px(22));
        menu.setStroke(px(1), 0x26FFFFFF);
        inputsMenu.setBackground(menu);

        // A circular radial gradient stretched horizontally reads as a soft ambient glow.
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setGradientRadius(px(210));
        g.setColors(new int[]{Color.TRANSPARENT, Color.TRANSPARENT});
        glow.setBackground(g);
        glow.getLayoutParams().width = px(420);
        glow.getLayoutParams().height = px(420);
        ((FrameLayout.LayoutParams) glow.getLayoutParams()).setMarginStart(px(60));
        ((FrameLayout.LayoutParams) glow.getLayoutParams()).bottomMargin = -px(170);
        glow.setScaleX(2.3f);
    }

    private static boolean isPicture(File f) {
        if (!f.isFile() || f.length() < 1024) return false;
        String n = f.getName().toLowerCase(Locale.ROOT);
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp");
    }

    /**
     * Pictures to rotate: freshly downloaded online ones first (newest date first), then local pictures
     * from files/wallpapers/ and the external files dir, then the single wallpaper_file.
     */
    private List<File> wallpaperFiles() {
        List<File> online = new ArrayList<>();
        File od = new File(getFilesDir(), "wallpapers/online");
        File[] ofs = od.listFiles();
        if (ofs != null) for (File f : ofs) if (isPicture(f)) online.add(f);
        online.sort((a, b) -> b.getName().compareToIgnoreCase(a.getName()));

        List<File> local = new ArrayList<>();
        File[] dirs = {new File(getFilesDir(), "wallpapers"), new File(getExternalFilesDir(null), "wallpapers")};
        for (File dir : dirs) {
            File[] fs = dir.listFiles();
            if (fs == null) continue;
            for (File f : fs) if (isPicture(f)) local.add(f);
        }
        local.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));

        List<File> out = new ArrayList<>(online);
        out.addAll(local);
        if (out.isEmpty()) {
            File f = new File(getExternalFilesDir(null), getString(R.string.wallpaper_file));
            if (isPicture(f)) out.add(f);
        }
        return out;
    }

    /** First run: copy the bundled fallback pictures into files/wallpapers/ so offline still has a background. */
    private void ensureBundledWallpapers() {
        File dir = new File(getFilesDir(), "wallpapers");
        if (!dir.isDirectory() && !dir.mkdirs()) return;
        File[] existing = dir.listFiles();
        if (existing != null) for (File f : existing) if (isPicture(f)) return;
        try {
            String[] names = getAssets().list("wallpapers");
            if (names == null) return;
            for (String n : names) {
                String lower = n.toLowerCase(Locale.ROOT);
                if (!(lower.endsWith(".jpg") || lower.endsWith(".png") || lower.endsWith(".jpeg") || lower.endsWith(".webp")))
                    continue;
                File out = new File(dir, n);
                try (InputStream in = getAssets().open("wallpapers/" + n); FileOutputStream fo = new FileOutputStream(out)) {
                    byte[] buf = new byte[8192];
                    int r;
                    while ((r = in.read(buf)) > 0) fo.write(buf, 0, r);
                }
            }
        } catch (Exception ignored) {
        }
    }

    /** Once an hour (or when no online picture is cached yet) fetch the daily Bing wallpapers in the background. */
    private void maybeRefreshOnline() {
        if (!onlineWallpapers) return;
        long now = System.currentTimeMillis();
        if (now - prefs.getLong("wp_online_check", 0L) < ONLINE_CHECK_MS && hasOnline()) return;
        prefs.edit().putLong("wp_online_check", now).apply();
        netIo.execute(this::downloadBingWallpapers);
    }

    private boolean hasOnline() {
        File[] fs = new File(getFilesDir(), "wallpapers/online").listFiles();
        if (fs != null) for (File f : fs) if (isPicture(f)) return true;
        return false;
    }

    private void downloadBingWallpapers() {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(BING_URL).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(10000);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android TV) CleanTVLauncher/1.0");
            if (c.getResponseCode() != 200) return;
            String json = readAll(c.getInputStream());
            JSONArray imgs = new JSONObject(json).optJSONArray("images");
            if (imgs == null) return;
            File dir = new File(getFilesDir(), "wallpapers/online");
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            boolean added = false;
            for (int i = 0; i < imgs.length(); i++) {
                JSONObject o = imgs.optJSONObject(i);
                if (o == null) continue;
                String base = o.optString("urlbase"), day = o.optString("startdate");
                if (base.isEmpty() || day.isEmpty() || !day.matches("[0-9]{8}")) continue;
                File out = new File(dir, "online-" + day + ".jpg");
                if (out.isFile() && out.length() > 50000) continue;
                if (downloadFile("https://www.bing.com" + base + "_1920x1080.jpg", out)) added = true;
            }
            pruneOnline(dir);
            if (added) main.post(this::onOnlineAdded);
        } catch (Exception ignored) {
            // Offline or blocked: keep rotating the cached / bundled pictures.
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private void onOnlineAdded() {
        if (!resumed || isFinishing()) return;
        // New pictures arrived: show today's one now, then keep rotating through the pool.
        wpIndex = 0;
        showWallpaper(0, wallpaper.getVisibility() == View.VISIBLE);
    }

    private boolean downloadFile(String url, File out) {
        HttpURLConnection c = null;
        File tmp = new File(out.getPath() + ".part");
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android TV) CleanTVLauncher/1.0");
            if (c.getResponseCode() != 200) return false;
            long total = 0;
            try (InputStream in = c.getInputStream(); FileOutputStream fo = new FileOutputStream(tmp)) {
                byte[] buf = new byte[8192];
                int r;
                while ((r = in.read(buf)) > 0) {
                    fo.write(buf, 0, r);
                    total += r;
                }
            }
            if (total < 50000) {
                tmp.delete();
                return false;
            }
            if (out.exists()) out.delete();
            return tmp.renameTo(out);
        } catch (Exception e) {
            tmp.delete();
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static void pruneOnline(File dir) {
        File[] fs = dir.listFiles();
        if (fs == null || fs.length <= ONLINE_KEEP) return;
        List<File> list = new ArrayList<>();
        for (File f : fs) if (f.getName().endsWith(".jpg") && !f.getName().endsWith(".part")) list.add(f);
        list.sort((a, b) -> b.getName().compareToIgnoreCase(a.getName()));
        for (int i = ONLINE_KEEP; i < list.size(); i++) list.get(i).delete();
    }

    private static String readAll(InputStream in) throws java.io.IOException {
        try (InputStream s = in) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            while ((r = s.read(buf)) > 0) bo.write(buf, 0, r);
            return bo.toString("UTF-8");
        }
    }

    private void loadWallpaper() {
        List<File> files = wallpaperFiles();
        if (files.isEmpty()) return;
        wpIndex = Math.floorMod(prefs.getInt("wp_index", 0), files.size());
        showWallpaper(wpIndex, false);
    }

    private void showWallpaper(int idx, boolean fade) {
        List<File> files = wallpaperFiles();
        if (files.isEmpty() || wpLoading) return;
        final int n = Math.floorMod(idx, files.size());
        final File f = files.get(n);
        wpLoading = true;
        io.execute(() -> {
            Bitmap b = decodeWallpaper(f);
            main.post(() -> {
                wpLoading = false;
                if (isFinishing() || isDestroyed()) {
                    if (b != null) b.recycle();
                    return;
                }
                wpIndex = n;
                wpLastChange = SystemClock.uptimeMillis();
                prefs.edit().putInt("wp_index", n).apply();
                applyWallpaper(b, fade);
            });
        });
    }

    private Bitmap decodeWallpaper(File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        int target = Math.max(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels);
        int sample = 1;
        while (o.outWidth / (sample * 2) >= target) sample *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample;
        d.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(f.getPath(), d);
    }

    private void applyWallpaper(Bitmap b, boolean fade) {
        if (b == null) return;
        int dim = getResources().getInteger(R.integer.wallpaper_dim);
        Drawable current = wallpaper.getDrawable();
        Bitmap old = current instanceof BitmapDrawable ? ((BitmapDrawable) current).getBitmap() : null;
        wallpaper.animate().cancel();
        if (!fade || wallpaper.getVisibility() != View.VISIBLE || old == null) {
            wallpaper.setImageBitmap(b);
            wallpaper.setColorFilter(Color.argb(dim, 0, 0, 0), PorterDuff.Mode.SRC_ATOP);
            wallpaper.setVisibility(View.VISIBLE);
            wallpaper.setAlpha(1f);
            if (old != null && old != b && !old.isRecycled()) old.recycle();
            return;
        }
        // Cross-fade: fade the old picture out, swap, fade the new one in, then free the old bitmap.
        wallpaper.animate().alpha(0f).setDuration(500).withEndAction(() -> {
            wallpaper.setImageBitmap(b);
            wallpaper.setColorFilter(Color.argb(dim, 0, 0, 0), PorterDuff.Mode.SRC_ATOP);
            wallpaper.setAlpha(0f);
            wallpaper.animate().alpha(1f).setDuration(900).withEndAction(() -> {
                if (old != b && !old.isRecycled()) old.recycle();
            }).start();
        }).start();
    }

    private void nextWallpaper() {
        List<File> files = wallpaperFiles();
        if (files.size() < 2) return;
        showWallpaper(wpIndex + 1, true);
    }

    private void startWallpaperTimer() {
        stopWallpaperTimer();
        if (wpIntervalMs <= 0) return;
        wpTick = new Runnable() {
            @Override
            public void run() {
                nextWallpaper();
                main.postDelayed(this, wpIntervalMs);
            }
        };
        main.postDelayed(wpTick, wpIntervalMs);
    }

    private void stopWallpaperTimer() {
        if (wpTick != null) main.removeCallbacks(wpTick);
        wpTick = null;
    }

    private int px(float v) {
        return Math.round(v * dp);
    }

    // ---- data ----

    private void reloadApps() {
        io.execute(() -> {
            AppRepository r = new AppRepository();
            r.load(this);
            main.post(() -> showApps(r));
        });
    }

    /** Cold start: placeholder plates in the last known counts, so the first frame is never an empty band. */
    private void showSkeletons() {
        int dockN = prefs.getInt("dock_n", columns), gridN = prefs.getInt("grid_n", columns);
        shimmer = new SkeletonAdapter.Shimmer();
        dockRv.setAdapter(new SkeletonAdapter(shimmer, dockN, cardH, gap, radius));
        gridRv.setAdapter(new SkeletonAdapter(shimmer, gridN, cardH, gap, radius));
        gridTitle.setVisibility(gridN == 0 ? View.GONE : View.VISIBLE);
        shimmer.start();
    }

    private void showApps(AppRepository r) {
        boolean first = shimmer != null;
        if (first) {
            shimmer.stop();
            shimmer = null;
        }
        repo = r;
        // The number of home icons drives the column count (1..6), so adding/removing icons via the
        // settings screen keeps them in one centered row and sized to fit.
        int cols = repo.dock.isEmpty() ? getResources().getInteger(R.integer.columns)
                : clamp(repo.dock.size(), 1, LauncherSettingsActivity.MAX_HOME);
        if (cols != columns) {
            columns = cols;
            layoutGeometry();
        }
        lifted = null;
        dockRv.setAdapter(new TileAdapter(repo.dock, cardH, gap, radius, regular, first));
        gridRv.setAdapter(new TileAdapter(repo.grid, cardH, gap, radius, regular, first));
        gridTitle.setVisibility(repo.grid.isEmpty() ? View.GONE : View.VISIBLE);
        prefs.edit().putInt("dock_n", repo.dock.size()).putInt("grid_n", repo.grid.size()).apply();
        shownOrder = AppRepository.orderKey(this);
        if (zone != MENU && zone != TOP) restoreFocus();
        afterLayout(() -> applyFocus(false));
    }

    private void restoreFocus() {
        String pkg = prefs.getString("pkg", null);
        zone = repo.dock.isEmpty() ? (repo.grid.isEmpty() ? TOP : GRID) : DOCK;
        dockIdx = Math.min(dockIdx, Math.max(0, repo.dock.size() - 1));
        gridIdx = Math.min(gridIdx, Math.max(0, repo.grid.size() - 1));
        if (pkg == null) return;
        for (int i = 0; i < repo.dock.size(); i++)
            if (repo.dock.get(i).pkg.equals(pkg)) {
                zone = DOCK;
                dockIdx = i;
                return;
            }
        for (int i = 0; i < repo.grid.size(); i++)
            if (repo.grid.get(i).pkg.equals(pkg)) {
                zone = GRID;
                gridIdx = i;
                return;
            }
    }

    private void rememberFocus() {
        AppRepository.App a = focusedApp();
        if (a != null) prefs.edit().putString("pkg", a.pkg).apply();
    }

    private AppRepository.App focusedApp() {
        if (zone == DOCK && dockIdx < repo.dock.size()) return repo.dock.get(dockIdx);
        if (zone == GRID && gridIdx < repo.grid.size()) return repo.grid.get(gridIdx);
        return null;
    }

    private void afterLayout(Runnable r) {
        root.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                r.run();
                return true;
            }
        });
        root.invalidate();
    }

    // ---- keys and focus ----

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean ours;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_BACK:
                ours = true;
                break;
            default:
                ours = false;
        }
        if (!ours) return super.dispatchKeyEvent(e);
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: move(-1, 0); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: move(1, 0); break;
            case KeyEvent.KEYCODE_DPAD_UP: move(0, -1); break;
            case KeyEvent.KEYCODE_DPAD_DOWN: move(0, 1); break;
            case KeyEvent.KEYCODE_BACK: back(); break;
            default:
                if (e.getRepeatCount() == 0) activate();
        }
        return true;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private int rowLength(int row) {
        return Math.min(columns, repo.grid.size() - row * columns);
    }

    private void move(int dx, int dy) {
        switch (zone) {
            case TOP:
                if (dx != 0) topIdx = clamp(topIdx + dx, 0, pills.length - 1);
                else if (dy > 0 && !repo.dock.isEmpty()) zone = DOCK;
                else if (dy > 0 && !repo.grid.isEmpty()) zone = GRID;
                break;
            case DOCK:
                if (dx != 0) dockIdx = clamp(dockIdx + dx, 0, repo.dock.size() - 1);
                else if (dy < 0) zone = TOP;
                else if (!repo.grid.isEmpty()) {
                    zone = GRID;
                    gridIdx = Math.min(dockIdx % columns, rowLength(0) - 1);
                }
                break;
            case GRID: {
                int row = gridIdx / columns, col = gridIdx % columns;
                int rows = (repo.grid.size() + columns - 1) / columns;
                if (dx != 0) {
                    gridIdx = row * columns + clamp(col + dx, 0, rowLength(row) - 1);
                } else if (dy < 0) {
                    if (row > 0) gridIdx = (row - 1) * columns + col;
                    else if (!repo.dock.isEmpty()) {
                        zone = DOCK;
                        dockIdx = Math.min(col, repo.dock.size() - 1);
                    } else zone = TOP;
                } else if (row + 1 < rows) {
                    gridIdx = (row + 1) * columns + Math.min(col, rowLength(row + 1) - 1);
                }
                break;
            }
            case MENU:
                if (dy != 0) menuIdx = clamp(menuIdx + dy, 0, inputsMenu.getChildCount() - 1);
                break;
        }
        applyFocus(true);
    }

    private void back() {
        if (zone == MENU) {
            hideMenu();
            zone = TOP;
        } else if (zone == GRID || zone == TOP) {
            zone = repo.dock.isEmpty() ? zone : DOCK;
        }
        applyFocus(true);
    }

    private void activate() {
        switch (zone) {
            case TOP: {
                TextView pill = pills[topIdx];
                if (pill.getId() == R.id.pillInputs) showInputs();
                else if (pill.getId() == R.id.pillWifi) start(new Intent(Settings.ACTION_WIFI_SETTINGS));
                else if (pill.getId() == R.id.pillApps) start(new Intent(this, LauncherSettingsActivity.class));
                else start(new Intent(Settings.ACTION_SETTINGS));
                break;
            }
            case DOCK:
            case GRID:
                AppRepository.App a = focusedApp();
                if (a != null) {
                    rememberFocus();
                    if (dpiApps.contains(a.pkg)) startWithDpi(a.intent);
                    else start(a.intent);
                }
                break;
            case MENU:
                if (menuIdx < inputs.size()) switchInput(inputs.get(menuIdx));
                hideMenu();
                zone = TOP;
                applyFocus(false);
                break;
        }
    }

    private void start(Intent i) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, e.getClass().getSimpleName(), Toast.LENGTH_SHORT).show();
        }
    }

    /** Start the DPI bypass, give its VPN a moment to come up, then open the app. */
    private void startWithDpi(Intent app) {
        // The toggle activity finishes at once and resumes us; dpiLaunching keeps onResume from stopping it.
        dpiLaunching = true;
        dpi("only_start");
        main.postDelayed(() -> {
            prefs.edit().putBoolean("dpi_on", true).apply();
            dpiLaunching = false;
            start(app);
        }, getResources().getInteger(R.integer.dpi_delay_ms));
    }

    /** ByeByeDPI's exported ToggleActivity takes only_start / only_stop extras. */
    private void dpi(String action) {
        ComponentName c = ComponentName.unflattenFromString(getString(R.string.dpi_toggle));
        start(new Intent().setComponent(c).putExtra(action, true));
    }

    /** The view the glass plate should cover for the current focus. */
    private View focusTarget() {
        switch (zone) {
            case TOP: return pills[topIdx];
            case DOCK: return card(dockRv, dockIdx);
            case GRID: return card(gridRv, gridIdx);
            case MENU: return inputsMenu.getChildAt(menuIdx);
        }
        return null;
    }

    private static View card(RecyclerView rv, int pos) {
        RecyclerView.LayoutManager lm = rv.getLayoutManager();
        View item = lm == null ? null : lm.findViewByPosition(pos);
        return item == null ? null : item.findViewById(R.id.card);
    }

    private void applyFocus(boolean animate) {
        // Placeholders take no focus; the top bar does, it is real from the first frame.
        if (shimmer != null && zone != TOP && zone != MENU) return;
        View target = focusTarget();
        if (target == null) return;
        if (lifted != null && lifted != target) lift(lifted, false);
        lift(target, true);
        lifted = target;

        int scrollTo = scrollTarget();
        if (scrollAnim != null) scrollAnim.cancel();
        if (scroll.getScrollY() != scrollTo) {
            if (animate) {
                scrollAnim = ObjectAnimator.ofInt(scroll, "scrollY", scrollTo);
                scrollAnim.setDuration(450);
                scrollAnim.setInterpolator(new DecelerateInterpolator(2f));
                scrollAnim.start();
            } else {
                scroll.scrollTo(0, scrollTo);
            }
        }

        Rect r = new Rect(0, 0, target.getWidth(), target.getHeight());
        root.offsetDescendantRectToMyCoords(target, r);
        if (zone != MENU) r.offset(0, scroll.getScrollY() - scrollTo);
        RectF plate = new RectF(r);
        float corner;
        if (zone == DOCK || zone == GRID) {
            plate.inset(-(r.width() * (LIFT - 1) / 2 + px(6)), -(r.height() * (LIFT - 1) / 2 + px(6)));
            corner = radius * LIFT + px(6);
        } else if (zone == MENU) {
            plate.inset(px(8), px(1));
            corner = px(14);
        } else {
            corner = r.height() / 2f;
        }
        highlight.moveTo(plate, corner, animate);
        updateDockTitle();
    }

    private void lift(View v, boolean on) {
        if (v.getId() == R.id.card) {
            v.animate().scaleX(on ? LIFT : 1).scaleY(on ? LIFT : 1).setDuration(300)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
            View label = ((View) v.getParent()).findViewById(R.id.label);
            label.animate().alpha(on ? 1 : 0).setDuration(on ? 280 : 180).start();
        } else if (v instanceof TextView) {
            ((TextView) v).setTextColor(on ? 0xFFFFFFFF : 0xCCFFFFFF);
        }
    }

    private int scrollTarget() {
        if (zone != GRID) return 0;
        RecyclerView.LayoutManager lm = gridRv.getLayoutManager();
        View item = lm == null ? null : lm.findViewByPosition(gridIdx);
        if (item == null) return scroll.getScrollY();
        return Math.max(0, gridRv.getTop() + item.getTop() - px(150));
    }

    /** Only the glow behind the focused app remains; the app name lives under the icon itself. */
    private void updateDockTitle() {
        boolean show = zone == DOCK && dockIdx < repo.dock.size();
        if (show) animateGlow(repo.dock.get(dockIdx).color);
        glow.animate().alpha(show ? 1 : 0).setDuration(show ? 520 : 260).start();
    }

    private void animateGlow(int color) {
        if (color == glowColor) return;
        if (glowAnim != null) glowAnim.cancel();
        int fromColor = glowColor == Color.TRANSPARENT ? color : glowColor;
        glowColor = color;
        GradientDrawable g = (GradientDrawable) glow.getBackground();
        glowAnim = ValueAnimator.ofObject(new ArgbEvaluator(), fromColor, color);
        glowAnim.setDuration(560);
        glowAnim.addUpdateListener(a -> {
            int c = (int) a.getAnimatedValue();
            g.setColors(new int[]{(c & 0x00FFFFFF) | 0x59000000, (c & 0x00FFFFFF) | 0x1A000000, Color.TRANSPARENT});
        });
        glowAnim.start();
    }

    // ---- top bar ----

    private void updateClock() {
        Date now = new Date();
        boolean h24 = DateFormat.is24HourFormat(this);
        clock.setText(DateFormat.format(h24 ? "HH:mm" : "h:mm", now));
        String d = new java.text.SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now);
        date.setText(d.isEmpty() ? d : Character.toUpperCase(d.charAt(0)) + d.substring(1));
    }

    private void updateNetwork(NetworkCapabilities caps) {
        TextView p = wifiPill;
        if (caps == null) {
            p.setText(R.string.offline);
        } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            p.setText(R.string.ethernet);
        } else {
            WifiInfo info = getSystemService(WifiManager.class).getConnectionInfo();
            String ssid = info == null ? null : info.getSSID();
            boolean known = ssid != null && !ssid.isEmpty() && !ssid.equals(WifiManager.UNKNOWN_SSID);
            p.setText(known ? ssid.replaceAll("^\"|\"$", "") : getString(R.string.wifi));
        }
        if (zone == TOP) afterLayout(() -> applyFocus(false));
    }

    // ---- inputs ----

    private void loadInputs() {
        inputs.clear();
        TvInputManager tim = getSystemService(TvInputManager.class);
        if (tim == null) return;
        Input tuner = null;
        for (TvInputInfo info : tim.getTvInputList()) {
            if (info.getParentId() != null || info.isHidden(this)) continue;
            Input in = new Input();
            in.id = info.getId();
            in.connected = tim.getInputState(in.id) != TvInputManager.INPUT_STATE_DISCONNECTED;
            if (info.getType() == TvInputInfo.TYPE_TUNER) {
                // One Live TV entry, from the built-in tuner only (apps may register tuner inputs too).
                boolean system = (info.getServiceInfo().applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                if (tuner != null || !system) continue;
                in.tuner = true;
                in.connected = true;
                in.label = getString(R.string.live_tv);
                tuner = in;
                continue;
            }
            if (!info.isPassthroughInput()) continue;
            in.hdmi = info.getType() == TvInputInfo.TYPE_HDMI;
            CharSequence custom = info.loadCustomLabel(this);
            in.label = custom != null ? custom
                    : info.getType() == TvInputInfo.TYPE_COMPOSITE ? getString(R.string.av) : info.loadLabel(this);
            inputs.add(in);
        }
        Collator col = Collator.getInstance();
        // HDMI ports first, then AV and the rest, Live TV last.
        inputs.sort((a, b) -> a.hdmi != b.hdmi ? (a.hdmi ? -1 : 1) : col.compare(a.label.toString(), b.label.toString()));
        if (tuner != null) inputs.add(tuner);
    }

    private void showInputs() {
        loadInputs();
        if (inputs.isEmpty()) return;
        inputsMenu.removeAllViews();
        for (Input in : inputs) {
            TextView t = new TextView(this);
            t.setText(in.label);
            t.setTypeface(regular);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            t.setTextColor(0xCCFFFFFF);
            t.setAlpha(in.connected ? 1f : 0.45f);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(px(24), 0, px(24), 0);
            inputsMenu.addView(t, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(44)));
        }
        Rect pill = new Rect(0, 0, pills[0].getWidth(), pills[0].getHeight());
        root.offsetDescendantRectToMyCoords(pills[0], pill);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) inputsMenu.getLayoutParams();
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = Math.min(pill.left, root.getWidth() - px(24) - lp.width);
        lp.topMargin = pill.bottom + px(12);
        inputsMenu.setLayoutParams(lp);
        inputsMenu.setVisibility(View.VISIBLE);
        inputsMenu.setAlpha(0);
        inputsMenu.setTranslationY(-px(8));
        inputsMenu.animate().alpha(1).translationY(0).setDuration(200).start();
        zone = MENU;
        menuIdx = 0;
        for (int i = 0; i < inputs.size(); i++)
            if (inputs.get(i).connected) {
                menuIdx = i;
                break;
            }
        lifted = null;
        lift(pills[0], false);
        afterLayout(() -> applyFocus(false));
    }

    private void hideMenu() {
        inputsMenu.animate().alpha(0).setDuration(140).withEndAction(() -> inputsMenu.setVisibility(View.GONE)).start();
        lifted = null;
    }

    private void switchInput(Input in) {
        if (in.tuner) {
            Intent tv = getPackageManager().getLeanbackLaunchIntentForPackage(getString(R.string.live_tv_package));
            if (tv != null) start(tv);
            return;
        }
        start(new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(in.id)));
    }
}
