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
import android.webkit.WebResourceResponse;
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
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.Switch;

public class MainActivity extends Activity {

    static final int BG = Color.parseColor("#111418");
    static final int BAR = Color.parseColor("#1B2027");
    static final int BAR_FOCUS = Color.parseColor("#26324A");
    static final int ACCENT = Color.parseColor("#4F8CFF");
    static final int REQ_FILE = 77;
    static final int MAX_LIVE = 4;

    class Pane {
        String key;
        LinearLayout root;
        EditText url;
        WebView web;
        IconView desk;
        LoadBar load;
    }

    class LoadBar extends View {
        final Paint pt = new Paint();
        float shown = 0f, target = 0f;
        boolean on = false, finishing = false; Runnable pendingFinish;

        LoadBar(android.content.Context c) {
            super(c);
            pt.setColor(ACCENT);
        }

        void start() {
            if (pendingFinish != null) { removeCallbacks(pendingFinish); pendingFinish = null; }
            if (on && !finishing) return;
            on = true;
            finishing = false;
            shown = 0f;
            target = 0.05f;
            invalidate();
        }

        void setTo(int pr) {
            if (pr >= 100) { finish(); return; }
            if (finishing) return;
            on = true;
            target = Math.max(target, pr / 100f);
            invalidate();
        }

        void finish() {
            if (pendingFinish != null) return;
            pendingFinish = () -> { pendingFinish = null; doFinish(); };
            postDelayed(pendingFinish, 300);
        }

        void doFinish() {
            if (!on) return;
            finishing = true;
            target = 1f;
            invalidate();
        }

        void reset(int pr) {
            finishing = false;
            if (pr >= 100) {
                on = false;
                shown = 0f;
                target = 0f;
            } else {
                on = true;
                target = pr / 100f;
                shown = Math.min(shown, target);
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            if (!on) return;
            shown += (target - shown) * 0.25f;
            c.drawRect(0, 0, getWidth() * shown, getHeight(), pt);
            if (finishing && shown >= 0.99f) {
                postDelayed(() -> {
                    on = false;
                    finishing = false;
                    shown = 0f;
                    target = 0f;
                    invalidate();
                }, 150);
            } else if (Math.abs(target - shown) > 0.002f) {
                postInvalidateOnAnimation();
            }
        }
    }

    SharedPreferences prefs;
    LinearLayout container;
    TextView divider;
    Pane paneA, paneB, first, second, focused;
    TextView btnA, btnSplit, btnB;
    LinearLayout bottomBar;
    WebView[] webs = new WebView[4];
    String labA = "A", labB = "B";
    String[] slotLab = {"C", "D"};
    WebView[] stash = new WebView[2];
    int mode = 0;            // 0 = split, 1 = first only, 2 = second only
    boolean stacked = true;  // true = one above the other, false = side by side
    float ratio = 0.5f;
    ValueCallback<Uri[]> fileCallback;
    java.util.LinkedHashMap<String, WebView> live = new java.util.LinkedHashMap<>(16, 0.75f, true);
    java.util.HashMap<String, Bundle> frozen = new java.util.HashMap<>();
    String lastShortcutId;
    static final String[] ADS = {"doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com", "google-analytics.com", "adnxs.com", "taboola.com", "outbrain.com", "criteo.com", "scorecardresearch.com", "hotjar.com", "popads.net", "adsterra.com", "propellerads.com"};
    static final String HOOK_JS = "(function(){if(window.__vwHook)return;window.__vwHook=1;"
            + "var c=HTMLAnchorElement.prototype.click;"
            + "HTMLAnchorElement.prototype.click=function(){if(this.download)window.__vwName=this.download;return c.apply(this,arguments);};"
            + "document.addEventListener('click',function(e){var a=e.target.closest&&e.target.closest('a[download]');if(a)window.__vwName=a.download;},true);"
            + "})();";

    class BlobSaver {
        @android.webkit.JavascriptInterface
        public void save(String b64, String name, String mime) {
            try {
                byte[] data = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    android.content.ContentValues cv = new android.content.ContentValues();
                    cv.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name);
                    cv.put(android.provider.MediaStore.Downloads.MIME_TYPE, mime);
                    cv.put(android.provider.MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    Uri uri = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    dlUri = uri;
                    java.io.OutputStream os = getContentResolver().openOutputStream(uri);
                    os.write(data);
                    os.close();
                } else {
                    File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    dir.mkdirs();
                    FileOutputStream os = new FileOutputStream(new File(dir, name));
                    os.write(data);
                    os.close();
                }
                dlFile = name;
                dlMime = mime;
                showBanner("Downloaded", true);
            } catch (Exception e) {
                showBanner("Download failed", true);
            }
        }

        void toast(String m) {
            runOnUiThread(() -> Toast.makeText(MainActivity.this, m, Toast.LENGTH_SHORT).show());
        }
    }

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
        root.addView(buildBottomBar(), new LinearLayout.LayoutParams(-1, dp(46)));

        paneA = makePane("A", prefs.getString("urlA", "https://claude.ai"));
        paneB = makePane("B", prefs.getString("urlB", "https://multibundle.vercel.app"));
        webs[0] = paneA.web;
        webs[1] = paneB.web;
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
        applySettings();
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
        p.url.setOnFocusChangeListener((v, has) -> {
            if (has) {
                setFocused(p);
                showQuick(p);
            } else {
                hideQuick();
            }
        });
        p.url.setOnClickListener(v -> showQuick(p));
        p.url.setOnEditorActionListener((v, actionId, ev) -> {
            go(p, p.url.getText().toString());
            return true;
        });
        bar.addView(p.url, new LinearLayout.LayoutParams(0, -1, 1f));
        bar.addView(vline(), vlp());

        IconView reload = new IconView(this, 4);
        reload.setOnClickListener(v -> {
            String typed = p.url.getText().toString();
            String cur = p.web.getUrl();
            if (cur == null || !normalize(typed).equals(cur)) go(p, typed);
            else p.web.reload();
        });
        tapFx(reload);
        bar.addView(reload, new LinearLayout.LayoutParams(dp(40), -1));
        bar.addView(vline(), vlp());
        p.desk = new IconView(this, prefs.getBoolean("desktop", false) ? 7 : 6);
        p.desk.setOnClickListener(v -> toggleDesktop());
        tapFx(p.desk);
        bar.addView(p.desk, new LinearLayout.LayoutParams(dp(36), -1));
        bar.addView(vline(), vlp());
        IconView save = new IconView(this, 0);
        save.setOnClickListener(v -> saveShortcut(p));
        tapFx(save);
        bar.addView(save, new LinearLayout.LayoutParams(dp(36), -1));
        bar.addView(vline(), vlp());
        IconView menu = new IconView(this, 5);
        menu.setOnClickListener(v -> showShortcuts(p));
        tapFx(menu);
        bar.addView(menu, new LinearLayout.LayoutParams(dp(36), -1));
        p.root.addView(bar, new LinearLayout.LayoutParams(-1, dp(36)));

