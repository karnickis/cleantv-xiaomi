package com.cleantv.launcher;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * "Иконки на главной": the owner's home icons and their order.
 * OK (or A) toggles the focused app on/off Home, LEFT/RIGHT move a home icon earlier/later,
 * Back returns to Home. Everything is saved in the launcher preferences on the TV.
 */
public class LauncherSettingsActivity extends Activity {
    static final int MAX_HOME = 6;

    private float dp;
    private Typeface titleFont, bodyFont;
    private List<AppRepository.App> catalog = new ArrayList<>();
    private List<String> home = new ArrayList<>();
    private LinearLayout list;
    private ScrollView scroll;
    private final List<TextView> rows = new ArrayList<>();
    private final List<String> rowPkgs = new ArrayList<>();
    private GradientDrawable bgFocused, bgNormal;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        titleFont = font(R.integer.title_weight);
        bodyFont = font(R.integer.body_weight);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xF20E1015);
        root.setPadding(px(56), px(34), px(56), px(22));

        TextView title = new TextView(this);
        title.setText(R.string.icons_title);
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32);
        title.setTypeface(titleFont);
        title.setIncludeFontPadding(false);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText(R.string.icons_hint);
        hint.setTextColor(0xB3FFFFFF);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        hint.setTypeface(bodyFont);
        hint.setPadding(0, px(10), 0, px(14));
        root.addView(hint);

        scroll = new ScrollView(this);
        scroll.setFocusable(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);

        bgFocused = new GradientDrawable();
        bgFocused.setColor(0x38FFFFFF);
        bgFocused.setCornerRadius(px(18));
        bgNormal = new GradientDrawable();
        bgNormal.setColor(Color.TRANSPARENT);
        bgNormal.setCornerRadius(px(18));

        loadCatalog();
        rebuild(null);
    }

    private int px(float v) {
        return Math.round(v * dp);
    }

    private Typeface font(int weightRes) {
        try {
            return new Typeface.Builder(getAssets(), getString(R.string.font_file))
                    .setFontVariationSettings("'wght' " + getResources().getInteger(weightRes))
                    .build();
        } catch (RuntimeException e) {
            return Typeface.DEFAULT;
        }
    }

    private void loadCatalog() {
        catalog = AppRepository.loadCatalog(this);
        Set<String> known = new HashSet<>();
        for (AppRepository.App a : catalog) known.add(a.pkg);
        List<String> cleaned = new ArrayList<>();
        for (String p : AppRepository.homeOrder(this))
            if (known.contains(p) && !cleaned.contains(p)) cleaned.add(p);
        home = cleaned;
        if (home.isEmpty()) {
            for (String p : getResources().getStringArray(R.array.dock_apps))
                if (known.contains(p) && !home.contains(p)) home.add(p);
        }
        AppRepository.saveHomeOrder(this, home);
    }

    private void rebuild(String focusPkg) {
        list.removeAllViews();
        rows.clear();
        rowPkgs.clear();

        Map<String, AppRepository.App> byPkg = new HashMap<>();
        for (AppRepository.App a : catalog) byPkg.put(a.pkg, a);

        addHeader(getString(R.string.icons_on_home));
        int n = 0;
        for (String p : home) {
            AppRepository.App a = byPkg.get(p);
            if (a == null) continue;
            n++;
            addRow(a, true, n);
        }
        List<AppRepository.App> others = new ArrayList<>();
        for (AppRepository.App a : catalog) if (!home.contains(a.pkg)) others.add(a);
        if (!others.isEmpty()) {
            addHeader(getString(R.string.icons_add));
            for (AppRepository.App a : others) addRow(a, false, 0);
        }

        int focusIdx = 0;
        if (focusPkg != null) {
            int i = rowPkgs.indexOf(focusPkg);
            if (i >= 0) focusIdx = i;
        }
        final int fi = focusIdx;
        scroll.post(() -> {
            if (fi < rows.size()) rows.get(fi).requestFocus();
        });
    }

    private void addHeader(String text) {
        TextView h = new TextView(this);
        h.setText(text);
        h.setTextColor(0x8CFFFFFF);
        h.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        h.setTypeface(bodyFont);
        h.setIncludeFontPadding(false);
        h.setPadding(px(10), px(14), 0, px(8));
        list.addView(h);
    }

    private void addRow(AppRepository.App a, boolean isHome, int pos) {
        final TextView row = new TextView(this);
        row.setText(isHome ? (pos + ".   " + a.label) : ("+   " + a.label));
        row.setTextColor(isHome ? 0xE6FFFFFF : 0xA6FFFFFF);
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        row.setTypeface(bodyFont);
        row.setSingleLine(true);
        row.setEllipsize(TextUtils.TruncateAt.END);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setIncludeFontPadding(false);
        row.setPadding(px(22), 0, px(22), 0);

        Drawable icon = a.image;
        if (icon != null) {
            icon = icon.getConstantState() != null
                    ? icon.getConstantState().newDrawable().mutate() : icon.mutate();
            int s = px(42);
            icon.setBounds(0, 0, s, s);
            row.setCompoundDrawables(icon, null, null, null);
            row.setCompoundDrawablePadding(px(18));
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, px(60));
        lp.bottomMargin = px(6);
        row.setLayoutParams(lp);
        row.setBackground(bgNormal);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);

        final boolean fh = isHome;
        row.setOnFocusChangeListener((v, has) -> {
            v.setBackground(has ? bgFocused : bgNormal);
            ((TextView) v).setTextColor(has ? 0xFFFFFFFF : (fh ? 0xE6FFFFFF : 0xA6FFFFFF));
        });
        row.setOnClickListener(v -> toggle(a.pkg));
        row.setOnKeyListener((v, code, e) -> {
            if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (fh) move(a.pkg, -1);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (fh) move(a.pkg, 1);
                return true;
            }
            if (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
                    || code == KeyEvent.KEYCODE_BUTTON_A) {
                toggle(a.pkg);
                return true;
            }
            return false;
        });

        list.addView(row);
        rows.add(row);
        rowPkgs.add(a.pkg);
    }

    private void toggle(String pkg) {
        if (home.contains(pkg)) {
            if (home.size() <= 1) {
                Toast.makeText(this, R.string.icons_min_toast, Toast.LENGTH_SHORT).show();
                return;
            }
            home.remove(pkg);
        } else {
            if (home.size() >= MAX_HOME) {
                Toast.makeText(this, R.string.icons_max_toast, Toast.LENGTH_SHORT).show();
                return;
            }
            home.add(pkg);
        }
        AppRepository.saveHomeOrder(this, home);
        rebuild(pkg);
    }

    private void move(String pkg, int dir) {
        int i = home.indexOf(pkg), j = i + dir;
        if (i < 0 || j < 0 || j >= home.size()) return;
        Collections.swap(home, i, j);
        AppRepository.saveHomeOrder(this, home);
        rebuild(pkg);
    }
}
