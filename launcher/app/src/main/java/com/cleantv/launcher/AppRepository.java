package com.cleantv.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;

import java.text.Collator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Loads launchable TV apps; the home row is the owner-managed list stored in preferences. */
final class AppRepository {

    static final class App {
        String pkg;
        CharSequence label;
        Intent intent;
        Drawable image;
        boolean isBanner;
        int color;
    }

    final List<App> dock = new ArrayList<>();
    final List<App> grid = new ArrayList<>();
    private boolean iconOnly;

    /** Package order shown on Home: saved in prefs, else the config.xml dock_apps default. */
    static List<String> homeOrder(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE);
        String s = sp.getString("home_order", null);
        List<String> out = new ArrayList<>();
        if (s != null) {
            for (String p : s.split(",")) if (!p.isEmpty()) out.add(p);
        } else {
            for (String p : ctx.getResources().getStringArray(R.array.dock_apps)) out.add(p);
        }
        return out;
    }

    static void saveHomeOrder(Context ctx, List<String> order) {
        StringBuilder sb = new StringBuilder();
        for (String p : order) {
            if (sb.length() > 0) sb.append(',');
            sb.append(p);
        }
        ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit()
                .putString("home_order", sb.toString()).apply();
    }

    /** Stable key for "did the owner change the home list / order". */
    static String orderKey(Context ctx) {
        String s = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE).getString("home_order", null);
        return s == null ? "__default__" : s;
    }

    /** Every launchable TV app on the device, sorted by name (for the icon settings screen). */
    static List<App> loadCatalog(Context ctx) {
        AppRepository r = new AppRepository();
        r.iconOnly = ctx.getResources().getBoolean(R.bool.tiles_no_background);
        Map<String, App> byPkg = new LinkedHashMap<>();
        r.collect(ctx.getPackageManager(), Intent.CATEGORY_LEANBACK_LAUNCHER, ctx.getPackageName(), byPkg);
        List<App> all = new ArrayList<>(byPkg.values());
        Collator col = Collator.getInstance(new Locale("ru"));
        all.sort((x, y) -> col.compare(x.label.toString(), y.label.toString()));
        return all;
    }

    void load(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        iconOnly = ctx.getResources().getBoolean(R.bool.tiles_no_background);
        Map<String, App> byPkg = new LinkedHashMap<>();
        collect(pm, Intent.CATEGORY_LEANBACK_LAUNCHER, ctx.getPackageName(), byPkg);

        dock.clear();
        for (String pkg : homeOrder(ctx)) {
            App a = byPkg.remove(pkg);
            if (a == null) a = phoneApp(pm, pkg);
            if (a != null) dock.add(a);
        }
        // Home shows exactly the chosen icons: nothing else is put in a grid below.
        grid.clear();
    }

    private void collect(PackageManager pm, String category, String self, Map<String, App> out) {
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(category);
        for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
            ActivityInfo ai = ri.activityInfo;
            if (ai == null || ai.packageName.equals(self) || out.containsKey(ai.packageName)) continue;
            out.put(ai.packageName, build(pm, ai, category));
        }
    }

    /** Entry for an app without a TV launcher activity (kept for old home_order entries). */
    private App phoneApp(PackageManager pm, String pkg) {
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg);
        List<ResolveInfo> r = pm.queryIntentActivities(q, 0);
        return r.isEmpty() ? null : build(pm, r.get(0).activityInfo, Intent.CATEGORY_LAUNCHER);
    }

    private App build(PackageManager pm, ActivityInfo ai, String category) {
        App a = new App();
        a.pkg = ai.packageName;
        a.label = ai.loadLabel(pm);
        a.intent = new Intent(Intent.ACTION_MAIN).addCategory(category)
                .setComponent(new ComponentName(ai.packageName, ai.name))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        Drawable banner = null;
        if (!iconOnly) {
            banner = ai.loadBanner(pm);
            if (banner == null) banner = ai.applicationInfo.loadBanner(pm);
        }
        a.isBanner = banner != null;
        a.image = a.isBanner ? banner : ai.loadIcon(pm);
        a.color = sampleColor(a.image);
        return a;
    }

    /** Saturation-weighted average colour of a drawable, brightened for use as a glow. */
    static int sampleColor(Drawable d) {
        int w = 48, h = 27;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Drawable copy = d.getConstantState() != null ? d.getConstantState().newDrawable().mutate() : d;
        copy.setBounds(0, 0, w, h);
        copy.draw(new Canvas(b));
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        b.recycle();
        float[] hsv = new float[3];
        double r = 0, g = 0, bl = 0, total = 0;
        for (int p : px) {
            if (Color.alpha(p) < 128) continue;
            Color.colorToHSV(p, hsv);
            double weight = hsv[1] * hsv[2] + 0.02;
            r += Color.red(p) * weight;
            g += Color.green(p) * weight;
            bl += Color.blue(p) * weight;
            total += weight;
        }
        if (total == 0) return 0xFF8E8E93;
        int c = Color.rgb((int) (r / total), (int) (g / total), (int) (bl / total));
        Color.colorToHSV(c, hsv);
        hsv[1] = Math.min(0.85f, hsv[1] * 1.25f);
        hsv[2] = Math.max(0.75f, hsv[2]);
        return Color.HSVToColor(hsv);
    }
}