        p.load = new LoadBar(this);
        p.root.addView(p.load, new LinearLayout.LayoutParams(-1, dp(2)));
        p.web = newWeb();
        if (false) {
        p.web = new WebView(this);
        WebSettings s = p.web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        p.web.addJavascriptInterface(new BlobSaver(), "VwBlob");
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
                v.evaluateJavascript("(function(){if(window.__vwHook)return;window.__vwHook=1;"
                        + "var c=HTMLAnchorElement.prototype.click;"
                        + "HTMLAnchorElement.prototype.click=function(){if(this.download)window.__vwName=this.download;return c.apply(this,arguments);};"
                        + "document.addEventListener('click',function(e){var a=e.target.closest&&e.target.closest('a[download]');if(a)window.__vwName=a.download;},true);"
                        + "})();", null);
            }
        });

        p.web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                try {
                    startActivityForResult(fileIntent(params), REQ_FILE);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, android.os.Message resultMsg) {
                if (prefs.getBoolean("fix_google_login", false)) {
                    WebView newWeb = new WebView(MainActivity.this);
                    newWeb.getSettings().setJavaScriptEnabled(true);
                    newWeb.getSettings().setDomStorageEnabled(true);
                    newWeb.setWebViewClient(new WebViewClient() {
                        @Override
                        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                            String u = r.getUrl().toString();
                            if (u.startsWith("http://") || u.startsWith("https://")) {
                                Pane p = paneOf(view);
                                if (p != null) p.web.loadUrl(u);
                                return true;
                            }
                            return false;
                        }
                    });
                    WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                    transport.setWebView(newWeb);
                    resultMsg.sendToTarget();
                    return true;
                }
                return false;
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

        }
        p.root.addView(p.web, new LinearLayout.LayoutParams(-1, 0, 1f));
        p.url.setText(start);
        p.web.loadUrl(normalize(start));
        return p;
    }

    void syncLoad(Pane p) {
        if (p == null || p.load == null || p.web == null) return;
        p.load.reset(p.web.getProgress());
    }

    Pane paneOf(WebView v) {
        if (paneA != null && paneA.web == v) return paneA;
        if (paneB != null && paneB.web == v) return paneB;
        return null;
    }

    @SuppressLint({"SetJavaScriptEnabled", "ClickableViewAccessibility"})
    WebView newWeb() {
        return newWeb(null);
    }

    @SuppressLint({"SetJavaScriptEnabled", "ClickableViewAccessibility"})
    WebView newWeb(String profile) {
        final WebView w = new WebView(this);
        if (profile != null && profilesOk()) {
            try {
                androidx.webkit.WebViewCompat.setProfile(w, profile);
            } catch (Throwable ignored) {
            }
        }
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUserAgentString(s.getUserAgentString().replace("; wv", ""));
        w.addJavascriptInterface(new BlobSaver(), "VwBlob");
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUserAgentString(s.getUserAgentString().replace(" Version/4.0", ""));
        if (prefs.getBoolean("desktop", false)) {
            s.setUserAgentString(DESKTOP_UA);
            s.setUseWideViewPort(true);
            s.setLoadWithOverviewMode(true);
            w.setTag(true);
        }
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(w, true);

        w.setWebViewClient(new WebViewClient() {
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
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                if (!r.isForMainFrame()) {
                    String h = r.getUrl().getHost();
                    if (h != null) {
                        if (prefs.getBoolean("fix_google_login", false) && 
                           (h.contains("google.com") || h.contains("gstatic.com") || h.contains("googleusercontent.com"))) {
                            return super.shouldInterceptRequest(v, r);
                        }
                        for (String a : ADS) {
                            if (h.equals(a) || h.endsWith("." + a)) {
                                return new WebResourceResponse("text/plain", "utf-8", new java.io.ByteArrayInputStream(new byte[0]));
                            }
                        }
                    }
                }
                return super.shouldInterceptRequest(v, r);
            }

            @Override
            public void onPageCommitVisible(WebView v, String u) {
                Pane pc = paneOf(v);
                if (pc != null) pc.load.setTo(85);
                if (prefs.getBoolean("desktop", false)) v.evaluateJavascript("(function(){var m=document.querySelector('meta[name=viewport]');if(!m){m=document.createElement('meta');m.name='viewport';(document.head||document.documentElement).appendChild(m);}m.setAttribute('content','width=1024');})();", null);
            }

            @Override
            public void onPageStarted(WebView v, String u, Bitmap f) {
                Pane ps = paneOf(v);
                if (ps != null) ps.load.start();
                v.getSettings().setBlockNetworkImage(true);
                Pane pp = paneOf(v);
                if (pp != null && !pp.url.hasFocus()) pp.url.setText(u);
            }

            @Override
            public void onPageFinished(WebView v, String u) {
                Pane pp = paneOf(v);
                if (pp != null && !pp.url.hasFocus()) pp.url.setText(u);
                v.evaluateJavascript(HOOK_JS, null);
                if (prefs.getBoolean("stopInputZoom", false)) {
                    v.evaluateJavascript("(function(){if(window.__vwNoZoom)return;window.__vwNoZoom=1;var s=document.createElement('style');s.innerHTML='input,textarea,select{font-size:16px !important;}';document.head.appendChild(s);})();", null);
                }
                if (u != null && !hostKey(u).equals("google.com")) quickRecord(u);
                if (prefs.getBoolean("desktop", false)) v.evaluateJavascript("(function(){var m=document.querySelector('meta[name=viewport]');if(!m){m=document.createElement('meta');m.name='viewport';(document.head||document.documentElement).appendChild(m);}m.setAttribute('content','width=1024');})();", null);
                if (prefs.getBoolean("desktop", false)) v.evaluateJavascript("(function(){var m=document.querySelector('meta[name=viewport]');if(!m){m=document.createElement('meta');m.name='viewport';(document.head||document.documentElement).appendChild(m);}var w=1280,sc=Math.min(1,screen.width/w);m.setAttribute('content','width='+w+',initial-scale='+sc+',minimum-scale=0.1,maximum-scale=5,user-scalable=yes');})();", null);
                Pane pf = paneOf(v);
                if (pf != null) pf.load.finish();
                if (heldClose != null) heldClose.run();
                v.getSettings().setBlockNetworkImage(false);
            }

            @Override
            public boolean onRenderProcessGone(WebView v, android.webkit.RenderProcessGoneDetail d) {
                recoverWeb(v);
                return true;
            }
        });

        w.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView v, int pr) {
                Pane pg = paneOf(v);
                if (pg != null) pg.load.setTo(pr);
                if (pr >= 60) v.getSettings().setBlockNetworkImage(false);
            }
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                try {
                    startActivityForResult(fileIntent(params), REQ_FILE);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        w.setDownloadListener((u, ua, cd, mime, len) -> startDownload(w, u, ua, cd, mime));
        if (false) w.setDownloadListener((u, ua, cd, mime, len) -> {
            try {
                if (u.startsWith("blob:") || u.startsWith("data:")) {
                    Pane dpane = paneOf(w);
                    saveBlob(dpane != null ? dpane : focused, u, cd, mime);
                    return;
                }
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

        w.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                Pane pp = paneOf(w);
                if (pp != null) setFocused(pp);
            }
            return false;
        });
        return w;
    }

    void kick(final WebView w) {
        if (w == null) return;
        w.requestLayout();
        w.invalidate();
        w.postDelayed(() -> {
            if (w.isAttachedToWindow() && w.getVisibility() == View.VISIBLE) {
                w.setVisibility(View.INVISIBLE);
                w.setVisibility(View.VISIBLE);
                w.invalidate();
            }
        }, 80);
        w.postDelayed(() -> {
            if (w.isAttachedToWindow()) w.invalidate();
        }, 300);
        w.postDelayed(() -> {
            if (w.isAttachedToWindow()) w.invalidate();
        }, 600);
    }

    void setPaneWeb(Pane p, WebView w) {
        WebView old = p.web;
        if (old == w) return;
        int oldSlot = slotOf(old);
        if (oldSlot >= 0 && slotOf(w) < 0) webs[oldSlot] = w;
        p.root.removeView(old);
        if (w.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) w.getParent()).removeView(w);
        }
        p.root.addView(w, new LinearLayout.LayoutParams(-1, 0, 1f));
        p.web = w;
        try { w.onResume(); } catch (Exception ignored) { }
        w.requestFocus();
        hideQuick();
        syncLoad(p);
        kick(w);
        try { old.onPause(); } catch (Exception ignored) { }
    }

    String labOf(Pane p) {
        int si = slotOf(p.web);
        return si < 0 ? "" : slotName(si);
    }

    void applyExtraWindows() {
        if (bottomBar == null || winBtn[2] == null || winBtn[3] == null) return;
        boolean c = prefs.getBoolean("winC", false);
        boolean d = prefs.getBoolean("winD", false);
        ((View) winBtn[2].getParent()).setVisibility(c ? View.VISIBLE : View.GONE);
        ((View) winBtn[3].getParent()).setVisibility(d ? View.VISIBLE : View.GONE);
    }

    void applyExtraWindowsV1() {
        if (bottomBar == null || winBtn[2] == null) return;
        boolean c = prefs.getBoolean("winC", false);
        boolean d = prefs.getBoolean("winD", false);
        winBtn[2].setVisibility(c ? View.VISIBLE : View.GONE);
        winDiv[2].setVisibility(c ? View.VISIBLE : View.GONE);
        winBtn[3].setVisibility(d ? View.VISIBLE : View.GONE);
        winDiv[3].setVisibility(d ? View.VISIBLE : View.GONE);
    }

    void applyExtraWindowsOld() {
        if (bottomBar == null) return;
        boolean c = prefs.getBoolean("winC", false);
        boolean d = prefs.getBoolean("winD", false);
        bottomBar.getChildAt(4).setVisibility(c ? View.VISIBLE : View.GONE);
        bottomBar.getChildAt(6).setVisibility(d ? View.VISIBLE : View.GONE);
    }

    int slotOf(WebView w) {
        if (w == null) return -1;
        for (int i = 0; i < 4; i++) {
            if (webs[i] == w) return i;
        }
        return -1;
    }

    String slotName(int i) {
        return "ABCD".substring(i, i + 1);
    }

    WebView ensureWeb(int i) {
        if (webs[i] == null) {
            WebView nw = newWeb(null);
            String su = prefs.getString("url" + slotName(i), null);
            nw.loadUrl(su != null ? su : "about:blank");
            webs[i] = nw;
        }
        return webs[i];
    }

    void showWindow(int i) {
        if (i >= 2 && !prefs.getBoolean(i == 2 ? "winC" : "winD", false)) return;
        Pane target = null;
        if (webs[i] != null) {
            if (paneA.web == webs[i]) target = paneA;
            else if (paneB.web == webs[i]) target = paneB;
        }
        if (target == null) {
            target = i == 0 ? paneA : (i == 1 ? paneB : (focused != null ? focused : paneA));
            setPaneWeb(target, ensureWeb(i));
            String u = target.web.getUrl();
            target.url.setText(u == null || u.equals("about:blank") ? "" : u);
        }
        if (i >= 2 && mode == 0) {
            setFocused(target);
            updateTabs();
        } else {
            showOnly(target);
        }
    }

    void setExtraWindow(int k, boolean on) {
        int s = k + 2;
        prefs.edit().putBoolean(k == 0 ? "winC" : "winD", on).apply();
        String n = slotName(s);
        if (on) {
            ensureWeb(s);
            toast("Window " + n + " added");
        } else {
            WebView w = webs[s];
            if (w != null) {
                Pane[] ps = {paneA, paneB};
                for (int j = 0; j < 2; j++) {
                    Pane q = ps[j];
                    if (q.web == w) {
                        setPaneWeb(q, ensureWeb(j));
                        String u = q.web.getUrl();
                        q.url.setText(u == null || u.equals("about:blank") ? "" : u);
                    }
                }
                webs[s] = null;
                try { w.destroy(); } catch (Exception ignored) { }
            }
            prefs.edit().remove("url" + n).apply();
            toast("Window " + n + " removed");
        }
        applyExtraWindows();
        updateTabs();
    }

    void setExtraWindowOld(int k, boolean on) {
        prefs.edit().putBoolean(k == 0 ? "winC" : "winD", on).apply();
        String n = k == 0 ? "C" : "D";
        if (on) {
            if (stash[k] == null) {
                WebView w = newWeb(null);
                w.loadUrl("about:blank");
                stash[k] = w;
            }
            toast("Window " + n + " added");
        } else {
            WebView w = stash[k];
            stash[k] = null;
            if (w != null) {
                try { w.destroy(); } catch (Exception ignored) { }
            }
            prefs.edit().remove(k == 0 ? "urlC" : "urlD").apply();
            if (labA.equals(n)) labA = "A";
            if (labB.equals(n)) labB = "B";
            slotLab[k] = n;
            toast("Window " + n + " removed");
        }
        applyExtraWindows();
    }

    void swapStash(int k) {
        Pane p = focused;
        if (p == null || p.web == null) return;
        WebView cur = p.web;
        WebView other = stash[k];
        if (other == null) {
            other = newWeb(null);
            String savedUrl = prefs.getString(k == 0 ? "urlC" : "urlD", null);
            other.loadUrl(savedUrl != null ? savedUrl : "about:blank");
        }
        String curLab = labOf(p);
        if (p == paneA) labA = slotLab[k]; else labB = slotLab[k];
        slotLab[k] = curLab;
        stash[k] = cur;
        setPaneWeb(p, other);
        String u = other.getUrl();
        p.url.setText(u == null || u.equals("about:blank") ? "" : u);
        updateTabs();
    }

    void openShortcut(Pane p, String id, String url) {
        WebView w = live.get(id);
        if (w == null) {
            w = newWeb(profileForId(id));
            Bundle st = frozen.remove(id);
            if (st != null) w.restoreState(st);
            else w.loadUrl(url);
            live.put(id, w);
        }
        Pane other = paneOf(w);
        if (other == p) {
            setFocused(p);
            return;
        }
        WebView mine = p.web;
        if (other != null) {
            other.root.removeView(w);
            p.root.removeView(mine);
            other.root.addView(mine, new LinearLayout.LayoutParams(-1, 0, 1f));
            other.web = mine;
            p.root.addView(w, new LinearLayout.LayoutParams(-1, 0, 1f));
            p.web = w;
            String ou = mine.getUrl();
            if (ou != null) other.url.setText(ou);
        } else {
            setPaneWeb(p, w);
            if (!live.containsValue(mine) && slotOf(mine) < 0) {
                try { mine.destroy(); } catch (Exception ignored) { }
            }
        }
        String nu = w.getUrl();
        p.url.setText(nu != null ? nu : url);
        setFocused(p);
        applyLayout();
        trimLive(MAX_LIVE);
        syncLoad(paneA);
        syncLoad(paneB);
    }

    void trimLive(int max) {
        java.util.Iterator<java.util.Map.Entry<String, WebView>> it = live.entrySet().iterator();
        while (live.size() > max && it.hasNext()) {
            java.util.Map.Entry<String, WebView> en = it.next();
            WebView t = en.getValue();
            if (t == paneA.web || t == paneB.web || slotOf(t) >= 0) continue;
            Bundle st = new Bundle();
            try { t.saveState(st); } catch (Exception ignored) { }
            frozen.put(en.getKey(), st);
            it.remove();
            try { t.destroy(); } catch (Exception ignored) { }
        }
    }

    void recoverWeb(WebView dead) {
        String last = dead.getUrl();
        Pane pp = paneOf(dead);
        String key = null;
        for (java.util.Map.Entry<String, WebView> en : live.entrySet()) {
            if (en.getValue() == dead) key = en.getKey();
        }
        if (pp == null) {
            int deadSlot = slotOf(dead);
            if (deadSlot >= 0) {
                if (last != null && last.startsWith("http")) {
                    prefs.edit().putString("url" + slotName(deadSlot), last).apply();
                }
                webs[deadSlot] = null;
            }
            for (int k = 0; k < 2; k++) {
                if (stash[k] == dead) {
                    if (last != null && last.startsWith("http")) {
                        prefs.edit().putString(k == 0 ? "urlC" : "urlD", last).apply();
                    }
                    stash[k] = null;
                }
            }
            if (key != null) live.remove(key);
            try { dead.destroy(); } catch (Exception ignored) { }
            return;
        }
        WebView nw = newWeb(key != null ? profileForId(key) : null);
        if (key != null) live.put(key, nw);
        setPaneWeb(pp, nw);
        if (last != null) nw.loadUrl(last);
        try { dead.destroy(); } catch (Exception ignored) { }
        toast("Page was freed to save memory, reloading");
    }

    boolean holdSearch = false;
    Runnable heldClose = null;

    TextView[] winBtn = new TextView[4];
    View[] winDiv = new View[4];
    IconView icSplit;

    void addWin(LinearLayout bar, int i) {
        FrameLayout slot = new FrameLayout(this);
        TextView t = label(String.valueOf(i + 1), 15);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.TRANSPARENT);
        g.setStroke(dp(2), Color.parseColor("#3A4250"));
        t.setBackground(g);
        t.setOnClickListener(v -> showWindow(i));
        tapFx(t);
        slot.addView(t, new FrameLayout.LayoutParams(dp(34), dp(32), Gravity.CENTER));
        bar.addView(slot, new LinearLayout.LayoutParams(0, -1, 1f));
        winBtn[i] = t;
    }

    View buildBottomBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(BAR);
        icSplit = new IconView(this, 8);
        icSplit.setOnClickListener(v -> {
            mode = 0;
            applyLayout();
        });
        tapFx(icSplit);
        IconView icRot = new IconView(this, 10);
        icRot.setOnClickListener(v -> {
            stacked = !stacked;
            prefs.edit().putBoolean("stacked", stacked).apply();
            applyLayout();
            if (icSplit != null) icSplit.invalidate();
        });
        tapFx(icRot);
        IconView icSwap = new IconView(this, 9);
        icSwap.setOnClickListener(v -> {
            Pane t = first;
            first = second;
            second = t;
            rebuild();
        });
        tapFx(icSwap);
        IconView gear = new IconView(this, 2);
        gear.setOnClickListener(v -> showSettings());
        tapFx(gear);
        addWin(bar, 0);
        bar.addView(icSplit, new LinearLayout.LayoutParams(0, -1, 1f));
        addWin(bar, 1);
        bar.addView(icRot, new LinearLayout.LayoutParams(0, -1, 1f));
        addWin(bar, 2);
        bar.addView(icSwap, new LinearLayout.LayoutParams(0, -1, 1f));
        addWin(bar, 3);
        bar.addView(gear, new LinearLayout.LayoutParams(0, -1, 1f));
        bottomBar = bar;
        applyExtraWindows();
        return bar;
    }

    View buildBottomBarV1() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(BAR);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable cg = new GradientDrawable();
        cg.setColor(Color.TRANSPARENT);
        cg.setStroke(dp(1), Color.parseColor("#3A4250"));
        card.setBackground(cg);
        for (int i = 0; i < 4; i++) {
            final int w = i;
            if (i > 0) {
                View dv = new View(this);
                dv.setBackgroundColor(Color.parseColor("#3A4250"));
                card.addView(dv, new LinearLayout.LayoutParams(dp(1), -1));
                winDiv[i] = dv;
            }
            TextView t = label(String.valueOf(i + 1), 15);
            t.setOnClickListener(v -> showWindow(w));
            tapFx(t);
            card.addView(t, new LinearLayout.LayoutParams(dp(34), -1));
            winBtn[i] = t;
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, dp(32));
        clp.setMargins(dp(10), 0, dp(4), 0);
        bar.addView(card, clp);
        icSplit = new IconView(this, 8);
        icSplit.setOnClickListener(v -> {
            mode = 0;
            applyLayout();
        });
        tapFx(icSplit);
        bar.addView(icSplit, new LinearLayout.LayoutParams(0, -1, 1f));
        IconView icSwap = new IconView(this, 9);
        icSwap.setOnClickListener(v -> {
            Pane t = first;
            first = second;
            second = t;
            rebuild();
        });
        tapFx(icSwap);
        bar.addView(icSwap, new LinearLayout.LayoutParams(0, -1, 1f));
        IconView icRot = new IconView(this, 10);
        icRot.setOnClickListener(v -> {
            stacked = !stacked;
            prefs.edit().putBoolean("stacked", stacked).apply();
            applyLayout();
            if (icSplit != null) icSplit.invalidate();
        });
        tapFx(icRot);
        bar.addView(icRot, new LinearLayout.LayoutParams(0, -1, 1f));
        IconView gear = new IconView(this, 2);
        gear.setOnClickListener(v -> showSettings());
        tapFx(gear);
        bar.addView(gear, new LinearLayout.LayoutParams(0, -1, 1f));
        bottomBar = bar;
        applyExtraWindows();
        return bar;
    }

    View buildBottomBarOld() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(BAR);
        addBtn(bar, "A", v -> showWindow(0));
        addBtn(bar, "Split", v -> {
            mode = 0;
            applyLayout();
        });
        addBtn(bar, "B", v -> showWindow(1));
        addBtn(bar, "C", v -> showWindow(2));
        addBtn(bar, "D", v -> showWindow(3));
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
        IconView gear = new IconView(this, 2);
        gear.setOnClickListener(v -> showSettings());
        tapFx(gear);
        bar.addView(gear, new LinearLayout.LayoutParams(0, -1, 1f));
        btnA = (TextView) bar.getChildAt(0);
        btnSplit = (TextView) bar.getChildAt(1);
        btnB = (TextView) bar.getChildAt(2);
        View vC = bar.getChildAt(3);
        View vD = bar.getChildAt(4);
        View vSwap = bar.getChildAt(5);
        View vRot = bar.getChildAt(6);
        bar.removeViews(3, 4);
        bar.addView(vRot, 3);
        bar.addView(vC, 4);
        bar.addView(vSwap, 5);
        bar.addView(vD, 6);
        bottomBar = bar;
        applyExtraWindows();
        return bar;
    }

    void addBtn(LinearLayout bar, String t, View.OnClickListener c) {
        TextView b = label(t, 16);
        b.setTextColor(SOFT);
        b.setOnClickListener(c);
        tapFx(b);
        bar.addView(b, new LinearLayout.LayoutParams(0, -1, 1f));
    }

    TextView label(String t, int sp) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(SOFT);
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
        int type;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        IconView(Context c, int type) {
            super(c);
            this.type = type;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(dp(2));
            paint.setColor(SOFT);
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = dp(8);
            if (type == 0) {
                c.drawRoundRect(cx - r, cy - r, cx + r, cy + r, dp(3), dp(3), paint);
                c.drawLine(cx - dp(4), cy, cx + dp(4), cy, paint);
                c.drawLine(cx, cy - dp(4), cx, cy + dp(4), paint);
            } else {
                if (type == 4) {
                    float rr = r * 0.9f;
                    c.drawArc(new android.graphics.RectF(cx - rr, cy - rr, cx + rr, cy + rr), 40, 280, false, paint);
                    double th = Math.toRadians(-40);
                    float qx = cx + (float) Math.cos(th) * rr, qy = cy + (float) Math.sin(th) * rr;
                    float ux = (float) -Math.sin(th), uy = (float) Math.cos(th);
                    float nx = (float) Math.cos(th), ny = (float) Math.sin(th);
                    Paint fp = new Paint(Paint.ANTI_ALIAS_FLAG);
                    fp.setStyle(Paint.Style.FILL);
                    fp.setColor(paint.getColor());
                    android.graphics.Path ap = new android.graphics.Path();
                    ap.moveTo(qx + ux * dp(7), qy + uy * dp(7));
                    ap.lineTo(qx + nx * dp(4), qy + ny * dp(4));
                    ap.lineTo(qx - nx * dp(4), qy - ny * dp(4));
                    ap.close();
                    c.drawPath(ap, fp);
                    if (true) return;
                    float px = cx + (float) Math.cos(th) * rr, py = cy + (float) Math.sin(th) * rr;
                    float tx = (float) -Math.sin(th), ty = (float) Math.cos(th);
                    for (int s = -1; s <= 1; s += 2) {
                        double a = Math.toRadians(150) * s;
                        float rx = (float) (tx * Math.cos(a) - ty * Math.sin(a));
                        float ry = (float) (tx * Math.sin(a) + ty * Math.cos(a));
                        c.drawLine(px, py, px + rx * dp(5), py + ry * dp(5), paint);
                    }
                } else if (type == 5) {
                    c.drawLine(cx - dp(9), cy - dp(6), cx + dp(9), cy - dp(6), paint);
                    c.drawLine(cx - dp(9), cy, cx + dp(9), cy, paint);
                    c.drawLine(cx - dp(9), cy + dp(6), cx + dp(9), cy + dp(6), paint);
                } else if (type == 6) {
                    c.drawRoundRect(cx - dp(9), cy - dp(7), cx + dp(9), cy + dp(3), dp(2), dp(2), paint);
                    c.drawLine(cx, cy + dp(3), cx, cy + dp(7), paint);
                    c.drawLine(cx - dp(4), cy + dp(7), cx + dp(4), cy + dp(7), paint);
                } else if (type == 7) {
                    c.drawRoundRect(cx - dp(5), cy - dp(9), cx + dp(5), cy + dp(9), dp(3), dp(3), paint);
                    c.drawLine(cx - dp(2), cy + dp(6), cx + dp(2), cy + dp(6), paint);
                } else if (type == 8) {
                    c.drawRect(cx - dp(11), cy - dp(9), cx + dp(11), cy + dp(9), paint);
                    if (stacked) c.drawLine(cx - dp(11), cy, cx + dp(11), cy, paint);
                    else c.drawLine(cx, cy - dp(9), cx, cy + dp(9), paint);
                } else if (type == 9) {
                    c.drawLine(cx - dp(11), cy - dp(5), cx + dp(11), cy - dp(5), paint);
                    c.drawLine(cx + dp(11), cy - dp(5), cx + dp(6), cy - dp(9), paint);
                    c.drawLine(cx + dp(11), cy - dp(5), cx + dp(6), cy - dp(1), paint);
                    c.drawLine(cx - dp(11), cy + dp(5), cx + dp(11), cy + dp(5), paint);
                    c.drawLine(cx - dp(11), cy + dp(5), cx - dp(6), cy + dp(1), paint);
                    c.drawLine(cx - dp(11), cy + dp(5), cx - dp(6), cy + dp(9), paint);
                } else if (type == 10) {
                    float rr = dp(9);
                    for (int h = 0; h < 2; h++) {
                        float st = 200 + 180 * h;
                        c.drawArc(new android.graphics.RectF(cx - rr, cy - rr, cx + rr, cy + rr), st, 120, false, paint);
                        double th = Math.toRadians(st + 120);
                        float px = cx + (float) Math.cos(th) * rr, py = cy + (float) Math.sin(th) * rr;
                        float tx = (float) -Math.sin(th), ty = (float) Math.cos(th);
                        for (int s = -1; s <= 1; s += 2) {
                            double a = Math.toRadians(150) * s;
                            float rx = (float) (tx * Math.cos(a) - ty * Math.sin(a));
                            float ry = (float) (tx * Math.sin(a) + ty * Math.cos(a));
                            c.drawLine(px, py, px + rx * dp(5), py + ry * dp(5), paint);
                        }
                    }
                } else if (type == 3) {
                    c.drawCircle(cx - dp(2), cy - dp(2), dp(6), paint);
                    c.drawLine(cx + dp(3), cy + dp(3), cx + dp(8), cy + dp(8), paint);
                } else if (type == 2) {
                    c.drawLine(cx - dp(9), cy - dp(6), cx + dp(9), cy - dp(6), paint);
                    c.drawLine(cx - dp(9), cy, cx + dp(9), cy, paint);
                    c.drawLine(cx - dp(9), cy + dp(6), cx + dp(1), cy + dp(6), paint);
                    if (true) return;
                    for (int k = 0; k < 8; k++) {
                        double ang = Math.PI / 4 * k;
                        float sx = (float) Math.cos(ang);
                        float sy = (float) Math.sin(ang);
                        c.drawLine(cx + sx * dp(7), cy + sy * dp(7), cx + sx * dp(10), cy + sy * dp(10), paint);
                    }
                } else for (int i = -1; i <= 1; i++) {
                    if (i == 0) {
                        c.drawCircle(cx, cy, r * 0.7f, paint);
                        c.drawCircle(cx, cy, r * 0.28f, paint);
                        for (int k = 0; k < 8; k++) {
                            double ang = Math.PI * k / 4;
                            float ca = (float) Math.cos(ang), sa = (float) Math.sin(ang);
                            c.drawLine(cx + ca * r * 0.7f, cy + sa * r * 0.7f, cx + ca * r * 1.1f, cy + sa * r * 1.1f, paint);
                        }
                    }
                }
            }
        }
    }

    static final int GRAY = Color.parseColor("#8A94A6");
    static final int SOFT = Color.parseColor("#97A1B0");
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

    Intent fileIntent(WebChromeClient.FileChooserParams p) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        java.util.ArrayList<String> mimes = new java.util.ArrayList<>();
        String[] t = p.getAcceptTypes();
        if (t != null) {
            for (String s : t) {
                if (s != null && s.contains("/")) mimes.add(s.trim());
            }
        }
        if (mimes.size() == 1) {
            i.setType(mimes.get(0));
        } else if (mimes.size() > 1) {
            i.putExtra(Intent.EXTRA_MIME_TYPES, mimes.toArray(new String[0]));
        }
        if (p.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        return i;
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
            return small;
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
        final String cookies = CookieManager.getInstance().getCookie(url);
        String t = p.web.getTitle();
        String host = Uri.parse(url).getHost();
        final EditText name = nameInput(t != null && !t.trim().isEmpty() ? t : (host != null ? host : url));
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Save shortcut")
                .setView(pad(name))
                
  .setPositiveButton("Save", (d, w) -> {
                    lastShortcutId = null;
                    addShortcut(name.getText().toString(), url, shot, cookies);
                    if (lastShortcutId != null) {
                        String prof = profileForId(lastShortcutId);
                        if (prof != null) {
                            WebView old = p.web;
                            copyCookiesToProfile(prof, url, cookies);
                            WebView nw = p.web;
                            live.put(lastShortcutId, nw);
                            setPaneWeb(p, nw);
                            // page stays as it is, no reload
                            if (!live.containsValue(old)) {
                                try { old.destroy(); } catch (Exception ignored) { }
                            }
                            trimLive(MAX_LIVE);
                            return;
                        }
                        live.values().removeAll(java.util.Collections.singleton(p.web));
                        live.put(lastShortcutId, p.web);
                        trimLive(MAX_LIVE);
                    }
                })              .setNegativeButton("Cancel", null)
                .show();
    }

    void addShortcut(String name, String url, Bitmap shot, String cookies) {
        try {
            JSONArray arr = loadShortcuts();
            JSONArray out = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (o.getString("url").equals(url) && o.optString("name").equals(name.trim())) {
                    new File(shotDir(), o.getString("id") + ".jpg").delete();
                    String oldId = o.getString("id");
                    frozen.remove(oldId);
                    WebView ow = live.remove(oldId);
                    if (ow != null && ow != paneA.web && ow != paneB.web) {
                        try { ow.destroy(); } catch (Exception ignored) { }
                    }
                } else {
                    out.put(o);
                }
            }
            String id = String.valueOf(System.currentTimeMillis());
            lastShortcutId = id;
            JSONObject n = new JSONObject();
            n.put("id", id);
            n.put("name", name.trim().isEmpty() ? url : name.trim());
            n.put("url", url);
            n.put("cookies", cookies == null ? "" : cookies);
            if (profilesOk()) n.put("profile", "sc_" + id);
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
            frozen.remove(id);
            WebView lw = live.remove(id);
            if (lw != null && lw != paneA.web && lw != paneB.web) {
                try { lw.destroy(); } catch (Exception ignored) { }
            }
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

    JSONArray loadRecents() {
        try {
            return new JSONArray(prefs.getString("recents", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    void addRecent(String text) {
        String t = text.trim();
        if (t.isEmpty() || t.equals("about:blank")) return;
        JSONArray old = loadRecents();
        JSONArray out = new JSONArray();
        out.put(t);
        for (int i = 0; i < old.length() && out.length() < 40; i++) {
            String s = old.optString(i);
            if (!s.equalsIgnoreCase(t)) out.put(s);
        }
        prefs.edit().putString("recents", out.toString()).apply();
    }

    void removeRecent(String text) {
        JSONArray old = loadRecents();
        JSONArray out = new JSONArray();
        for (int i = 0; i < old.length(); i++) {
            String s = old.optString(i);
            if (!s.equals(text)) out.put(s);
        }
        prefs.edit().putString("recents", out.toString()).apply();
    }

    View searchRow(String glyph, String text, String sub, View.OnClickListener open, View.OnClickListener remove) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(round(BAR, 14, LINE));
        row.setPadding(dp(12), 0, dp(4), 0);
        TextView g = label(glyph, 16);
        g.setTextColor(GRAY);
        FrameLayout lead = new FrameLayout(this);
        lead.addView(g, new FrameLayout.LayoutParams(-1, -1));
        String host = hostOf(sub != null ? sub : text);
        if (host != null) {
            ImageView ic = new ImageView(this);
            ic.setVisibility(View.GONE);
            lead.addView(ic, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
            loadFavicon(host, ic, g);
        }
        row.addView(lead, new LinearLayout.LayoutParams(dp(28), -1));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setGravity(Gravity.CENTER_VERTICAL);
        TextView t1 = label(text, 14);
        t1.setTextColor(SOFT);
        t1.setSingleLine(true);
        t1.setEllipsize(TextUtils.TruncateAt.END);
        t1.setGravity(Gravity.START);
        tx.addView(t1, new LinearLayout.LayoutParams(-1, -2));
        if (sub != null) {
            TextView t2 = label(sub, 11);
            t2.setTextColor(GRAY);
            t2.setSingleLine(true);
            t2.setEllipsize(TextUtils.TruncateAt.END);
            t2.setGravity(Gravity.START);
            tx.addView(t2, new LinearLayout.LayoutParams(-1, -2));
        }
        row.addView(tx, new LinearLayout.LayoutParams(0, -1, 1f));
        if (remove != null) {
            TextView x = label("\u2715", 14);
            x.setTextColor(GRAY);
            x.setOnClickListener(remove);
            tapFx(x);
            row.addView(x, new LinearLayout.LayoutParams(dp(40), -1));
        }
        row.setOnClickListener(open);
        tapFx(row);
        return row;
    }

    void addSearchTitle(LinearLayout list, String t) {
        TextView h = label(t, 12);
        h.setTextColor(GRAY);
        h.setGravity(Gravity.START);
        h.setPadding(dp(8), dp(12), 0, dp(4));
        list.addView(h, new LinearLayout.LayoutParams(-1, -2));
    }

    void addSearchItem(LinearLayout list, View v) {
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, dp(52));
        rp.setMargins(dp(4), dp(3), dp(4), dp(3));
        list.addView(v, rp);
    }

    void fillSearch(final Dialog dlg, final Pane p, final LinearLayout list, final String query) {
        list.removeAllViews();
        final String q = query.trim();
        String low = q.toLowerCase();
        if (!q.isEmpty()) {
            boolean isLink = !q.contains(" ") && (q.contains(".") || q.startsWith("http"));
            addSearchItem(list, searchRow("\u2192", isLink ? "Open site" : "Search the web for " + q, isLink ? q : null, v -> {
                dlg.dismiss();
                pickWindow(p, q, null);
            }, null));
        }
        if (!q.isEmpty()) {
            JSONArray sc = loadShortcuts();
            for (int i = 0; i < sc.length(); i++) {
                try {
                    final JSONObject o = sc.getJSONObject(i);
                    String nm = o.optString("name");
                    String ur = o.optString("url");
                    if (!nm.toLowerCase().contains(low) && !ur.toLowerCase().contains(low)) continue;
                    addSearchItem(list, searchRow("\u2605", nm, ur, v -> {
                        dlg.dismiss();
                        pickWindow(p, o.optString("url"), o.optString("id"));
                    }, null));
                } catch (Exception ignored) {
                }
            }
        }
        JSONArray rec = loadRecents();
        boolean any = false;
        for (int i = 0; i < rec.length(); i++) {
            final String s = rec.optString(i);
            if (!q.isEmpty() && !s.toLowerCase().contains(low)) continue;
            if (!any) {
                addSearchTitle(list, q.isEmpty() ? "Recent" : "Matches");
                any = true;
            }
            addSearchItem(list, searchRow("\u21BA", s, null, v -> {
                dlg.dismiss();
                pickWindow(p, s, null);
            }, v -> {
                removeRecent(s);
                fillSearch(dlg, p, list, query);
            }));
        }
        if (q.isEmpty() && !any) {
            TextView e = label("Your searches and links will show here.", 13);
            e.setTextColor(GRAY);
            e.setPadding(dp(8), dp(40), dp(8), dp(40));
            list.addView(e);
        }
    }

    void showWebSearch(final Pane p) {
        final Dialog dlg = new Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar) {
            @Override
            public void dismiss() {
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                    if (holdSearch) {
                        holdSearch = false;
                        final boolean[] done = {false};
                        heldClose = () -> {
                            if (done[0]) return;
                            done[0] = true;
                            heldClose = null;
                            super.dismiss();
                        };
                        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(heldClose, 1500);
                    } else {
                        super.dismiss();
                    }
                });
            }
        };
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(BG);
        col.setPadding(dp(10), dp(28), dp(10), dp(10));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = label("\u2190", 20);
        back.setOnClickListener(v -> dlg.dismiss());
        tapFx(back);
        top.addView(back, new LinearLayout.LayoutParams(dp(40), -1));
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Search or type link");
        input.setHintTextColor(GRAY);
        input.setTextColor(SOFT);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        input.setBackground(round(BAR, 24, LINE));
        input.setPadding(dp(16), 0, dp(16), 0);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_GO);
        top.addView(input, new LinearLayout.LayoutParams(0, -1, 1f));
        col.addView(top, new LinearLayout.LayoutParams(-1, dp(46)));

        ScrollView sv = new ScrollView(this);
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams svp = new LinearLayout.LayoutParams(-1, 0, 1f);
        svp.topMargin = dp(8);
        col.addView(sv, svp);
        fillSearch(dlg, p, list, "");

        input.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                fillSearch(dlg, p, list, s.toString());
            }

            @Override
            public void afterTextChanged(android.text.Editable e) {
            }
        });
        input.setOnEditorActionListener((v, actionId, ev) -> {
            String t = input.getText().toString().trim();
            if (!t.isEmpty()) {
                dlg.dismiss();
                pickWindow(p, t, null);
            }
            return true;
        });

        dlg.setContentView(col);
        dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dlg.show();
        dlg.getWindow().setLayout(-1, -1);
        input.requestFocus();
    }

    void openInPane(Pane target, String text, String id) {
        if (id != null) openShortcut(target, id, text);
        else go(target, text);
        if (mode != 0) showOnly(target);
    }

    void pickWindow(final Pane def, final String text, final String id) {
        if (true) {
            holdSearch = true;
            openInPane(def, text, id);
            return;
        }
        final Dialog d = new Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(BG, 22, LINE));
        card.setPadding(dp(18), dp(16), dp(18), dp(18));

        TextView ttl = label("Open in", 16);
        ttl.setGravity(Gravity.START);
        card.addView(ttl, new LinearLayout.LayoutParams(-1, -2));
        TextView sub = label(text, 12);
        sub.setTextColor(GRAY);
        sub.setGravity(Gravity.START);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.setMargins(0, dp(2), 0, dp(14));
        card.addView(sub, sp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final Pane[] targets = {paneA, paneB};
        String[] names = {"A", "B"};
        for (int i = 0; i < 2; i++) {
            final Pane tp = targets[i];
            TextView chip = label(names[i], 18);
            chip.setPadding(0, dp(14), 0, dp(14));
            style(chip, tp == def);
            chip.setOnClickListener(v -> {
                d.dismiss();
                openInPane(tp, text, id);
            });
            tapFx(chip);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1f);
            cp.setMargins(dp(4), 0, dp(4), 0);
            row.addView(chip, cp);
        }
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));

        d.setContentView(card);
        d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        d.show();
        d.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.82f), -2);
    }

    java.util.HashMap<String, Bitmap> iconCache = new java.util.HashMap<>();

    String hostOf(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty() || t.contains(" ")) return null;
        if (!t.startsWith("http://") && !t.startsWith("https://")) {
            if (!t.contains(".")) return null;
            t = "https://" + t;
        }
        try {
            String h = Uri.parse(t).getHost();
            return (h == null || !h.contains(".")) ? null : h;
        } catch (Exception e) {
            return null;
        }
    }

    void loadFavicon(final String host, final ImageView ic, final TextView glyph) {
        Bitmap mem = iconCache.get(host);
        if (mem != null) {
            ic.setImageBitmap(mem);
            ic.setVisibility(View.VISIBLE);
            glyph.setVisibility(View.GONE);
            return;
        }
        final File f = new File(getCacheDir(), "ico_" + host.replaceAll("[^a-zA-Z0-9.]", "_") + ".png");
        new Thread(() -> {
            Bitmap bmp = null;
            try {
                if (f.exists()) {
                    bmp = BitmapFactory.decodeFile(f.getAbsolutePath());
                } else {
                    java.net.HttpURLConnection con = (java.net.HttpURLConnection) new java.net.URL(
                            "https://www.google.com/s2/favicons?sz=64&domain=" + host).openConnection();
                    con.setConnectTimeout(4000);
                    con.setReadTimeout(4000);
                    java.io.InputStream in = con.getInputStream();
                    bmp = BitmapFactory.decodeStream(in);
                    in.close();
                    if (bmp != null) {
                        FileOutputStream out = new FileOutputStream(f);
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
                        out.close();
                    }
                }
            } catch (Exception ignored) {
            }
            final Bitmap res = bmp;
            if (res != null) {
                runOnUiThread(() -> {
                    iconCache.put(host, res);
                    ic.setImageBitmap(res);
                    ic.setVisibility(View.VISIBLE);
                    glyph.setVisibility(View.GONE);
                });
            }
        }).start();
    }

    void showShortcuts(final Pane p) {
        final Dialog dlg = new Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(BG);
        col.setPadding(dp(10), dp(28), dp(10), dp(10));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label("Shortcuts", 16);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        title.setPadding(dp(6), 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(0, -1, 1f));
        TextView close = label("\u2715", 16);
        close.setOnClickListener(v -> dlg.dismiss());
        tapFx(close);
        head.addView(close, new LinearLayout.LayoutParams(dp(40), -1));
        col.addView(head, new LinearLayout.LayoutParams(-1, dp(40)));

        LinearLayout sc = new LinearLayout(this);
        sc.setOrientation(LinearLayout.HORIZONTAL);
        sc.setGravity(Gravity.CENTER_VERTICAL);
        sc.setBackground(round(BAR, 22, LINE));
        sc.setPadding(dp(14), 0, dp(14), 0);
        sc.addView(new IconView(this, 3), new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView st = label("Web search", 14);
        st.setTextColor(SOFT);
        st.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        st.setPadding(dp(8), 0, 0, 0);
        sc.addView(st, new LinearLayout.LayoutParams(0, -1, 1f));
        sc.setOnClickListener(v -> {
            showWebSearch(p);
            dlg.dismiss();
        });
        tapFx(sc);
        LinearLayout.LayoutParams scp = new LinearLayout.LayoutParams(-1, dp(46));
        scp.setMargins(dp(4), dp(8), dp(4), dp(8));
        col.addView(sc, scp);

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
        dlg.getWindow().setLayout(-1, -1);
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
        for (int k = arr.length() % 2; row != null && k > 0 && k < 2; k++) {
            LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(0, 1, 1f);
            fp.setMargins(dp(4), dp(4), dp(4), dp(4));
            row.addView(new View(this), fp);
        }
    }

    View makeCard(final Dialog dlg, final Pane p, final LinearLayout list, JSONObject o) throws Exception {
        final String id = o.getString("id");
        final String name = o.getString("name");
        final String url = o.getString("url");
        final String ck = o.optString("cookies", "");
        final boolean own = o.optString("profile", "").length() > 0;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(BAR, 12, LINE));
        card.setClipToOutline(true);
        tapFx(card);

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
        tapFx(x);
        head.addView(x, new LinearLayout.LayoutParams(dp(30), -1));
        card.addView(head, new LinearLayout.LayoutParams(-1, dp(30)));

        Bitmap bmp = BitmapFactory.decodeFile(new File(shotDir(), id + ".jpg").getPath());
        if (bmp != null) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImageBitmap(bmp);
            card.addView(iv, new LinearLayout.LayoutParams(-1, dp(160)));
        } else {
            TextView ph = label(name.substring(0, 1).toUpperCase(), 28);
            ph.setTextColor(ACCENT);
            ph.setBackgroundColor(BAR_FOCUS);
            card.addView(ph, new LinearLayout.LayoutParams(-1, dp(160)));
        }

        card.setOnClickListener(v -> {
            dlg.dismiss();
            String nowCk = CookieManager.getInstance().getCookie(url);
            if (!own && ck.length() > 0 && !ck.equals(nowCk == null ? "" : nowCk)) resetShortcut(id);
            if (!own) restoreCookies(url, ck);
            openShortcut(p, id, url);
            p.url.setText(p.web.getUrl() != null ? p.web.getUrl() : url);
            setFocused(p);
        });
        card.setOnLongClickListener(v -> {
            renameShortcut(dlg, p, list, id, name);
            return true;
        });
        return card;
    }

    void updateTabs() {
        String shown = mode == 1 ? labOf(first) : (mode == 2 ? labOf(second) : "");
        for (int i = 0; i < 4; i++) {
            if (winBtn[i] == null) continue;
            boolean on = shown.equals(slotName(i));
            winBtn[i].setTextColor(on ? ACCENT : SOFT);
            GradientDrawable wg = new GradientDrawable();
            wg.setColor(on ? BAR_FOCUS : Color.TRANSPARENT);
            wg.setStroke(dp(2), Color.parseColor("#3A4250"));
            winBtn[i].setBackground(wg);
        }
        if (icSplit != null) {
            icSplit.paint.setColor(mode == 0 ? ACCENT : SOFT);
            icSplit.invalidate();
        }
    }

    void updateTabsV2() {
        String shown = mode == 1 ? labOf(first) : (mode == 2 ? labOf(second) : "");
        for (int i = 0; i < 4; i++) {
            if (winBtn[i] == null) continue;
            boolean on = shown.equals(slotName(i));
            winBtn[i].setTextColor(on ? ACCENT : SOFT);
            winBtn[i].setBackgroundColor(on ? BAR_FOCUS : Color.TRANSPARENT);
        }
        if (icSplit != null) {
            icSplit.paint.setColor(mode == 0 ? ACCENT : SOFT);
            icSplit.invalidate();
        }
    }

    void updateTabsOld() {
        String shown = mode == 1 ? labOf(first) : (mode == 2 ? labOf(second) : "");
        boolean aOnly = shown.equals("A");
        boolean bOnly = shown.equals("B");
        mark(btnA, aOnly);
        mark(btnB, bOnly);
        mark(btnSplit, mode == 0);
        if (bottomBar != null) {
            mark((TextView) bottomBar.getChildAt(4), shown.equals("C"));
            mark((TextView) bottomBar.getChildAt(6), shown.equals("D"));
        }
    }

    void mark(TextView b, boolean on) {
        b.setTextColor(on ? ACCENT : SOFT);
        if (on) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(BAR_FOCUS);
            g.setCornerRadius(dp(8));
            g.setStroke(dp(2), ACCENT);
            b.setBackground(new android.graphics.drawable.InsetDrawable(g, dp(5), dp(5), dp(5), dp(5)));
        } else {
            b.setBackground(null);
        }
    }

    boolean profilesOk() {
        try {
            return androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.MULTI_PROFILE);
        } catch (Throwable t) {
            return false;
        }
    }

    String profileForId(String id) {
        try {
            JSONArray arr = loadShortcuts();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (o.getString("id").equals(id)) {
                    String pf = o.optString("profile", "");
                    return pf.isEmpty() ? null : pf;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    void copyCookiesToProfile(String profile, String url, String cookies) {
        if (cookies == null || cookies.isEmpty()) return;
        try {
            CookieManager pc = androidx.webkit.ProfileStore.getInstance().getOrCreateProfile(profile).getCookieManager();
            for (String c : cookies.split(";")) {
                if (c.indexOf('=') > 0) pc.setCookie(url, c.trim() + "; Path=/");
            }
            pc.flush();
        } catch (Throwable ignored) {
        }
    }

    void resetShortcut(String id) {
        frozen.remove(id);
        live.remove(id);
    }

    void restoreCookies(String url, String saved) {
        if (saved == null || saved.isEmpty()) return;
        try {
            CookieManager cm = CookieManager.getInstance();
            String host = Uri.parse(url).getHost();
            if (host == null) return;
            int dots = host.length() - host.replace(".", "").length();
            String parent = dots >= 2 ? host.substring(host.indexOf('.') + 1) : null;
            String old = cm.getCookie(url);
            if (old != null) {
                for (String c : old.split(";")) {
                    int e = c.indexOf('=');
                    if (e <= 0) continue;
                    String gone = c.substring(0, e).trim() + "=; Max-Age=0; Path=/";
                    cm.setCookie(url, gone);
                    cm.setCookie(url, gone + "; Domain=" + host);
                    if (parent != null) cm.setCookie(url, gone + "; Domain=" + parent);
                }
            }
            for (String c : saved.split(";")) {
                if (c.indexOf('=') > 0) cm.setCookie(url, c.trim() + "; Path=/");
            }
            cm.flush();
        } catch (Exception ignored) {
        }
    }

    static final String DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    static final String CHROME_MOBILE_UA = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";

    void animateIn(View v, int dir) {
        int style = prefs.getInt("anim", 1);
        if (style == 0) return;
        int sp = prefs.getInt("animSpeed", 1);
        long d = sp == 0 ? 160 : (sp == 2 ? 420 : 260);
        float w = getResources().getDisplayMetrics().widthPixels;
        float h = getResources().getDisplayMetrics().heightPixels;
        v.animate().cancel();
        v.setAlpha(1f);
        v.setTranslationX(0f);
        v.setTranslationY(0f);
        v.setScaleX(1f);
        v.setScaleY(1f);
        v.setRotationY(0f);
        v.setCameraDistance(8000f * getResources().getDisplayMetrics().density);
        android.view.ViewPropertyAnimator a = v.animate().setDuration(d);
        if (style == 1) {
            v.setTranslationX(dir * w);
            a.translationX(0f).setInterpolator(new DecelerateInterpolator(2f));
        } else if (style == 2) {
            v.setAlpha(0f);
            a.alpha(1f).setInterpolator(new DecelerateInterpolator());
        } else if (style == 3) {
            v.setScaleX(0.88f);
            v.setScaleY(0.88f);
            v.setAlpha(0f);
            a.scaleX(1f).scaleY(1f).alpha(1f).setInterpolator(new OvershootInterpolator(1.2f));
        } else if (style == 4) {
            v.setTranslationY(h * 0.12f);
            v.setAlpha(0f);
            a.translationY(0f).alpha(1f).setInterpolator(new DecelerateInterpolator(2f));
        } else {
            v.setRotationY(dir * 70f);
            v.setAlpha(0f);
            a.rotationY(0f).alpha(1f).setInterpolator(new DecelerateInterpolator(2f));
        }
        a.start();
    }

    void previewAnim() {
        if (focused != null) animateIn(focused.root, focused == paneA ? -1 : 1);
    }

    void applySettings() {
        boolean bars = prefs.getBoolean("bars", true);
        paneA.root.getChildAt(0).setVisibility(bars ? View.VISIBLE : View.GONE);
        paneB.root.getChildAt(0).setVisibility(bars ? View.VISIBLE : View.GONE);
        applyBrowser(paneA, true);
        applyBrowser(paneB, true);
        if (prefs.getBoolean("keepOn", false)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    void toggleDesktop() {
        prefs.edit().putBoolean("desktop", !prefs.getBoolean("desktop", false)).apply();
        applyBrowser(paneA, true);
        applyBrowser(paneB, true);
        syncDeskIcons();
    }

    void syncDeskIcons() {
        int t = prefs.getBoolean("desktop", false) ? 7 : 6;
        if (paneA != null && paneA.desk != null) {
            paneA.desk.type = t;
            paneA.desk.invalidate();
        }
        if (paneB != null && paneB.desk != null) {
            paneB.desk.type = t;
            paneB.desk.invalidate();
        }
    }

    void applyBrowser(Pane p, boolean reload) {
        WebSettings s = p.web.getSettings();
        s.setTextZoom(prefs.getInt("textZoom", 100));
        boolean desk = prefs.getBoolean("desktop", false);
        boolean fixGoogle = prefs.getBoolean("fix_google_login", false);
        
        String newUA = WebSettings.getDefaultUserAgent(this).replace("; wv", "").replace(" Version/4.0", "");
        
        if (fixGoogle) {
            newUA = CHROME_MOBILE_UA;
            s.setUseWideViewPort(true);
            s.setLoadWithOverviewMode(true);
        } else if (desk) {
            newUA = DESKTOP_UA;
            s.setUseWideViewPort(true);
            s.setLoadWithOverviewMode(true);
        } else {
            s.setUseWideViewPort(false);
            s.setLoadWithOverviewMode(false);
        }

        if (!s.getUserAgentString().equals(newUA)) {
            s.setUserAgentString(newUA);
            p.web.setTag(fixGoogle || desk);
            if (reload) p.web.reload();
        }
    }

    void clearShortcuts() {
        try {
            JSONArray arr = loadShortcuts();
            for (int i = 0; i < arr.length(); i++) {
                new File(shotDir(), arr.getJSONObject(i).getString("id") + ".jpg").delete();
            }
        } catch (Exception ignored) {
        }
        prefs.edit().remove("shortcuts").apply();
        toast("Shortcuts cleared");
    }

    void closeSheet(final Dialog dlg, View col) {
        col.animate().translationX(col.getWidth()).setDuration(200).withEndAction(() -> dlg.dismiss()).start();
    }

    void showSettings() {
        final Dialog dlg = new Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(BG);
        col.setPadding(dp(12), dp(28), dp(12), dp(10));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label("Settings", 18);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        title.setPadding(dp(6), 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(0, -1, 1f));
        TextView close = label("\u2715", 16);
        close.setOnClickListener(v -> closeSheet(dlg, col));
        tapFx(close);
        head.addView(close, new LinearLayout.LayoutParams(dp(40), -1));
        col.addView(head, new LinearLayout.LayoutParams(-1, dp(44)));

        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list, new ScrollView.LayoutParams(-1, -2));
        col.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        buildSettings(list);
        softenTexts(col);

        dlg.setContentView(col);
        dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dlg.getWindow().setGravity(Gravity.END);
        dlg.show();
        final int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.88f);
        dlg.getWindow().setLayout(width, -1);
        col.setTranslationX(width);
        col.animate().translationX(0f).setDuration(240).setInterpolator(new DecelerateInterpolator(2f)).start();
    }

    void buildSettings(LinearLayout list) {
        LinearLayout c = category(list, "TAB ANIMATION");
        chipRow(c, "Style", "V1 Slide  \u00B7  V2 Fade  \u00B7  V3 Zoom  \u00B7  V4 Rise  \u00B7  V5 Flip",
                "anim", new String[]{"None", "V1", "V2", "V3", "V4", "V5"}, new int[]{0, 1, 2, 3, 4, 5}, 1,
                () -> previewAnim());
        chipRow(c, "Speed", null, "animSpeed", new String[]{"Fast", "Normal", "Slow"}, new int[]{0, 1, 2}, 1,
                () -> previewAnim());

        c = category(list, "TAP EFFECT");
        chipRow(c, "Style", "Dim fades the button, Pop shrinks it, Ripple spreads a wave",
                "tapfx", new String[]{"None", "Dim", "Pop", "Ripple"}, new int[]{0, 1, 2, 3}, 2, null);

        c = category(list, "LAYOUT");
        switchRow(c, "Side by side", "Put the two panels next to each other", !stacked, (b, on) -> {
            stacked = !on;
            prefs.edit().putBoolean("stacked", stacked).apply();
            applyLayout();
        });
        switchRow(c, "Address bars", "Show the address bar on each panel", prefs.getBoolean("bars", true), (b, on) -> {
            prefs.edit().putBoolean("bars", on).apply();
            applySettings();
        });
        actionRow(c, "Reset split to 50/50", v -> {
            ratio = 0.5f;
            prefs.edit().putFloat("ratio", ratio).apply();
            applyWeights();
        });

        c = category(list, "BROWSER");
        switchRow(c, "Fix Google Login", "Spoofs Chrome User-Agent and disables adblocking for Google domains to fix blank login pages", prefs.getBoolean("fix_google_login", false), (b, on) -> {
            prefs.edit().putBoolean("fix_google_login", on).apply();
            applyBrowser(paneA, true);
            applyBrowser(paneB, true);
        });
        switchRow(c, "Stop Input Zoom", "Stops the screen from zooming in when you tap a text field (pinch-to-zoom still works)", prefs.getBoolean("stopInputZoom", false), (b, on) -> {
            prefs.edit().putBoolean("stopInputZoom", on).apply();
            paneA.web.reload();
            paneB.web.reload();
        });
        switchRow(c, "Desktop site", "Ask websites for the laptop version", prefs.getBoolean("desktop", false), (b, on) -> {
            prefs.edit().putBoolean("desktop", on).apply();
            syncDeskIcons();
            applyBrowser(paneA, true);
            applyBrowser(paneB, true);
        });
        chipRow(c, "Text size", null, "textZoom", new String[]{"S", "M", "L", "XL"}, new int[]{90, 100, 115, 130}, 100,
                () -> {
                    applyBrowser(paneA, false);
                    applyBrowser(paneB, false);
                });

        c = category(list, "WINDOWS");
        switchRow(c, "Add window C", "Adds a C button to the bottom bar", prefs.getBoolean("winC", false), (b, on) -> setExtraWindow(0, on));
        switchRow(c, "Add window D", "Adds a D button to the bottom bar", prefs.getBoolean("winD", false), (b, on) -> setExtraWindow(1, on));

        c = category(list, "MEMORY");
        switchRow(c, "Pause hidden panel", "Saves RAM when one panel is full screen", prefs.getBoolean("pauseHidden", true), (b, on) -> {
            prefs.edit().putBoolean("pauseHidden", on).apply();
            applyLayout();
        });
        actionRow(c, "Clear cache", v -> {
            paneA.web.clearCache(true);
            paneB.web.clearCache(true);
            toast("Cache cleared");
        });

        c = category(list, "SCREEN");
        switchRow(c, "Keep screen on", "Stop the screen from turning off", prefs.getBoolean("keepOn", false), (b, on) -> {
            prefs.edit().putBoolean("keepOn", on).apply();
            applySettings();
        });

        c = category(list, "SHORTCUTS");
        actionRow(c, "Clear all shortcuts", v -> new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Clear all shortcuts?")
                .setMessage("This removes every saved shortcut and its screenshot.")
                .setPositiveButton("Clear", (d, w) -> clearShortcuts())
                .setNegativeButton("Cancel", null)
                .show());

        c = category(list, "ABOUT");
        TextView about = label("Viwlight 1.0  \u00B7  two panels, one app", 12);
        about.setTextColor(GRAY);
        about.setGravity(Gravity.START);
        about.setPadding(dp(12), dp(14), dp(12), dp(14));
        addRow(c, about);
        list.addView(new View(this), new LinearLayout.LayoutParams(-1, dp(24)));
    }

    LinearLayout category(LinearLayout list, String title) {
        TextView h = label(title, 11);
        h.setTextColor(GRAY);
        h.setGravity(Gravity.START);
        h.setPadding(dp(6), dp(16), 0, dp(6));
        list.addView(h);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(BAR, 12, LINE));
        list.addView(card, new LinearLayout.LayoutParams(-1, -2));
        return card;
    }

    void addRow(LinearLayout card, View row) {
        if (card.getChildCount() > 0) {
            View ln = new View(this);
            ln.setBackgroundColor(LINE);
            card.addView(ln, new LinearLayout.LayoutParams(-1, dp(1)));
        }
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    void softenTexts(View v) {
        if (v instanceof TextView && !(v instanceof EditText)
                && ((TextView) v).getCurrentTextColor() == Color.WHITE) {
            ((TextView) v).setTextColor(SOFT);
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) softenTexts(g.getChildAt(i));
        }
    }

    void style(TextView c, boolean on) {
        c.setTextColor(on ? ACCENT : SOFT);
        c.setBackground(round(on ? BAR_FOCUS : BAR, 8, on ? ACCENT : LINE));
    }

    void chipRow(LinearLayout card, String title, String desc, final String key, String[] names,
                 final int[] vals, int def, final Runnable after) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(12), dp(10), dp(12), dp(12));
        TextView t = label(title, 14);
        t.setGravity(Gravity.START);
        row.addView(t);
        if (desc != null) {
            TextView d = label(desc, 11);
            d.setGravity(Gravity.START);
            d.setTextColor(GRAY);
            row.addView(d);
        }
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(0, dp(8), 0, 0);
        final TextView[] cs = new TextView[names.length];
        int cur = prefs.getInt(key, def);
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView chip = label(names[i], 13);
            chip.setPadding(dp(4), dp(8), dp(4), dp(8));
            style(chip, vals[i] == cur);
            chip.setOnClickListener(v -> {
                prefs.edit().putInt(key, vals[idx]).apply();
                for (int j = 0; j < cs.length; j++) style(cs[j], j == idx);
                if (after != null) after.run();
            });
            cs[i] = chip;
            tapFx(chip);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            clp.setMargins(dp(2), 0, dp(2), 0);
            chips.addView(chip, clp);
        }
        row.addView(chips);
        addRow(card, row);
    }

    void switchRow(LinearLayout card, String title, String desc, boolean on,
                   android.widget.CompoundButton.OnCheckedChangeListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(10), dp(8), dp(10));
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView t = label(title, 14);
        t.setGravity(Gravity.START);
        txt.addView(t);
        if (desc != null) {
            TextView d = label(desc, 11);
            d.setGravity(Gravity.START);
            d.setTextColor(GRAY);
            txt.addView(d);
        }
        row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(on);
        sw.setOnCheckedChangeListener(l);
        row.setOnClickListener(v -> sw.toggle());
        tapFx(row);
        row.addView(sw, new LinearLayout.LayoutParams(-2, -2));
        addRow(card, row);
    }

    void actionRow(LinearLayout card, String title, View.OnClickListener c) {
        TextView t = label(title, 14);
        t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        t.setTextColor(ACCENT);
        t.setPadding(dp(12), dp(14), dp(12), dp(14));
        t.setOnClickListener(c);
        tapFx(t);
        addRow(card, t);
    }

    @SuppressLint("ClickableViewAccessibility")
    void tapFx(View target) {
        target.setOnTouchListener((view, e) -> {
            int fx = prefs.getInt("tapfx", 2);
            int act = e.getAction();
            if (act == MotionEvent.ACTION_DOWN) {
                if (fx == 1) {
                    view.setAlpha(0.55f);
                } else if (fx == 2) {
                    view.animate().cancel();
                    view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90).start();
                } else if (fx == 3 && view.getForeground() == null) {
                    view.setForeground(new android.graphics.drawable.RippleDrawable(
                            android.content.res.ColorStateList.valueOf(Color.parseColor("#554F8CFF")),
                            null, new ColorDrawable(Color.WHITE)));
                }
                if (fx != 3 && view.getForeground() != null) view.setForeground(null);
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                if (fx == 1 || fx == 2) {
                    view.setAlpha(1f);
                    view.animate().cancel();
                    view.animate().scaleX(1f).scaleY(1f).setDuration(160)
                            .setInterpolator(new OvershootInterpolator(2f)).start();
                }
            }
            return false;
        });
    }

    void saveBlob(Pane p, String u, String cd, String mime) {
        String m = (mime == null || mime.isEmpty()) ? "application/octet-stream" : mime;
        String name = URLUtil.guessFileName(u, cd, m);
        String js = "(function(){var n=window.__vwName||" + JSONObject.quote(name) + ";window.__vwName=null;"
                + "fetch(" + JSONObject.quote(u) + ").then(function(r){return r.blob();}).then(function(b){"
                + "var fr=new FileReader();fr.onloadend=function(){"
                + "VwBlob.save(fr.result.split(',')[1],n,b.type||" + JSONObject.quote(m) + ");};"
                + "fr.readAsDataURL(b);});})();";
        p.web.evaluateJavascript(js, null);
    }

    void showOnly(Pane p) {
        int newMode = (p == first) ? 1 : 2;
        boolean changed = mode != newMode;
        mode = newMode;
        final View tv = p.root;
        final int dir = (p == paneA) ? -1 : 1;
        if (changed) tv.post(() -> animateIn(tv, dir));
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
        updateTabs();
        if (mode == 2 && prefs.getBoolean("pauseHidden", true)) first.web.onPause(); else first.web.onResume();
        if (mode != 2) kick(first.web);
        if (mode != 1) kick(second.web);
        if (mode == 1 && prefs.getBoolean("pauseHidden", true)) second.web.onPause(); else second.web.onResume();
        syncStatusBar();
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

    void syncStatusBar() {
        if (first == null || second == null) return;
        Pane top = mode == 1 ? first : (mode == 2 ? second : (stacked ? first : focused));
        if (top == null) top = first;
        int col = top == focused ? BAR_FOCUS : BAR;
        getWindow().setStatusBarColor(col);
    }

    void setFocused(Pane p) {
        focused = p;
        paneA.root.getChildAt(0).setBackgroundColor(p == paneA ? BAR_FOCUS : BAR);
        paneB.root.getChildAt(0).setBackgroundColor(p == paneB ? BAR_FOCUS : BAR);
        syncStatusBar();
    }

    void go(Pane p, String text) {
        addRecent(text);
        quickRecord(normalize(text));
        hideQuick();
        String target = normalize(text);
        loadInPane(p, target);
        p.url.setText(target);
        p.url.clearFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(p.url.getWindowToken(), 0);
        p.web.requestFocus();
        setFocused(p);
    }

    void loadInPane(Pane p, String target) {
        if (live.containsValue(p.web)) {
            WebView fresh = newWeb();
            setPaneWeb(p, fresh);
            fresh.loadUrl(target);
        } else {
            p.web.loadUrl(target);
        }
    }

    android.widget.PopupWindow quickPop;
    static final int QUICK_MAX = 7;

    String hostKey(String u) {
        try {
            String h = Uri.parse(u).getHost();
            if (h == null) return "";
            h = h.toLowerCase();
            return h.startsWith("www.") ? h.substring(4) : h;
        } catch (Exception e) {
            return "";
        }
    }

    String originOf(String u) {
        try {
            Uri x = Uri.parse(u);
            if (x.getHost() == null || x.getScheme() == null) return null;
            return x.getScheme() + "://" + x.getHost();
        } catch (Exception e) {
            return null;
        }
    }

    boolean isPinned(String o) {
        String k = hostKey(o);
        return k.equals("multibundle.vercel.app") || k.equals("claude.ai");
    }

    JSONArray loadQuick() {
        try {
            JSONArray a = new JSONArray(prefs.getString("quick", ""));
            if (a.length() > 0) return a;
        } catch (Exception ignored) {
        }
        JSONArray d = new JSONArray();
        d.put("https://multibundle.vercel.app");
        d.put("https://claude.ai");
        return d;
    }

    void quickRecord(String url) {
        if (url == null || !url.startsWith("http")) return;
        if (url.contains("google.com/search?")) return;
        String o = originOf(url);
        if (o == null) return;
        String k = hostKey(o);
        JSONArray old = loadQuick();
        java.util.ArrayList<String> list = new java.util.ArrayList<>();
        list.add(o);
        for (int i = 0; i < old.length(); i++) {
            String s = old.optString(i);
            if (!hostKey(s).equals(k)) list.add(s);
        }
        String[] pins = {"https://multibundle.vercel.app", "https://claude.ai"};
        for (String pn : pins) {
            boolean has = false;
            for (String s : list) if (hostKey(s).equals(hostKey(pn))) has = true;
            if (!has) list.add(pn);
        }
        while (list.size() > QUICK_MAX) {
            int idx = -1;
            for (int i = list.size() - 1; i >= 0; i--) {
                if (!isPinned(list.get(i))) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) break;
            list.remove(idx);
        }
        JSONArray out = new JSONArray();
        for (String s : list) out.put(s);
        prefs.edit().putString("quick", out.toString()).apply();
    }

    void hideQuick() {
        if (quickPop != null) {
            try { quickPop.dismiss(); } catch (Exception ignored) { }
            quickPop = null;
        }
    }

    void showQuick(final Pane p) {
        hideQuick();
        java.util.HashSet<String> open = new java.util.HashSet<>();
        Pane[] ps = {paneA, paneB};
        for (Pane q : ps) {
            if (q == null || q.web == null) continue;
            if (q.url.getText().length() == 0) continue;
            String u = q.web.getUrl();
            if (u != null) open.add(hostKey(u));
        }
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(BAR, 0, LINE));
        card.setPadding(0, 0, 0, 0);
        JSONArray arr = loadQuick();
        int shown = 0;
        for (int i = 0; i < arr.length(); i++) {
            final String target = arr.optString(i);
            String k = hostKey(target);
            if (open.contains(k)) continue;
            String name = k.equals("multibundle.vercel.app") ? "Multi Bundle  \u00b7  " + k : (k.equals("claude.ai") ? "Claude  \u00b7  " + k : k);
            TextView t = label(name, 14);
            t.setTextColor(Color.parseColor("#E6E8EC"));
            t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            t.setPadding(dp(12), 0, dp(12), 0);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setOnClickListener(v -> {
                hideQuick();
                go(p, target);
            });
            tapFx(t);
            if (shown > 0) {
                View dv = new View(this);
                dv.setBackgroundColor(LINE);
                card.addView(dv, new LinearLayout.LayoutParams(-1, dp(1)));
            }
            card.addView(t, new LinearLayout.LayoutParams(-1, dp(46)));
            shown++;
        }
        if (shown == 0) return;
        int w = Math.max(p.url.getWidth(), dp(240));
        quickPop = new android.widget.PopupWindow(card, w, -2, false);
        quickPop.setElevation(dp(8));
        try {
            quickPop.showAsDropDown(p.url, 0, dp(4));
        } catch (Exception ignored) {
        }
    }

    TextView dlBanner;
    Runnable dlHide;
    boolean dlRegistered;
    java.util.HashSet<Long> dlIds = new java.util.HashSet<>();

    String dlFile = "Download";
    Uri dlUri;
    String dlMime;
    boolean dlDone;
    boolean dlOk;
    LinearLayout dlCard;
    TextView dlNameTv, dlStateTv, dlOpenBtn;
    View dlIconV;
    android.widget.ProgressBar dlProg;
    Runnable dlCardHide;

    void showBanner(final String text, final boolean done) {
        runOnUiThread(() -> {
            final android.view.ViewGroup decor = (android.view.ViewGroup) getWindow().getDecorView();
            final boolean ok = done && text.startsWith("Downloaded");
            if (dlCard != null && dlCardHide != null) dlCard.removeCallbacks(dlCardHide);
            boolean fresh = dlCard == null || dlCard.getParent() == null;
            if (fresh) {
                dlCard = new LinearLayout(this);
                dlCard.setOrientation(LinearLayout.HORIZONTAL);
                dlCard.setGravity(Gravity.CENTER_VERTICAL);
                dlCard.setPadding(dp(12), 0, dp(8), 0);
                int softCard = Color.parseColor("#20262F");
                dlCard.setBackground(round(softCard, 14, softCard));
                dlCard.setElevation(0f);

                dlIconV = new View(this) {
                    @Override
                    protected void onDraw(Canvas c) {
                        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(dp(2));
                        p.setStrokeCap(Paint.Cap.ROUND);
                        p.setStrokeJoin(Paint.Join.ROUND);
                        p.setColor(dlDone ? ACCENT : SOFT);
                        float w = getWidth(), h = getHeight();
                        android.graphics.Path a = new android.graphics.Path();
                        if (dlOk) {
                            a.moveTo(w * .25f, h * .44f);
                            a.lineTo(w * .42f, h * .61f);
                            a.lineTo(w * .75f, h * .25f);
                            a.moveTo(w * .2f, h * .83f);
                            a.lineTo(w * .8f, h * .83f);
                        } else {
                            a.moveTo(w * .5f, h * .17f);
                            a.lineTo(w * .5f, h * .62f);
                            a.moveTo(w * .29f, h * .46f);
                            a.lineTo(w * .5f, h * .67f);
                            a.lineTo(w * .71f, h * .46f);
                            a.moveTo(w * .2f, h * .83f);
                            a.lineTo(w * .8f, h * .83f);
                        }
                        c.drawPath(a, p);
                    }
                };
                dlCard.addView(dlIconV, new LinearLayout.LayoutParams(dp(22), dp(22)));

                LinearLayout meta = new LinearLayout(this);
                meta.setOrientation(LinearLayout.VERTICAL);
                meta.setGravity(Gravity.CENTER_VERTICAL);
                meta.setPadding(dp(10), 0, dp(8), 0);
                dlNameTv = new TextView(this);
                dlNameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                dlNameTv.setTextColor(Color.parseColor("#D5DAE3"));
                dlNameTv.setSingleLine(true);
                dlNameTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                meta.addView(dlNameTv, new LinearLayout.LayoutParams(-1, -2));
                dlStateTv = new TextView(this);
                dlStateTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                dlStateTv.setTextColor(SOFT);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
                slp.topMargin = dp(2);
                meta.addView(dlStateTv, slp);
                dlProg = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
                dlProg.setIndeterminate(true);
                dlProg.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(ACCENT));
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(3));
                plp.topMargin = dp(4);
                meta.addView(dlProg, plp);
                dlCard.addView(meta, new LinearLayout.LayoutParams(0, -2, 1f));

                dlOpenBtn = new TextView(this);
                dlOpenBtn.setText("Open");
                dlOpenBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                dlOpenBtn.setTextColor(ACCENT);
                dlOpenBtn.setGravity(Gravity.CENTER);
                dlOpenBtn.setBackgroundColor(Color.TRANSPARENT);
                dlOpenBtn.setOnClickListener(v -> openDownload());
                tapFx(dlOpenBtn);
                dlCard.addView(dlOpenBtn, new LinearLayout.LayoutParams(dp(64), dp(36)));

                int cw = Math.min(dp(360), getResources().getDisplayMetrics().widthPixels - dp(24));
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(cw, dp(56), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                lp.topMargin = dp(72);
                decor.addView(dlCard, lp);
                dlCard.setTranslationY(-dp(140));
                dlCard.setAlpha(0f);
                dlCard.animate().translationY(0).alpha(1f).setDuration(260)
                        .setInterpolator(new DecelerateInterpolator()).start();
            }
            dlDone = done;
            dlOk = ok;
            dlNameTv.setText(dlFile);
            dlStateTv.setText(text);
            dlProg.setVisibility(done ? View.GONE : View.VISIBLE);
            dlOpenBtn.setVisibility(ok ? View.VISIBLE : View.GONE);
            dlIconV.invalidate();
            if (ok) {
                dlIconV.setScaleX(0.6f);
                dlIconV.setScaleY(0.6f);
                dlIconV.animate().scaleX(1f).scaleY(1f).setDuration(220)
                        .setInterpolator(new OvershootInterpolator()).start();
            }
            final LinearLayout cn = dlCard;
            dlCardHide = () -> cn.animate().translationY(-dp(140)).alpha(0f).setDuration(240).withEndAction(() -> {
                decor.removeView(cn);
                if (dlCard == cn) dlCard = null;
            }).start();
            cn.postDelayed(dlCardHide, done ? 1000 : 120000);
        });
    }

    void openDownload() {
        try {
            Intent i;
            if (dlUri != null) {
                i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(dlUri, (dlMime == null || dlMime.isEmpty()) ? "*/*" : dlMime);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } else {
                i = new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS);
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));
            } catch (Exception ignored) {
            }
        }
        if (dlCard != null && dlCardHide != null) {
            dlCard.removeCallbacks(dlCardHide);
            dlCard.postDelayed(dlCardHide, 600);
        }
    }

    void showBannerOld(final String text, final boolean done) {
        runOnUiThread(() -> {
            final android.view.ViewGroup decor = (android.view.ViewGroup) getWindow().getDecorView();
            if (dlBanner != null && dlHide != null) dlBanner.removeCallbacks(dlHide);
            if (dlBanner == null || dlBanner.getParent() == null) {
                dlBanner = new TextView(this);
                dlBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                dlBanner.setTextColor(Color.parseColor("#AEB6C2"));
                dlBanner.setGravity(Gravity.CENTER);
                dlBanner.setPadding(dp(18), 0, dp(18), 0);
                dlBanner.setBackground(round(BAR, 18, LINE));
                dlBanner.setElevation(dp(3));
                dlBanner.setCameraDistance(9000f);
FrameLayout.LayoutParams
                lp = new FrameLayout.LayoutParams(-2, dp(30), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                lp.topMargin = dp(34);
                decor.addView(dlBanner, lp);
                dlBanner.setText(text);
                dlBanner.setTranslationY(-dp(90));
                dlBanner.setAlpha(0f);
                dlBanner.animate().translationY(0).alpha(1f).setDuration(260)
                        .setInterpolator(new DecelerateInterpolator()).start();
            } else if (!text.contentEquals(dlBanner.getText())) {
                final TextView b = dlBanner;
                b.animate().cancel();
                b.setTranslationY(0);
                b.setAlpha(1f);
                b.animate().rotationX(90f).setDuration(130).withEndAction(() -> {
                    b.setText(text);
                    b.setRotationX(-90f);
                    b.animate().rotationX(0f).setDuration(130).start();
                }).start();
            }
            final TextView bn = dlBanner;
            dlHide = () -> bn.animate().translationY(-dp(90)).alpha(0f).setDuration(240).withEndAction(() -> {
                decor.removeView(bn);
                if (dlBanner == bn) dlBanner = null;
            }).start();
            bn.postDelayed(dlHide, done ? 3000 : 120000);
        });
    }

    void ensureDlReceiver() {
        if (dlRegistered) return;
        dlRegistered = true;
        android.content.BroadcastReceiver rc = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                long id = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                if (!dlIds.remove(id)) return;
                boolean ok = false;
                try {
                    android.database.Cursor cur = ((DownloadManager) getSystemService(DOWNLOAD_SERVICE))
                            .query(new DownloadManager.Query().setFilterById(id));
                    if (cur != null) {
                        if (cur.moveToFirst()) {
                            ok = cur.getInt(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                                    == DownloadManager.STATUS_SUCCESSFUL;
                        }
                        cur.close();
                    }
                } catch (Exception ignored) {
                }
                if (ok) {
                    try {
                        DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                        dlUri = dm.getUriForDownloadedFile(id);
                        String mt = dm.getMimeTypeForDownloadedFile(id);
                        if (mt != null) dlMime = mt;
                    } catch (Exception ignored) {
                    }
                }
                showBanner(ok ? "Downloaded" : "Download failed", true);
            }
        };
        android.content.IntentFilter f = new android.content.IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(rc, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(rc, f);
    }

    void startDownload(WebView w, String u, String ua, String cd, String mime) {
        try {
            if (u.startsWith("blob:") || u.startsWith("data:")) {
                Pane dpane = paneOf(w);
                dlFile = URLUtil.guessFileName(u, cd, mime);
                dlUri = null;
                dlMime = mime;
                showBanner("Downloading", false);
                saveBlob(dpane != null ? dpane : focused, u, cd, mime);
                return;
            }
            ensureDlReceiver();
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(u));
            String cookies = CookieManager.getInstance().getCookie(u);
            if (cookies != null) r.addRequestHeader("Cookie", cookies);
            r.addRequestHeader("User-Agent", ua);
            r.setMimeType(mime);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            String name = URLUtil.guessFileName(u, cd, mime);
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            long id = ((DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(r);
            dlIds.add(id);
            dlFile = name;
            dlUri = null;
            dlMime = mime;
            showBanner("Downloading", false);
        } catch (Exception e) {
            showBanner("Download failed", true);
        }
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
                Uri[] picked = null;
                if (res == RESULT_OK && data != null) {
                    if (data.getClipData() != null) {
                        int n = data.getClipData().getItemCount();
                        picked = new Uri[n];
                        for (int k = 0; k < n; k++) {
                            picked[k] = data.getClipData().getItemAt(k).getUri();
                        }
                    } else if (data.getData() != null) {
                        picked = new Uri[]{data.getData()};
                    }
                }
                fileCallback.onReceiveValue(picked);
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
        for (int wi = 0; wi < 4; wi++) {
            String wu = null;
            try { wu = webs[wi] != null ? webs[wi].getUrl() : null; } catch (Exception ignored) { }
            if (wu != null && wu.startsWith("http")) e.putString("url" + slotName(wi), wu);
        }
        for (int k = 0; k < 2; k++) {
            String su = null;
            try { su = stash[k] != null ? stash[k].getUrl() : null; } catch (Exception ignored) { }
            if (su != null && su.startsWith("http")) e.putString(k == 0 ? "urlC" : "urlD", su);
        }
        e.apply();
        CookieManager.getInstance().flush();
        if (fileCallback != null) trimLive(0);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) trimLive(0);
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
        for (WebView lw : live.values()) {
            if (lw != paneA.web && lw != paneB.web) {
                try { lw.destroy(); } catch (Exception ignored) { }
            }
        }
        super.onDestroy();
    }
}