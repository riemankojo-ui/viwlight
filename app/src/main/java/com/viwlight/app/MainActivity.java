package com.viwlight.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.net.URLEncoder;
import java.io.File;
import java.io.FileOutputStream;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {

    static final int BG = Color.parseColor("#111418");
    static final int BAR = Color.parseColor("#1B2027");
    static final int BAR_FOCUS = Color.parseColor("#26324A");
    static final int ACCENT = Color.parseColor("#4F8CFF");
    static final int REQ_FILE = 77;

    class Pane {
        String key;
        LinearLayout root;
        EditText url;
        WebView web;
    }

    SharedPreferences prefs;
    LinearLayout container;
    TextView divider;
    Pane paneA, paneB, first, second, focused;
    int mode = 0;            // 0 = split, 1 = first only, 2 = second only
    boolean stacked = true;  // true = one above the other, false = side by side
    float ratio = 0.5f;
    ValueCallback<Uri[]> fileCallback;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        prefs = getSharedPreferences("viwlight", MODE_PRIVATE);
        stacked = prefs.getBoolean("stacked", true);
        ratio = prefs.getFloat("ratio", 0.5f);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        container = new LinearLayout(this);
        root.addView(container, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(buildBottomBar(), new LinearLayout.LayoutParams(-1, dp(44)));

        paneA = makePane("A", prefs.getString("urlA", "https://claude.ai"));
        paneB = makePane("B", prefs.getString("urlB", "https://multibundle.vercel.app"));
        first = paneA;
        second = paneB;
        focused = paneA;

        divider = new TextView(this);
        divider.setGravity(Gravity.CENTER);
        divider.setTextColor(Color.parseColor("#8A94A6"));
        divider.setBackgroundColor(Color.parseColor("#2B313B"));
        divider.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        divider.setOnTouchListener((v, e) -> {
            int act = e.getAction();
            if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_MOVE) {
                int[] loc = new int[2];
                container.getLocationOnScreen(loc);
                float pos = stacked ? e.getRawY() - loc[1] : e.getRawX() - loc[0];
                float total = stacked ? container.getHeight() : container.getWidth();
                if (total > 0) {
                    ratio = Math.max(0.15f, Math.min(0.85f, pos / total));
                    applyWeights();
                }
            } else if (act == MotionEvent.ACTION_UP) {
                prefs.edit().putFloat("ratio", ratio).apply();
            }
            return true;
        });

        setContentView(root);
        paneA.web.post(() -> openLink(getIntent()));
        rebuild();
    }

    @SuppressLint({"SetJavaScriptEnabled", "ClickableViewAccessibility"})
    Pane makePane(String key, String start) {
        final Pane p = new Pane();
        p.key = key;
        p.root = new LinearLayout(this);
        p.root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(BAR);

        TextView tag = label(key, 13);
        tag.setTextColor(ACCENT);
        bar.addView(tag, new LinearLayout.LayoutParams(dp(28), -1));
        bar.addView(vline(), vlp());

        p.url = new EditText(this);
        p.url.setSingleLine(true);
        p.url.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        p.url.setTextColor(Color.WHITE);
        p.url.setBackgroundColor(Color.TRANSPARENT);
        p.url.setPadding(dp(4), 0, dp(4), 0);
        p.url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        p.url.setImeOptions(EditorInfo.IME_ACTION_GO);
        p.url.setSelectAllOnFocus(true);
        p.url.setOnEditorActionListener((v, actionId, ev) -> {
            go(p, p.url.getText().toString());
            return true;
        });
        bar.addView(p.url, new LinearLayout.LayoutParams(0, -1, 1f));

        TextView reload = label("\u27F3", 18);
        reload.setOnClickListener(v -> p.web.reload());
        bar.addView(reload, new LinearLayout.LayoutParams(dp(40), -1));
        bar.addView(vline(), vlp());
        IconView save = new IconView(this, 0);
        save.setOnClickListener(v -> saveShortcut(p));
        bar.addView(save, new LinearLayout.LayoutParams(dp(36), -1));
        bar.addView(vline(), vlp());
        IconView menu = new IconView(this, 1);
        menu.setOnClickListener(v -> showShortcuts(p));
        bar.addView(menu, new LinearLayout.LayoutParams(dp(36), -1));
        p.root.addView(bar, new LinearLayout.LayoutParams(-1, dp(36)));

        p.web = new WebView(this);
        WebSettings s = p.web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUserAgentString(s.getUserAgentString().replace("; wv", ""));
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(p.web, true);

        p.web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String u = r.getUrl().toString();
                if (u.startsWith("http://") || u.startsWith("https://")) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl()));
                } catch (Exception ignored) {
                }
                return true;
            }

            @Override
            public void onPageFinished(WebView v, String u) {
                if (!p.url.hasFocus()) p.url.setText(u);
            }
        });

        p.web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        p.web.setDownloadListener((u, ua, cd, mime, len) -> {
            try {
                DownloadManager.Request r = new DownloadManager.Request(Uri.parse(u));
                String cookies = CookieManager.getInstance().getCookie(u);
                if (cookies != null) r.addRequestHeader("Cookie", cookies);
                r.addRequestHeader("User-Agent", ua);
                r.setMimeType(mime);
                r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                String name = URLUtil.guessFileName(u, cd, mime);
                r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                ((DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(r);
                Toast.makeText(this, "Downloading " + name, Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Download failed", Toast.LENGTH_SHORT).show();
            }
        });

        p.web.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) setFocused(p);
            return false;
        });

        p.root.addView(p.web, new LinearLayout.LayoutParams(-1, 0, 1f));
        p.url.setText(start);
        p.web.loadUrl(normalize(start));
        return p;
    }

    View buildBottomBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(BAR);
        addBtn(bar, "A", v -> showOnly(paneA));
        addBtn(bar, "Split", v -> {
            mode = 0;
            applyLayout();
        });
        addBtn(bar, "B", v -> showOnly(paneB));
        addBtn(bar, "Swap", v -> {
            Pane t = first;
            first = second;
            second = t;
            rebuild();
        });
        addBtn(bar, "Rotate", v -> {
            stacked = !stacked;
            prefs.edit().putBoolean("stacked", stacked).apply();
            applyLayout();
        });
        return bar;
    }

    void addBtn(LinearLayout bar, String t, View.OnClickListener c) {
        TextView b = label(t, 14);
        b.setOnClickListener(c);
        bar.addView(b, new LinearLayout.LayoutParams(0, -1, 1f));
    }

    TextView label(String t, int sp) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(Color.WHITE);
        v.setGravity(Gravity.CENTER);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return v;
    }

    int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        openLink(i);
    }

    void openLink(Intent i) {
        if (i == null || !Intent.ACTION_VIEW.equals(i.getAction()) || i.getData() == null) return;
        paneA.web.loadUrl(i.getDataString());
        paneA.url.setText(i.getDataString());
        mode = 0;
        applyLayout();
        setFocused(paneA);
    }

    class IconView extends View {
        final int type;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        IconView(Context c, int type) {
            super(c);
            this.type = type;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(dp(2));
            paint.setColor(Color.WHITE);
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = dp(8);
            if (type == 0) {
                c.drawRoundRect(cx - r, cy - r, cx + r, cy + r, dp(3), dp(3), paint);
                c.drawLine(cx - dp(4), cy, cx + dp(4), cy, paint);
                c.drawLine(cx, cy - dp(4), cx, cy + dp(4), paint);
            } else {
                for (int i = -1; i <= 1; i++) {
                    c.drawLine(cx - r, cy + i * dp(5), cx + r, cy + i * dp(5), paint);
                }
            }
        }
    }

    static final int GRAY = Color.parseColor("#8A94A6");
    static final int LINE = Color.parseColor("#2B313B");

    GradientDrawable round(int fill, int radiusDp, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        g.setStroke(dp(1), stroke);
        return g;
    }

    View pad(View v) {
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(v, new FrameLayout.LayoutParams(-1, -2));
        return f;
    }

    EditText nameInput(String text) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setText(text);
        e.setSelectAllOnFocus(true);
        return e;
    }

    View vline() {
        View v = new View(this);
        v.setBackgroundColor(Color.parseColor("#3A4250"));
        return v;
    }

    LinearLayout.LayoutParams vlp() {
        return new LinearLayout.LayoutParams(dp(1), dp(18));
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    File shotDir() {
        File d = new File(getFilesDir(), "shots");
        d.mkdirs();
        return d;
    }

    JSONArray loadShortcuts() {
        try {
            return new JSONArray(prefs.getString("shortcuts", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    Bitmap snapshot(WebView w) {
        try {
            int ww = w.getWidth(), hh = w.getHeight();
            if (ww <= 0 || hh <= 0) return null;
            Bitmap full = Bitmap.createBitmap(ww, hh, Bitmap.Config.ARGB_8888);
            w.draw(new Canvas(full));
            int tw = 360, th = Math.max(1, hh * tw / ww);
            Bitmap small = Bitmap.createScaledBitmap(full, tw, th, true);
            full.recycle();
            return th > 200 ? Bitmap.createBitmap(small, 0, 0, tw, 200) : small;
        } catch (Throwable e) {
            return null;
        }
    }

    void saveShortcut(final Pane p) {
        final String url = p.web.getUrl();
        if (url == null || !url.startsWith("http")) {
            toast("Open a page first");
            return;
        }
        final Bitmap shot = snapshot(p.web);
        String t = p.web.getTitle();
        String host = Uri.parse(url).getHost();
        final EditText name = nameInput(t != null && !t.trim().isEmpty() ? t : (host != null ? host : url));
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Save shortcut")
                .setView(pad(name))
                .setPositiveButton("Save", (d, w) -> addShortcut(name.getText().toString(), url, shot))
                .setNegativeButton("Cancel", null)
                .show();
    }

    void addShortcut(String name, String url, Bitmap shot) {
        try {
            JSONArray arr = loadShortcuts();
            JSONArray out = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (o.getString("url").equals(url)) {
                    new File(shotDir(), o.getString("id") + ".jpg").delete();
                } else {
                    out.put(o);
                }
            }
            String id = String.valueOf(System.currentTimeMillis());
            JSONObject n = new JSONObject();
            n.put("id", id);
            n.put("name", name.trim().isEmpty() ? url : name.trim());
            n.put("url", url);
            out.put(n);
            if (shot != null) {
                FileOutputStream f = new FileOutputStream(new File(shotDir(), id + ".jpg"));
                shot.compress(Bitmap.CompressFormat.JPEG, 80, f);
                f.close();
            }
            prefs.edit().putString("shortcuts", out.toString()).apply();
            toast("Shortcut saved");
        } catch (Exception e) {
            toast("Could not save");
        }
    }

    void deleteShortcut(String id) {
        try {
            JSONArray arr = loadShortcuts();
            JSONArray out = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (!o.getString("id").equals(id)) out.put(o);
            }
            new File(shotDir(), id + ".jpg").delete();
            prefs.edit().putString("shortcuts", out.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    void renameShortcut(final Dialog dlg, final Pane p, final LinearLayout list, final String id, String old) {
        final EditText in = nameInput(old);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Rename")
                .setView(pad(in))
                .setPositiveButton("Save", (d, w) -> {
                    try {
                        JSONArray arr = loadShortcuts();
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.getJSONObject(i);
                            if (o.getString("id").equals(id) && !in.getText().toString().trim().isEmpty()) {
                                o.put("name", in.getText().toString().trim());
                            }
                        }
                        prefs.edit().putString("shortcuts", arr.toString()).apply();
                    } catch (Exception ignored) {
                    }
                    fillShortcuts(dlg, p, list);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    void showShortcuts(final Pane p) {
        final Dialog dlg = new Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackground(round(BG, 16, LINE));
        col.setPadding(dp(10), dp(8), dp(10), dp(10));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label("Shortcuts", 16);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        title.setPadding(dp(6), 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(0, -1, 1f));
        TextView close = label("\u2715", 16);
        close.setOnClickListener(v -> dlg.dismiss());
        head.addView(close, new LinearLayout.LayoutParams(dp(40), -1));
        col.addView(head, new LinearLayout.LayoutParams(-1, dp(40)));

        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list, new ScrollView.LayoutParams(-1, -2));
        col.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        fillShortcuts(dlg, p, list);

        dlg.setContentView(col);
        dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dlg.show();
        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        dlg.getWindow().setLayout((int) (sw * 0.94f), (int) (sh * 0.75f));
    }

    void fillShortcuts(final Dialog dlg, final Pane p, final LinearLayout list) {
        list.removeAllViews();
        JSONArray arr = loadShortcuts();
        if (arr.length() == 0) {
            TextView e = label("No shortcuts yet.\nTap the box icon to save a page.", 13);
            e.setTextColor(GRAY);
            e.setPadding(dp(8), dp(40), dp(8), dp(40));
            list.addView(e);
            return;
        }
        LinearLayout row = null;
        for (int i = 0; i < arr.length(); i++) {
            try {
                JSONObject o = arr.getJSONObject(i);
                if (i % 2 == 0) {
                    row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    list.addView(row, new LinearLayout.LayoutParams(-1, -2));
                }
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1f);
                cp.setMargins(dp(4), dp(4), dp(4), dp(4));
                row.addView(makeCard(dlg, p, list, o), cp);
            } catch (Exception ignored) {
            }
        }
        if (row != null && arr.length() % 2 == 1) {
            LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(0, 1, 1f);
            fp.setMargins(dp(4), dp(4), dp(4), dp(4));
            row.addView(new View(this), fp);
        }
    }

    View makeCard(final Dialog dlg, final Pane p, final LinearLayout list, JSONObject o) throws Exception {
        final String id = o.getString("id");
        final String name = o.getString("name");
        final String url = o.getString("url");

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(BAR, 12, LINE));
        card.setClipToOutline(true);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView nm = label(name, 12);
        nm.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        nm.setSingleLine(true);
        nm.setEllipsize(TextUtils.TruncateAt.END);
        nm.setPadding(dp(8), 0, 0, 0);
        head.addView(nm, new LinearLayout.LayoutParams(0, -1, 1f));
        TextView x = label("\u2715", 12);
        x.setTextColor(GRAY);
        x.setOnClickListener(v -> {
            deleteShortcut(id);
            fillShortcuts(dlg, p, list);
        });
        head.addView(x, new LinearLayout.LayoutParams(dp(30), -1));
        card.addView(head, new LinearLayout.LayoutParams(-1, dp(30)));

        Bitmap bmp = BitmapFactory.decodeFile(new File(shotDir(), id + ".jpg").getPath());
        if (bmp != null) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImageBitmap(bmp);
            card.addView(iv, new LinearLayout.LayoutParams(-1, dp(84)));
        } else {
            TextView ph = label(name.substring(0, 1).toUpperCase(), 28);
            ph.setTextColor(ACCENT);
            ph.setBackgroundColor(BAR_FOCUS);
            card.addView(ph, new LinearLayout.LayoutParams(-1, dp(84)));
        }

        card.setOnClickListener(v -> {
            dlg.dismiss();
            p.web.loadUrl(url);
            p.url.setText(url);
            setFocused(p);
        });
        card.setOnLongClickListener(v -> {
            renameShortcut(dlg, p, list, id, name);
            return true;
        });
        return card;
    }

    void showOnly(Pane p) {
        mode = (p == first) ? 1 : 2;
        applyLayout();
        setFocused(p);
    }

    void rebuild() {
        container.removeAllViews();
        container.addView(first.root);
        container.addView(divider);
        container.addView(second.root);
        applyLayout();
        setFocused(focused);
    }

    void applyLayout() {
        container.setOrientation(stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        first.root.setVisibility(mode == 2 ? View.GONE : View.VISIBLE);
        second.root.setVisibility(mode == 1 ? View.GONE : View.VISIBLE);
        divider.setVisibility(mode == 0 ? View.VISIBLE : View.GONE);
        divider.setText(stacked ? "\u2022 \u2022 \u2022" : "\u22EE");
        applyWeights();
        // the hidden pane is paused to save RAM/CPU, and wakes when shown again
        if (mode == 2) first.web.onPause(); else first.web.onResume();
        if (mode == 1) second.web.onPause(); else second.web.onResume();
    }

    void applyWeights() {
        float a = mode == 0 ? ratio : 1f;
        float b = mode == 0 ? 1f - ratio : 1f;
        first.root.setLayoutParams(lp(a));
        second.root.setLayoutParams(lp(b));
        divider.setLayoutParams(stacked
                ? new LinearLayout.LayoutParams(-1, dp(18))
                : new LinearLayout.LayoutParams(dp(18), -1));
    }

    LinearLayout.LayoutParams lp(float w) {
        return stacked ? new LinearLayout.LayoutParams(-1, 0, w) : new LinearLayout.LayoutParams(0, -1, w);
    }

    void setFocused(Pane p) {
        focused = p;
        paneA.root.getChildAt(0).setBackgroundColor(p == paneA ? BAR_FOCUS : BAR);
        paneB.root.getChildAt(0).setBackgroundColor(p == paneB ? BAR_FOCUS : BAR);
    }

    void go(Pane p, String text) {
        p.web.loadUrl(normalize(text));
        p.url.clearFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(p.url.getWindowToken(), 0);
        p.web.requestFocus();
        setFocused(p);
    }

    String normalize(String t) {
        t = t.trim();
        if (t.isEmpty()) return "about:blank";
        if (t.startsWith("http://") || t.startsWith("https://")) return t;
        if (!t.contains(" ") && t.contains(".")) return "https://" + t;
        try {
            return "https://www.google.com/search?q=" + URLEncoder.encode(t, "UTF-8");
        } catch (Exception e) {
            return "about:blank";
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_FILE) {
            if (fileCallback != null) {
                fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
                fileCallback = null;
            }
            return;
        }
        super.onActivityResult(req, res, data);
    }

    @Override
    protected void onPause() {
        super.onPause();
        SharedPreferences.Editor e = prefs.edit();
        e.putBoolean("stacked", stacked).putFloat("ratio", ratio);
        String ua = paneA.web.getUrl();
        String ub = paneB.web.getUrl();
        if (ua != null && ua.startsWith("http")) e.putString("urlA", ua);
        if (ub != null && ub.startsWith("http")) e.putString("urlB", ub);
        e.apply();
        CookieManager.getInstance().flush();
    }

    @Override
    public void onBackPressed() {
        if (focused != null && focused.web.canGoBack()) focused.web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        paneA.web.destroy();
        paneB.web.destroy();
        super.onDestroy();
    }
}
