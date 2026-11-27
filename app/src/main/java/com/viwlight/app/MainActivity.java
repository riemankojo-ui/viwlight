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
