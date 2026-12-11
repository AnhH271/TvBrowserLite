package com.tvlite.browser;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.URLUtil;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.Toast;

import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoRuntimeSettings;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission;
import org.mozilla.geckoview.GeckoSession.PromptDelegate;
import org.mozilla.geckoview.GeckoSessionSettings;
import org.mozilla.geckoview.GeckoView;
import org.mozilla.geckoview.ScreenLength;
import org.mozilla.geckoview.WebExtension;
import org.mozilla.geckoview.WebResponse;

import java.io.File;
import java.io.FileOutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private static final String TAG = "TVLite";
    private static final String DEFAULT_HOME = "https://www.google.com/";
    private static GeckoRuntime sRuntime;
    private static WebExtension sAutoFsExt;

    private GeckoView geckoView;
    private GeckoSession session;
    private CursorView cursor;
    private View menu;
    private EditText urlEdit;
    private ProgressBar progress;
    private Button btnDesktop, btnAutoFs, btnCursor;
    private SharedPreferences prefs;

    private String currentUrl = "";
    private boolean canGoBack, canGoForward, inFullscreen;
    private boolean backLongHandled, touchActive;
    private long lastBackPress, touchDownTime;
    private String pendingDownload;

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("tvlite", MODE_PRIVATE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        setContentView(R.layout.activity_main);
        geckoView = findViewById(R.id.gecko);
        cursor = findViewById(R.id.cursor);
        menu = findViewById(R.id.menu);
        urlEdit = findViewById(R.id.url);
        progress = findViewById(R.id.progress);
        enterImmersive();

        GeckoRuntime runtime = getRuntime(this);
        session = createSession(runtime);
        geckoView.setSession(session);
        geckoView.requestFocus();
        setupAutoFullscreen(runtime);
        setupMenu();
        cursor.setVisibility(cursorMode() ? View.VISIBLE : View.GONE);

        String start = urlFromIntent(getIntent());
        if (start == null) start = prefs.getString("last_url", null);
        if (start == null || start.isEmpty()) start = home();
        session.loadUri(start);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String url = urlFromIntent(intent);
        if (url != null) session.loadUri(url);
    }

    @Override
    protected void onResume() {
        super.onResume();
        enterImmersive();
        if (session != null) session.setActive(true);
    }

    @Override
    protected void onPause() {
        if (currentUrl != null && currentUrl.startsWith("http")) {
            prefs.edit().putString("last_url", currentUrl).apply();
        }
        if (session != null) session.setActive(false);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (isFinishing() && session != null) {
            geckoView.releaseSession();
            session.close();
        }
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) enterImmersive();
    }

    /** Hides the status bar and navigation bar: the page always fills the whole screen. */
    @SuppressWarnings("deprecation")
    private void enterImmersive() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN);
        }
    }

    // ---------------------------------------------------------------- engine

    private static GeckoRuntime getRuntime(Context ctx) {
        if (sRuntime == null) {
            GeckoRuntimeSettings.Builder b = new GeckoRuntimeSettings.Builder()
                    .aboutConfigEnabled(true)
                    .javaScriptEnabled(true)
                    .consoleOutput(false);
            String cfg = writeGeckoConfig(ctx);
            if (cfg != null) b.configFilePath(cfg);
            sRuntime = GeckoRuntime.create(ctx.getApplicationContext(), b.build());
        }
        return sRuntime;
    }

    /** Engine preferences: let videos autoplay and go fullscreen without extra clicks or warnings. */
    private static String writeGeckoConfig(Context ctx) {
        String yaml = "prefs:\n"
                + "  full-screen-api.allow-trusted-requests-only: false\n"
                + "  full-screen-api.warning.timeout: 0\n"
                + "  full-screen-api.transition-duration.enter: \"0 0\"\n"
                + "  full-screen-api.transition-duration.leave: \"0 0\"\n"
                + "  media.autoplay.default: 0\n"
                + "  media.autoplay.blocking_policy: 0\n"
                + "  media.eme.enabled: true\n";
        try {
            File f = new File(ctx.getFilesDir(), "geckoview-config.yaml");
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(yaml.getBytes(StandardCharsets.UTF_8));
            }
            return f.getAbsolutePath();
        } catch (Exception e) {
            Log.w(TAG, "config write failed", e);
            return null;
        }
    }

    private GeckoSession createSession(GeckoRuntime runtime) {
        boolean desktop = prefs.getBoolean("desktop", false);
        GeckoSessionSettings settings = new GeckoSessionSettings.Builder()
                .usePrivateMode(false)
                .allowJavascript(true)
                .userAgentMode(desktop ? GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                        : GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
                .viewportMode(desktop ? GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                        : GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
                .build();
        GeckoSession s = new GeckoSession(settings);
        s.setProgressDelegate(progressDelegate);
        s.setNavigationDelegate(navigationDelegate);
        s.setContentDelegate(contentDelegate);
        s.setPermissionDelegate(permissionDelegate);
        s.setPromptDelegate(promptDelegate);
        s.open(runtime);
        attachAutoFsDelegate(s);
        return s;
    }

    /** Recovers from an engine crash by starting a fresh session on the same page. */
    private void restartSession() {
        String url = currentUrl;
        try { geckoView.releaseSession(); } catch (Exception ignored) { }
        try { if (session.isOpen()) session.close(); } catch (Exception ignored) { }
        session = createSession(getRuntime(this));
        geckoView.setSession(session);
        session.loadUri(url == null || url.isEmpty() ? home() : url);
    }

    // ---------------------------------------------------------------- auto fullscreen

    private final WebExtension.MessageDelegate autoFsMessages = new WebExtension.MessageDelegate() {
        @Override
        public GeckoResult<Object> onMessage(String nativeApp, Object message, WebExtension.MessageSender sender) {
            return GeckoResult.fromValue((Object) Boolean.valueOf(prefs.getBoolean("auto_fs", true)));
        }
    };

    private void setupAutoFullscreen(GeckoRuntime runtime) {
        if (sAutoFsExt != null) return;
        runtime.getWebExtensionController()
                .ensureBuiltIn("resource://android/assets/autofs/", "autofs@tvlite.browser")
                .accept(ext -> {
                    sAutoFsExt = ext;
                    if (session != null) attachAutoFsDelegate(session);
                }, e -> Log.e(TAG, "auto-fullscreen extension failed", e));
    }

    private void attachAutoFsDelegate(GeckoSession s) {
        if (sAutoFsExt != null) {
            s.getWebExtensionController().setMessageDelegate(sAutoFsExt, autoFsMessages, "tvlite");
        }
    }

    // ---------------------------------------------------------------- delegates

    private final GeckoSession.ProgressDelegate progressDelegate = new GeckoSession.ProgressDelegate() {
        @Override
        public void onPageStart(GeckoSession s, String url) {
            currentUrl = url;
            progress.setProgress(5);
            progress.setVisibility(View.VISIBLE);
        }

        @Override
        public void onPageStop(GeckoSession s, boolean success) {
            progress.setVisibility(View.GONE);
        }

        @Override
        public void onProgressChange(GeckoSession s, int p) {
            progress.setProgress(p);
            if (p >= 100) progress.setVisibility(View.GONE);
        }
    };

    private final GeckoSession.NavigationDelegate navigationDelegate = new GeckoSession.NavigationDelegate() {
        @Override
        public void onCanGoBack(GeckoSession s, boolean v) { canGoBack = v; }

        @Override
        public void onCanGoForward(GeckoSession s, boolean v) { canGoForward = v; }

        // Both signatures are declared so this works across GeckoView versions
        // (single-page sites such as YouTube change the URL without a page load).
        public void onLocationChange(GeckoSession s, String url, List<ContentPermission> perms) {
            if (url != null) currentUrl = url;
        }

        public void onLocationChange(GeckoSession s, String url, List<ContentPermission> perms, Boolean hasUserGesture) {
            if (url != null) currentUrl = url;
        }

        @Override
        public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s, LoadRequest req) {
            String uri = req.uri;
            if (uri == null) return GeckoResult.fromValue(AllowOrDeny.ALLOW);
            if (!uri.startsWith("http") && !uri.startsWith("about:") && !uri.startsWith("data:")
                    && !uri.startsWith("blob:") && !uri.startsWith("file:") && !uri.startsWith("resource:")
                    && !uri.startsWith("moz-extension:") && !uri.startsWith("javascript:")) {
                openExternal(uri);
                return GeckoResult.fromValue(AllowOrDeny.DENY);
            }
            if (req.target == TARGET_WINDOW_NEW) {
                // Single-tab browser: open "new window" links in the same page.
                s.loadUri(uri);
                return GeckoResult.fromValue(AllowOrDeny.DENY);
            }
            return GeckoResult.fromValue(AllowOrDeny.ALLOW);
        }

        @Override
        public GeckoResult<GeckoSession> onNewSession(GeckoSession s, String uri) {
            s.loadUri(uri);
            return null;
        }
    };

    private final GeckoSession.ContentDelegate contentDelegate = new GeckoSession.ContentDelegate() {
        @Override
        public void onFullScreen(GeckoSession s, boolean fullScreen) {
            inFullscreen = fullScreen;
            if (fullScreen) hideMenu();
            cursor.setVisibility(!fullScreen && cursorMode() ? View.VISIBLE : View.GONE);
            enterImmersive();
            geckoView.requestFocus();
        }

        @Override
        public void onExternalResponse(GeckoSession s, WebResponse response) {
            String disp = response.headers.get("Content-Disposition");
            if (disp == null) disp = response.headers.get("content-disposition");
            String mime = response.headers.get("Content-Type");
            if (mime == null) mime = response.headers.get("content-type");
            download(response.uri, disp, mime);
            try { if (response.body != null) response.body.close(); } catch (Exception ignored) { }
        }

        @Override
        public void onCrash(GeckoSession s) { restartSession(); }

        @Override
        public void onKill(GeckoSession s) { restartSession(); }
    };

    private final GeckoSession.PermissionDelegate permissionDelegate = new GeckoSession.PermissionDelegate() {
        @Override
        public GeckoResult<Integer> onContentPermissionRequest(GeckoSession s, ContentPermission perm) {
            switch (perm.permission) {
                case PERMISSION_AUTOPLAY_AUDIBLE:
                case PERMISSION_AUTOPLAY_INAUDIBLE:
                case PERMISSION_MEDIA_KEY_SYSTEM_ACCESS:   // DRM video (Widevine)
                case PERMISSION_PERSISTENT_STORAGE:
                    return GeckoResult.fromValue(ContentPermission.VALUE_ALLOW);
                default:
                    return GeckoResult.fromValue(ContentPermission.VALUE_DENY);
            }
        }
    };

    // Dialogs from web pages: alert/confirm/prompt and <select> drop-downs.
    private final PromptDelegate promptDelegate = new PromptDelegate() {
        @Override
        public GeckoResult<PromptResponse> onAlertPrompt(GeckoSession s, AlertPrompt p) {
            GeckoResult<PromptResponse> r = new GeckoResult<>();
            new AlertDialog.Builder(MainActivity.this)
                    .setTitle(p.title)
                    .setMessage(p.message)
                    .setPositiveButton(android.R.string.ok, (d, w) -> r.complete(p.dismiss()))
                    .setOnCancelListener(d -> r.complete(p.dismiss()))
                    .show();
            return r;
        }

        @Override
        public GeckoResult<PromptResponse> onButtonPrompt(GeckoSession s, ButtonPrompt p) {
            GeckoResult<PromptResponse> r = new GeckoResult<>();
            new AlertDialog.Builder(MainActivity.this)
                    .setTitle(p.title)
                    .setMessage(p.message)
                    .setPositiveButton(android.R.string.ok, (d, w) -> r.complete(p.confirm(ButtonPrompt.Type.POSITIVE)))
                    .setNegativeButton(android.R.string.cancel, (d, w) -> r.complete(p.confirm(ButtonPrompt.Type.NEGATIVE)))
                    .setOnCancelListener(d -> r.complete(p.dismiss()))
                    .show();
            return r;
        }

        @Override
        public GeckoResult<PromptResponse> onTextPrompt(GeckoSession s, TextPrompt p) {
            GeckoResult<PromptResponse> r = new GeckoResult<>();
            EditText input = new EditText(MainActivity.this);
            input.setInputType(InputType.TYPE_CLASS_TEXT);
            if (p.defaultValue != null) input.setText(p.defaultValue);
            new AlertDialog.Builder(MainActivity.this)
                    .setTitle(p.title)
                    .setMessage(p.message)
                    .setView(input)
                    .setPositiveButton(android.R.string.ok, (d, w) -> r.complete(p.confirm(input.getText().toString())))
                    .setNegativeButton(android.R.string.cancel, (d, w) -> r.complete(p.dismiss()))
                    .setOnCancelListener(d -> r.complete(p.dismiss()))
                    .show();
            return r;
        }

        @Override
        public GeckoResult<PromptResponse> onChoicePrompt(GeckoSession s, ChoicePrompt p) {
            GeckoResult<PromptResponse> r = new GeckoResult<>();
            List<ChoicePrompt.Choice> list = new ArrayList<>();
            flatten(p.choices, list);
            String[] labels = new String[list.size()];
            for (int i = 0; i < labels.length; i++) labels[i] = list.get(i).label;
            AlertDialog.Builder b = new AlertDialog.Builder(MainActivity.this).setTitle(p.title);

            if (p.type == ChoicePrompt.Type.MULTIPLE) {
                boolean[] checked = new boolean[list.size()];
                for (int i = 0; i < checked.length; i++) checked[i] = list.get(i).selected;
                b.setMultiChoiceItems(labels, checked, (d, w, isChecked) -> checked[w] = isChecked)
                        .setPositiveButton(android.R.string.ok, (d, w) -> {
                            List<String> ids = new ArrayList<>();
                            for (int i = 0; i < checked.length; i++) if (checked[i]) ids.add(list.get(i).id);
                            r.complete(p.confirm(ids.toArray(new String[0])));
                        });
            } else {
                int sel = -1;
                for (int i = 0; i < list.size(); i++) if (list.get(i).selected) { sel = i; break; }
                b.setSingleChoiceItems(labels, sel, (d, w) -> {
                    d.dismiss();
                    r.complete(p.confirm(list.get(w)));
                });
            }
            b.setOnCancelListener(d -> r.complete(p.dismiss()));
            b.show();
            return r;
        }

        @Override
        public GeckoResult<PromptResponse> onPopupPrompt(GeckoSession s, PopupPrompt p) {
            return GeckoResult.fromValue(p.confirm(AllowOrDeny.ALLOW));
        }

        @Override
        public GeckoResult<PromptResponse> onBeforeUnloadPrompt(GeckoSession s, BeforeUnloadPrompt p) {
            return GeckoResult.fromValue(p.confirm(AllowOrDeny.ALLOW));
        }
    };

    private static void flatten(PromptDelegate.ChoicePrompt.Choice[] in, List<PromptDelegate.ChoicePrompt.Choice> out) {
        if (in == null) return;
        for (PromptDelegate.ChoicePrompt.Choice c : in) {
            if (c.items != null) flatten(c.items, out);
            else if (!c.separator && !c.disabled) out.add(c);
        }
    }

    // ---------------------------------------------------------------- remote control

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        int action = e.getAction();

        // Menu open: normal focus navigation; Back or Menu closes it.
        if (menu.getVisibility() == View.VISIBLE) {
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_MENU) {
                if (action == KeyEvent.ACTION_UP) hideMenu();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }

        if (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_SETTINGS) {
            if (action == KeyEvent.ACTION_UP) showMenu();
            return true;
        }

        // Back: short press = go back / leave fullscreen; hold = open the menu.
        if (code == KeyEvent.KEYCODE_BACK) {
            if (action == KeyEvent.ACTION_DOWN) {
                if (e.getRepeatCount() == 0) backLongHandled = false;
                else if (!backLongHandled && (e.isLongPress() || e.getRepeatCount() >= 3)) {
                    backLongHandled = true;
                    showMenu();
                }
            } else if (action == KeyEvent.ACTION_UP) {
                if (!backLongHandled && !e.isCanceled()) handleBack();
                backLongHandled = false;
            }
            return true;
        }

        // Video fullscreen: arrows go to the player (seek/volume), OK = play/pause.
        if (inFullscreen) {
            if (isOk(code)) {
                if (action == KeyEvent.ACTION_DOWN && e.getRepeatCount() > 0) return true;
                geckoView.dispatchKeyEvent(new KeyEvent(e.getDownTime(), e.getEventTime(), action,
                        KeyEvent.KEYCODE_SPACE, 0));
                return true;
            }
            return super.dispatchKeyEvent(e);
        }

        if (code == KeyEvent.KEYCODE_CHANNEL_UP || code == KeyEvent.KEYCODE_PAGE_UP) {
            if (action == KeyEvent.ACTION_DOWN) scrollBy(0, -geckoView.getHeight() * 0.8f);
            return true;
        }
        if (code == KeyEvent.KEYCODE_CHANNEL_DOWN || code == KeyEvent.KEYCODE_PAGE_DOWN) {
            if (action == KeyEvent.ACTION_DOWN) scrollBy(0, geckoView.getHeight() * 0.8f);
            return true;
        }

        if (cursorMode()) {
            if (isDirection(code)) {
                if (action == KeyEvent.ACTION_DOWN) moveCursor(code, e.getRepeatCount());
                return true;
            }
            if (isOk(code)) {
                if (action == KeyEvent.ACTION_DOWN) {
                    if (e.getRepeatCount() == 0) {
                        sendTouch(MotionEvent.ACTION_DOWN);
                    }
                } else if (action == KeyEvent.ACTION_UP) {
                    if (touchActive) sendTouch(MotionEvent.ACTION_UP);
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    private static boolean isOk(int code) {
        return code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A;
    }

    private static boolean isDirection(int code) {
        return code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    private void moveCursor(int code, int repeat) {
        float d = getResources().getDisplayMetrics().density;
        float step = 9 * d * Math.min(1f + repeat * 0.35f, 6f);   // speeds up while held
        float dx = 0, dy = 0;
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) dx = -step;
        else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) dx = step;
        else if (code == KeyEvent.KEYCODE_DPAD_UP) dy = -step;
        else dy = step;
        float[] over = cursor.moveBy(dx, dy);
        if (over[0] != 0 || over[1] != 0) scrollBy(over[0] * 2.5f, over[1] * 2.5f);   // edge = scroll
        if (touchActive) sendTouch(MotionEvent.ACTION_MOVE);   // drag while OK is held
        else sendHover();
    }

    private void scrollBy(float dx, float dy) {
        session.getPanZoomController().scrollBy(ScreenLength.fromPixels(dx), ScreenLength.fromPixels(dy));
    }

    private void sendTouch(int action) {
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) { touchDownTime = now; touchActive = true; }
        if (action == MotionEvent.ACTION_UP) touchActive = false;
        cursor.poke();
        MotionEvent ev = pointerEvent(touchDownTime, now, action, MotionEvent.TOOL_TYPE_FINGER,
                InputDevice.SOURCE_TOUCHSCREEN);
        geckoView.dispatchTouchEvent(ev);
        ev.recycle();
    }

    private void sendHover() {
        long now = SystemClock.uptimeMillis();
        MotionEvent ev = pointerEvent(now, now, MotionEvent.ACTION_HOVER_MOVE, MotionEvent.TOOL_TYPE_MOUSE,
                InputDevice.SOURCE_MOUSE);
        geckoView.dispatchGenericMotionEvent(ev);
        ev.recycle();
    }

    private MotionEvent pointerEvent(long down, long now, int action, int tool, int source) {
        MotionEvent.PointerProperties[] pp = { new MotionEvent.PointerProperties() };
        pp[0].id = 0;
        pp[0].toolType = tool;
        MotionEvent.PointerCoords[] pc = { new MotionEvent.PointerCoords() };
        pc[0].x = cursor.getCursorX() - geckoView.getLeft();
        pc[0].y = cursor.getCursorY() - geckoView.getTop();
        pc[0].pressure = 1f;
        pc[0].size = 1f;
        return MotionEvent.obtain(down, now, action, 1, pp, pc, 0, 0, 1f, 1f, 0, 0, source, 0);
    }

    private void handleBack() {
        if (inFullscreen) {
            session.exitFullScreen();
        } else if (canGoBack) {
            session.goBack();
        } else if (SystemClock.uptimeMillis() - lastBackPress < 2000) {
            finish();
        } else {
            lastBackPress = SystemClock.uptimeMillis();
            Toast.makeText(this, "Press Back again to exit · hold Back for the menu", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- menu

    private void setupMenu() {
        btnDesktop = findViewById(R.id.btnDesktop);
        btnAutoFs = findViewById(R.id.btnAutoFs);
        btnCursor = findViewById(R.id.btnCursor);
        refreshToggles();

        findViewById(R.id.btnBack).setOnClickListener(v -> { if (canGoBack) session.goBack(); hideMenu(); });
        findViewById(R.id.btnForward).setOnClickListener(v -> { if (canGoForward) session.goForward(); hideMenu(); });
        findViewById(R.id.btnReload).setOnClickListener(v -> { session.reload(); hideMenu(); });
        findViewById(R.id.btnHome).setOnClickListener(v -> { session.loadUri(home()); hideMenu(); });
        findViewById(R.id.btnGo).setOnClickListener(v -> go());
        urlEdit.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_GO || id == EditorInfo.IME_ACTION_DONE
                    || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_DOWN)) {
                go();
                return true;
            }
            return false;
        });

        btnDesktop.setOnClickListener(v -> {
            boolean d = !prefs.getBoolean("desktop", false);
            prefs.edit().putBoolean("desktop", d).apply();
            session.getSettings().setUserAgentMode(d ? GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                    : GeckoSessionSettings.USER_AGENT_MODE_MOBILE);
            session.getSettings().setViewportMode(d ? GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                    : GeckoSessionSettings.VIEWPORT_MODE_MOBILE);
            session.reload();
            refreshToggles();
        });
        btnAutoFs.setOnClickListener(v -> {
            prefs.edit().putBoolean("auto_fs", !prefs.getBoolean("auto_fs", true)).apply();
            refreshToggles();
        });
        btnCursor.setOnClickListener(v -> {
            prefs.edit().putBoolean("cursor", !cursorMode()).apply();
            cursor.setVisibility(cursorMode() ? View.VISIBLE : View.GONE);
            refreshToggles();
        });
        findViewById(R.id.btnSetHome).setOnClickListener(v -> {
            prefs.edit().putString("home", currentUrl).apply();
            Toast.makeText(this, "Home page set", Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.btnExit).setOnClickListener(v -> finish());
    }

    private void refreshToggles() {
        btnDesktop.setText("Desktop site: " + (prefs.getBoolean("desktop", false) ? "ON" : "OFF"));
        btnAutoFs.setText("Auto fullscreen video: " + (prefs.getBoolean("auto_fs", true) ? "ON" : "OFF"));
        btnCursor.setText("Mouse cursor: " + (cursorMode() ? "ON" : "OFF"));
    }

    private void showMenu() {
        if (touchActive) sendTouch(MotionEvent.ACTION_CANCEL);
        urlEdit.setText(currentUrl);
        menu.setVisibility(View.VISIBLE);
        urlEdit.requestFocus();
    }

    private void hideMenu() {
        if (menu.getVisibility() != View.VISIBLE) return;
        menu.setVisibility(View.GONE);
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(urlEdit.getWindowToken(), 0);
        geckoView.requestFocus();
        enterImmersive();
    }

    private void go() {
        String text = urlEdit.getText().toString().trim();
        if (!text.isEmpty()) session.loadUri(toUrl(text));
        hideMenu();
    }

    // ---------------------------------------------------------------- helpers

    private boolean cursorMode() { return prefs.getBoolean("cursor", true); }

    private String home() { return prefs.getString("home", DEFAULT_HOME); }

    private static String toUrl(String text) {
        if (text.matches("^[a-zA-Z][a-zA-Z0-9+.-]*:.*")) return text;           // has a scheme
        if (!text.contains(" ") && (text.contains(".") || text.startsWith("localhost"))) return "https://" + text;
        try {
            return "https://www.google.com/search?q=" + URLEncoder.encode(text, "UTF-8");
        } catch (Exception e) {
            return "https://www.google.com/search?q=" + text;
        }
    }

    private String urlFromIntent(Intent i) {
        if (i == null) return null;
        if (Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) return i.getDataString();
        if (Intent.ACTION_WEB_SEARCH.equals(i.getAction())) {
            String q = i.getStringExtra("query");
            if (q != null) return toUrl(q);
        }
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            String t = i.getStringExtra(Intent.EXTRA_TEXT);
            if (t != null) return toUrl(t.trim());
        }
        return null;
    }

    private void openExternal(String uri) {
        try {
            Intent intent = uri.startsWith("intent:")
                    ? Intent.parseUri(uri, Intent.URI_INTENT_SCHEME)
                    : new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            intent.setComponent(null);
            intent.setSelector(null);
            try {
                startActivity(intent);
            } catch (ActivityNotFoundException e) {
                String fallback = intent.getStringExtra("browser_fallback_url");
                if (fallback != null) session.loadUri(fallback);
            }
        } catch (Exception e) {
            Log.w(TAG, "cannot open " + uri, e);
        }
    }

    private void download(String url, String disposition, String mime) {
        if (url == null || !url.startsWith("http")) {
            Toast.makeText(this, "This download type is not supported", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingDownload = url;
            requestPermissions(new String[] { Manifest.permission.WRITE_EXTERNAL_STORAGE }, 1);
            return;
        }
        try {
            String name = URLUtil.guessFileName(url, disposition, mime);
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url))
                    .setTitle(name)
                    .setMimeType(mime)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            dm.enqueue(req);
            Toast.makeText(this, "Downloading " + name, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Download failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (pendingDownload != null && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            download(pendingDownload, null, null);
        }
        pendingDownload = null;
    }
}
