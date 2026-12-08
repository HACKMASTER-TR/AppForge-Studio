package com.appforge.htmlstub;

import android.app.Activity;
import android.os.Bundle;
import android.net.Uri;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import org.json.JSONObject;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/** Fixed HTML/HTTPS shell with a scoped document message channel. No device toolchain required at runtime. */
public final class TinyHtmlActivity extends Activity {
    private WebView web;
    private AppForgeDocuments documents;
    private JSONObject config;
    private AppForgeConnectivity connectivity;
    private AppForgeLocation location;
    private AppForgeBilling billing;
    private String billingSnapshot="{\"state\":\"DISABLED\"}";
    private AppForgeAwake awake;
    private AppForgeWebPermissions webPermissions;
    private AppForgeNfc nfc;
    private AppForgeQrScanner scanner;
    private boolean scannerPermissionRequested;
    private String pendingDeepLink;
    private String pickerOrigin;
    private boolean multipleFiles;
    private boolean foreground;
    private boolean notificationPermissionRequested;
    private final java.util.function.Consumer<String> mediaObserver = value -> {
        if (foreground && web != null && documents != null && documents.allowsNativeEvent())
            web.evaluateJavascript("window.dispatchEvent(new CustomEvent('appforge-media',{detail:"+value+"}));", ignored -> {});
    };
    private android.view.View splash;
    private final AppForgeSelection<Uri> selection = new AppForgeSelection<>();
    private static final int PICK_FILES = 7201;
    // Only the two fixed, separately installed diagnostic packages may expose
    // this trace. Ordinary exported projects retain their existing behavior.
    private boolean r541Probe, r541Reported;
    private final StringBuilder r541Trace = new StringBuilder();
    private java.io.File r541TraceFile() { return new java.io.File(getCacheDir(),"r541-probe-trace.txt"); }
    private String r541Previous() {
        java.io.File file=r541TraceFile();
        if (!file.isFile() || file.length()>16384) return "NO_PREVIOUS_TRACE";
        try (InputStream in=new java.io.FileInputStream(file)) {
            byte[] data=new byte[16384]; int used=0,n;
            while (used<data.length && (n=in.read(data,used,data.length-used))>0) used+=n;
            return new String(data,0,used,StandardCharsets.UTF_8);
        } catch (Exception error) { return "TRACE_READ_ERROR="+error.getClass().getSimpleName(); }
    }
    private void r541Event(String value) {
        if (!r541Probe || r541Trace.length()>=8000) return;
        r541Trace.append(value).append('\n');
        // A fixed diagnostic only; synchronously persist before each suspected
        // blocking call so a force-stop/relaunch can recover the last checkpoint.
        try (java.io.FileOutputStream out=new java.io.FileOutputStream(r541TraceFile())) {
            out.write(r541Trace.toString().getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (Exception ignored) { }
    }
    // APPFORGE_SAFE_AREA_V186: Android 15+ enforces edge-to-edge.
    // Fit the actual WebView viewport, not just its CSS or background.
    private void attachWebContent(boolean fullscreen, int background) {
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(background);
        root.addView(web, new android.widget.FrameLayout.LayoutParams(-1,-1));
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            root.setOnApplyWindowInsetsListener((view,insets) -> {
                int types=android.view.WindowInsets.Type.displayCutout();
                if (!fullscreen) types |= android.view.WindowInsets.Type.systemBars();
                if (!fullscreen) types |= android.view.WindowInsets.Type.mandatorySystemGestures();
                // Keep normal-mode bounds stable when system bars are transiently
                // hidden. IME must be queried separately using visible insets.
                android.graphics.Insets bars=insets.getInsetsIgnoringVisibility(types);
                android.graphics.Insets ime=insets.getInsets(android.view.WindowInsets.Type.ime());
                int left=Math.max(bars.left,ime.left), top=Math.max(bars.top,ime.top);
                int right=Math.max(bars.right,ime.right), bottom=Math.max(bars.bottom,ime.bottom);
                view.setPadding(left,top,right,bottom);
                r541Event("SAFE_AREA="+left+","+top+","+right+","+bottom);
                return insets;
            });
        }
        setContentView(root);
        root.postDelayed(root::requestApplyInsets,0);
    }

    private void r541Minimal() {
        r541Event("TEST=MINIMAL");
        try {
            r541Event("MINIMAL_WEBVIEW_CONSTRUCTOR=BEGIN");
            web=new WebView(this);
            r541Event("MINIMAL_WEBVIEW_CONSTRUCTOR=PASS");
            web.setBackgroundColor(0xffffffff);
            web.getSettings().setJavaScriptEnabled(true);
            web.getSettings().setAllowFileAccess(false);
            web.getSettings().setAllowContentAccess(false);
            web.getSettings().setAllowFileAccessFromFileURLs(false);
            web.getSettings().setAllowUniversalAccessFromFileURLs(false);
            web.setWebViewClient(new WebViewClient(){
                @Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap icon){r541Event("MINIMAL_PAGE_STARTED");}
                @Override public void onPageFinished(WebView v,String url){r541Event("MINIMAL_PAGE_FINISHED");}
                public void onPageCommitVisible(WebView v,String url){r541Event("MINIMAL_COMMIT_VISIBLE");}
                @SuppressWarnings("deprecation") public void onReceivedError(WebView v,int code,String description,String url){r541Event("MINIMAL_ERROR="+code);}
            });
            r541Event("MINIMAL_SET_CONTENT=BEGIN");
            attachWebContent(false,0xffffffff);
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController controller=getWindow().getInsetsController();
                if (controller!=null) controller.show(android.view.WindowInsets.Type.systemBars());
            }
            r541Event("MINIMAL_SET_CONTENT=PASS");
            getWindow().getDecorView().postDelayed(this::r541Inspect,8000);
            r541Event("MINIMAL_LOAD_DATA=BEGIN");
            web.loadDataWithBaseURL(null,"<!doctype html><html><body style='background:white;color:black'><main style='min-height:90vh;display:flex;align-items:center;justify-content:center'><p>APPFORGE_R539_HTML_42</p></main></body></html>","text/html","UTF-8",null);
            r541Event("MINIMAL_LOAD_DATA=RETURNED");
        } catch (RuntimeException | LinkageError error) {
            r541Event("MINIMAL_EXCEPTION="+error.getClass().getSimpleName());
            r541Show("MINIMAL_FAILED");
        }
    }
    private void r541Show(String dom) {
        if (!r541Probe || r541Reported) return;
        r541Reported = true;
        r541Event("DOM_RESULT="+dom);
        dismissSplash();
        String report = "R541_HTML_RUNTIME_DIAGNOSTIC_V1\nPACKAGE=" + getPackageName()
            + "\n" + r541Trace + "WEB_URL=" + (web == null ? "NOT_CREATED" : web.getUrl()) + "\nDOM=" + dom
            + "\nRUNTIME_VISUAL=NOT_VERIFIED\nACTIVATION=NO";
        new android.app.AlertDialog.Builder(this).setTitle("R541 WebView teşhisi").setMessage(report)
            .setPositiveButton("Kapat", (dialog, which) -> {}).show();
    }
    private void r541Inspect() {
        if (!r541Probe) return;
        if (web == null) { r541Show("WEBVIEW_NOT_CREATED"); return; }
        // Native decor, not the WebView, owns the diagnostic timeout.
        getWindow().getDecorView().postDelayed(() -> r541Show("CALLBACK_TIMEOUT"), 3000);
        try {
            web.evaluateJavascript("(function(){var b=document.body,p=document.querySelector('p');return JSON.stringify({ready:document.readyState,title:document.title,marker:!!b&&b.textContent.indexOf('APPFORGE_R539_HTML_42')>=0,bodyColor:b?getComputedStyle(b).color:null,bodyBg:b?getComputedStyle(b).backgroundColor:null,pWidth:p?p.getBoundingClientRect().width:0,pHeight:p?p.getBoundingClientRect().height:0,viewport:[innerWidth,innerHeight]})})()", value -> r541Show(value == null ? "NULL" : value));
        } catch (RuntimeException error) { r541Show("EVAL_"+error.getClass().getSimpleName()); }
    }

    private void dismissSplash() {
        if (splash != null) {
            ((android.view.ViewGroup)splash.getParent()).removeView(splash);
            splash = null;
        }
    }

    private String nativeAction(JSONObject message) throws Exception {
        if (config == null || !config.optBoolean("nativeBridge", false)) throw new SecurityException("Native bridge disabled");
        org.json.JSONArray args = message.optJSONArray("args");
        String method = message.getString("method");
        if (method.startsWith("billing") && config.optBoolean("billingEnabled", false)) {
            if (billing == null) throw new IllegalStateException("Billing unavailable");
            boolean available = connectivity != null && connectivity.online();
            if (!available) billing.network(false);
            if ("billingState".equals(method)) return billingSnapshot;
            if (!available) throw new IllegalStateException("İnternet yok. Play Billing pasif; bağlantı açıldığında yeniden bağlanır.");
            switch (method) {
                case "billingProducts": return billing.query();
                case "billingRestore": return billing.refresh();
                case "billingPurchase": return billing.purchase(args == null ? "" : args.optString(0, ""), args == null ? "" : args.optString(1, ""));
                default: throw new SecurityException("Unknown Billing action");
            }
        }
        if ("getLocation".equals(method) && config.optBoolean("location", false) && "LOCAL".equals(config.optString("mode"))) {
            if (location == null) throw new IllegalStateException("Location unavailable");
            return location.request(args == null ? "" : args.optString(0, ""));
        }
        if (method.startsWith("media") && config.optBoolean("mediaPlayerBridge", false)) {
            String command;
            switch (method) {
                case "mediaPlay": command = "play"; break;
                case "mediaPause": command = "pause"; break;
                case "mediaResume": command = "resume"; break;
                case "mediaStop": command = "stop"; break;
                case "mediaState": command = "state"; break;
                default: throw new SecurityException("Unknown media action");
            }
            if ("play".equals(command) && android.os.Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                if (notificationPermissionRequested) throw new SecurityException("Media notification consent denied; enable in Android settings");
                notificationPermissionRequested = true;
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 7202);
                return "PERMISSION_REQUESTED";
            }
            return AppForgeMediaService.send(this, command, args == null ? "" : args.optString(0, ""), args == null ? "" : args.optString(1, ""));
        }
        if ("copy".equals(method) && config.optBoolean("clipboardBridge", false)) {
            String text = args == null ? "" : args.optString(0, "");
            if (text.length() > 65536) throw new IllegalArgumentException("Clipboard text too large");
            android.content.ClipboardManager clipboard = (android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            if (clipboard == null) throw new IllegalStateException("Clipboard unavailable");
            // Write only: never expose the user's existing clipboard to JavaScript.
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("AppForge", text));
            return "OK";
        }
        if ("vibrate".equals(method) && config.optBoolean("vibrationBridge", false)) {
            int ms = args == null ? 100 : args.optInt(0, 100);
            if (ms < 1 || ms > 1000) throw new IllegalArgumentException("Vibration must be 1–1000 ms");
            android.os.Vibrator vibrator = (android.os.Vibrator)getSystemService(VIBRATOR_SERVICE);
            if (vibrator == null || !vibrator.hasVibrator()) throw new IllegalStateException("Vibrator unavailable");
            vibrator.vibrate(android.os.VibrationEffect.createOneShot(ms, android.os.VibrationEffect.DEFAULT_AMPLITUDE));
            return "OK";
        }
        if ("notify".equals(method) && config.optBoolean("notifications", false)) {
            if (args == null) throw new IllegalArgumentException("Notification text required");
            String title = args.optString(0, ""), text = args.optString(1, "");
            if (title.isEmpty() || title.length() > 100 || text.length() > 2000)
                throw new IllegalArgumentException("Notification text exceeds limit");
            if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED) {
                if (!notificationPermissionRequested) {
                    notificationPermissionRequested = true;
                    requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 7202);
                    return "PERMISSION_REQUESTED"; // No notification was sent. Retry only after the user's permission decision.
                }
                throw new SecurityException("Notification permission denied; enable in Android settings");
            }
            android.app.NotificationManager manager = (android.app.NotificationManager)getSystemService(NOTIFICATION_SERVICE);
            if (manager == null || !manager.areNotificationsEnabled()) throw new SecurityException("Notifications disabled");
            String channel = "appforge.local.v2";
            manager.createNotificationChannel(new android.app.NotificationChannel(channel, "Local notifications", android.app.NotificationManager.IMPORTANCE_DEFAULT));
            android.app.NotificationChannel existing = manager.getNotificationChannel(channel);
            if (existing == null || existing.getImportance() == android.app.NotificationManager.IMPORTANCE_NONE)
                throw new SecurityException("Notification channel disabled");
            // Plain text, one replaceable local notification; no intents, remote payloads, alarms or background scheduler.
            manager.notify(1, new android.app.Notification.Builder(this, channel)
                .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).setContentText(text)
                .setStyle(new android.app.Notification.BigTextStyle().bigText(text)).setAutoCancel(true).build());
            return "SENT";
        }
        if ("scanCode".equals(method) && config.optBoolean("qrScanner", false)) {
            if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                if (scannerPermissionRequested) throw new SecurityException("Camera permission denied; enable in Android settings");
                scannerPermissionRequested = true;
                requestPermissions(new String[]{android.Manifest.permission.CAMERA}, 7204);
                return "PERMISSION_REQUESTED";
            }
            if (scanner == null) throw new IllegalStateException("Scanner unavailable");
            return scanner.start();
        }
        if ("scanNfc".equals(method) && config.optBoolean("nfc", false)) {
            if (nfc == null) throw new IllegalStateException("NFC unavailable");
            return nfc.start();
        }
        if ("networkState".equals(method) && config.optBoolean("networkState", false)) {
            if (connectivity == null) throw new IllegalStateException("Connectivity service unavailable");
            return connectivity.online() ? "ONLINE" : "OFFLINE";
        }
        throw new SecurityException("Native action disabled or unsupported");
    }

    private void configureWindow() {
        String orientation = config.optString("orientation", "unspecified");
        setRequestedOrientation("portrait".equals(orientation) ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT :
            "landscape".equals(orientation) ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE :
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        if (!config.optBoolean("fullscreen", false)) {
            getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController controller=getWindow().getInsetsController();
                if (controller!=null) controller.show(android.view.WindowInsets.Type.systemBars());
            } else getWindow().getDecorView().setSystemUiVisibility(0);
        }
        if (config.optBoolean("fullscreen", false)) {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController controller = getWindow().getInsetsController();
                if (controller != null) {
                    controller.hide(android.view.WindowInsets.Type.systemBars());
                    controller.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                }
            } else getWindow().getDecorView().setSystemUiVisibility(
                android.view.View.SYSTEM_UI_FLAG_FULLSCREEN | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
        if (config.optBoolean("splashEnabled", false)) {
            android.widget.TextView label = new android.widget.TextView(this);
            label.setText(config.optString("splashText", "").isEmpty() ? config.optString("appName", "") : config.optString("splashText"));
            label.setGravity(android.view.Gravity.CENTER);
            label.setTextColor(android.graphics.Color.WHITE);
            label.setBackgroundColor(android.graphics.Color.parseColor(config.optString("backgroundColor", "#07101F")));
            splash = label;
            addContentView(label, new android.view.ViewGroup.LayoutParams(-1, -1));
            label.postDelayed(this::dismissSplash, 5000);
        }
    }
    public final class LocalDocuments {
        @android.webkit.JavascriptInterface public void send(String token, String raw) {
            AppForgeDocuments current=documents;
            if(current==null || raw==null || raw.length()>34000 || !current.matchesCompatToken(token))return;
            runOnUiThread(()->{if(current==documents)current.receiveLocal(token,raw);});
        }
    }

    /** Cleartext is limited to the explicitly selected HTTP host. */
    private boolean isAllowedWebNavigation(String address) {
        try {
            java.net.URI target=new java.net.URI(address);
            if(target.getHost()==null || target.getUserInfo()!=null || !(target.getPort()==-1 || target.getPort()>0 && target.getPort()<=65535))return false;
            if("https".equalsIgnoreCase(target.getScheme()))return true;
            if(!"http".equalsIgnoreCase(target.getScheme()) || config==null || !"URL".equals(config.optString("mode")))return false;
            java.net.URI selected=new java.net.URI(config.optString("url"));
            return "http".equalsIgnoreCase(selected.getScheme()) && selected.getHost()!=null && selected.getHost().equalsIgnoreCase(target.getHost());
        } catch(Exception invalid) { return false; }
    }

    private static final String LAN_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK";
    private static final int LAN_REQUEST = 7391;
    private boolean lanAttempted, lanBlocked, lanRequestInFlight;
    private android.widget.Button lanRetryButton;
    private boolean lanRequired() {
        return android.os.Build.VERSION.SDK_INT >= 37 && getApplicationInfo().targetSdkVersion >= 37 &&
            config != null && config.optBoolean("localNetworkRequired", false);
    }
    private boolean lanGranted() {
        return !lanRequired() || checkSelfPermission(LAN_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
    private void startAfterLanPermission(boolean userRetry) {
        if (lanGranted()) {
            lanBlocked = false;
            if (lanRetryButton != null) lanRetryButton.setVisibility(android.view.View.GONE);
            loadProjectPage();
            return;
        }
        lanBlocked = true;
        if (lanRequestInFlight) return;
        if (!lanAttempted || userRetry) {
            lanAttempted = true;
            lanRequestInFlight = true;
            requestPermissions(new String[]{LAN_PERMISSION}, LAN_REQUEST);
        } else showLanDenied();
    }
    private void showLanDenied() {
        web.stopLoading();
        web.loadDataWithBaseURL(null, "<html><body>Yerel ağ izni verilmedi. Sayfa yüklenmedi. Yeniden denemek için uygulamadaki düğmeyi veya Android Ayarlar izinlerini kullanın.</body></html>", "text/html", "UTF-8", null);
        if (lanRetryButton == null) {
            lanRetryButton = new android.widget.Button(this);
            lanRetryButton.setText("Yerel ağ iznini yeniden dene");
            lanRetryButton.setOnClickListener(view -> startAfterLanPermission(true));
            addContentView(lanRetryButton, new android.widget.FrameLayout.LayoutParams(-1, -2, android.view.Gravity.BOTTOM));
        }
        lanRetryButton.setVisibility(android.view.View.VISIBLE);
        new android.app.AlertDialog.Builder(this).setTitle("Yerel ağ izni gerekli")
            .setMessage("Android 17 yerel ağ izni olmadan bu içerik yüklenmez. İzin Android Ayarlar'dan da değiştirilebilir.")
            .setPositiveButton("Yeniden dene", (dialog, which) -> startAfterLanPermission(true))
            .setNegativeButton("Vazgeç", (dialog, which) -> {}).show();
    }
    private void resumeLanPermission() {
        if (web == null || config == null) return;
        if (lanBlocked && lanGranted()) startAfterLanPermission(false);
        else if (!lanBlocked && !lanGranted()) {
            lanBlocked = true;
            showLanDenied();
        }
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        r541Probe = "com.appforge.r541.htmlprobe187file".equals(getPackageName())
            || "com.appforge.r541.htmlprobe187https".equals(getPackageName());
        if (r541Probe) {
            // Native first frame and explicit gate BEFORE any WebView construction.
            android.widget.TextView nativeScreen = new android.widget.TextView(this);
            nativeScreen.setBackgroundColor(0xffffffff);
            nativeScreen.setTextColor(0xff000000);
            nativeScreen.setGravity(android.view.Gravity.CENTER);
            nativeScreen.setText("R541 NATIVE START PASS\n"+getPackageName()+"\nWebView henüz oluşturulmadı.");
            setContentView(nativeScreen);
            final String previous=r541Previous();
            new android.app.AlertDialog.Builder(this).setTitle("R541 NATIVE START PASS")
                .setMessage(getPackageName()+"\nÖnceki deneme:\n"+previous)
                .setNegativeButton("Basit WebView", (dialog, which) -> {
                    r541Event("ACTIVITY=CREATED");
                    r541Event("NATIVE_CONTENT=SET");
                    r541Minimal();
                })
                .setPositiveButton("WebView'i başlat", (dialog, which) -> {
                    r541Event("ACTIVITY=CREATED");
                    r541Event("NATIVE_CONTENT=SET");
                    r541Event("TEST=FULL");
                    r541Event("WEBVIEW_START_REQUESTED");
                    try {
                        initializeHtml(state);
                        if (foreground && documents != null) documents.resume();
                        if (foreground && connectivity != null) connectivity.start();
                    } catch (RuntimeException | LinkageError error) {
                        r541Event("WEBVIEW_INIT_ERROR="+error.getClass().getSimpleName());
                        r541Show("INIT_FAILED");
                    }
                }).show();
            return;
        }
        initializeHtml(state);
    }

    private void initializeHtml(Bundle state) {
        lanAttempted = state != null && state.getBoolean("appforge.lanAttempted", false);
        scannerPermissionRequested = state != null && state.getBoolean("appforge.scannerPermissionRequested", false);
        notificationPermissionRequested = state != null && state.getBoolean("appforge.notificationPermissionRequested", false);
        multipleFiles = state != null && state.getBoolean("appforge.multipleFiles", false);
        selection.restoreOutstanding(state != null && state.getBoolean("appforge.pickerOutstanding", false));
        r541Event("WEBVIEW_CONSTRUCTOR=BEGIN");
        web = new WebView(this);
        r541Event("WEBVIEW_CONSTRUCTOR=PASS");
        // The system WebView already runs CSS and JavaScript; no Node/runtime download.
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.getSettings().setJavaScriptCanOpenWindowsAutomatically(false);
        web.getSettings().setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.getSettings().setAllowFileAccessFromFileURLs(false);
        web.getSettings().setAllowUniversalAccessFromFileURLs(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if(request!=null && "http".equalsIgnoreCase(request.getUrl().getScheme()) && !isAllowedWebNavigation(request.getUrl().toString()))
                    return new android.webkit.WebResourceResponse("text/plain","UTF-8",403,"HTTP host blocked",java.util.Collections.emptyMap(),new java.io.ByteArrayInputStream(new byte[0]));
                // HTTPS local pages use the origin-bound message port installed at pageFinished.
                // Do not inject an old navigation token before pageStarted resets it.
                return new AppForgeLocalAssets(getAssets(), localHttpsAssets() || documents == null ? null : documents.bootstrap()).intercept(request);
            }
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
                r541Event("PAGE_STARTED="+url);
                selection.cancel();
                if (webPermissions != null) webPermissions.cancel();
                if (location != null) location.cancel();
                if (nfc != null) nfc.close();
                if (scanner != null) scanner.close();
                if (documents != null) documents.pageStarted();
            }
            // Main-frame errors are forwarded to this compatibility callback by
            // WebViewClient on API 23+, unless its modern overload is overridden.
            @SuppressWarnings("deprecation") public void onReceivedError(WebView view,int code,String description,String url) {
                r541Event("PAGE_ERROR="+code);
            }
            public void onPageCommitVisible(WebView view,String url) {
                r541Event("PAGE_COMMIT_VISIBLE="+url);
            }
            @Override public void onPageFinished(WebView view, String url) {
                r541Event("PAGE_FINISHED="+url);
                if (documents != null) documents.pageFinished(url);
                dismissSplash();
                deliverDeepLink();
            }
            @SuppressWarnings("deprecation") @Override public boolean shouldOverrideUrlLoading(WebView view,String url) {
                return !(isAllowedWebNavigation(url) || AppForgeDocuments.legacyLocalPage(url));
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme();
                return !(isAllowedWebNavigation(uri.toString()) || AppForgeDocuments.legacyLocalPage(uri.toString()));
            }
        });
        web.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override public void onPermissionRequest(android.webkit.PermissionRequest request) {
                runOnUiThread(()->{if(webPermissions!=null)webPermissions.media(request);else if(request!=null)request.deny();});
            }
            @Override public void onPermissionRequestCanceled(android.webkit.PermissionRequest request) {
                runOnUiThread(()->{if(webPermissions!=null)webPermissions.canceled(request);});
            }
            @Override public void onGeolocationPermissionsShowPrompt(String origin,android.webkit.GeolocationPermissions.Callback callback) {
                if(webPermissions!=null)webPermissions.location(origin,callback);else if(callback!=null)callback.invoke(origin,false,false);
            }
            @Override public void onGeolocationPermissionsHidePrompt() {if(webPermissions!=null)webPermissions.cancel();}

            @Override public boolean onShowFileChooser(WebView view, android.webkit.ValueCallback<Uri[]> callback,
                    FileChooserParams params) {
                if (config == null || !config.optBoolean("fileUpload", false) || !foreground ||
                    documents == null || !documents.allowsPicker(pickerOrigin)) {
                    callback.onReceiveValue(null); return true;
                }
                // SAF provides temporary read grants; never request broad storage permission or persist grants.
                // Camera capture is deliberately not offered by this shell.
                if (!selection.begin(values -> callback.onReceiveValue(values == null ? null : values.toArray(new Uri[0])))) {
                    callback.onReceiveValue(null); return true;
                }
                multipleFiles = params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE;
                try {
                    android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("*/*")
                        .putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, multipleFiles)
                        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    String[] types = AppForgeSelection.mimeTypes(params.getAcceptTypes());
                    if (types.length > 0) intent.putExtra(android.content.Intent.EXTRA_MIME_TYPES, types);
                    startActivityForResult(intent, PICK_FILES);
                } catch (RuntimeException error) { selection.finish(null); }
                return true;
            }
        });
        try {
            config = new JSONObject(new String(readAsset("appforge-html-config.json"), StandardCharsets.UTF_8));
            r541Event("SET_CONTENT=BEGIN");
            attachWebContent(config.optBoolean("fullscreen",false),android.graphics.Color.parseColor(config.optString("backgroundColor","#07101F")));
            r541Event("SET_CONTENT=PASS");
            if (r541Probe) getWindow().getDecorView().postDelayed(this::r541Inspect, 8000);
            r541Event("CONFIG=READ");
            if (r541Probe) {
                r541Event("MODE="+config.optString("mode"));
                r541Event("ROUTE="+(localHttpsAssets()?"HTTPS_ASSET":"FILE_ASSET"));
                try (InputStream probe=getAssets().open("site/index.html")) {
                    r541Event("ASSET_OPEN="+(probe.read()>=0?"PASS":"EMPTY"));
                } catch (Exception error) { r541Event("ASSET_OPEN="+error.getClass().getSimpleName()); }
            }
            if (state == null) acceptDeepLink(getIntent());
            else pendingDeepLink = config.optBoolean("deepLinkEnabled", false) ? AppForgeDeepLink.accept(
                state.getString("appforge.pendingDeepLink"), config.optString("deepLinkScheme"),
                config.optString("deepLinkHost"), config.optString("deepLinkPathPrefix")) : null;
            r541Event("CONFIGURE_WINDOW=BEGIN");
            configureWindow();
            r541Event("CONFIGURE_WINDOW=PASS");
            if (config.optBoolean("wakeLock", false)) awake = new AppForgeAwake(this);
            web.getSettings().setMixedContentMode(config.optBoolean("webMixedContentAllowed", false) ?
                android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE : android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            web.getSettings().setJavaScriptEnabled(config.optBoolean("webJavaScriptEnabled", true));
            web.getSettings().setDomStorageEnabled(config.optBoolean("webDomStorageEnabled", true));
            web.getSettings().setBuiltInZoomControls(config.optBoolean("webZoomEnabled", true));
            web.getSettings().setDisplayZoomControls(false);
            web.getSettings().setSupportZoom(config.optBoolean("webZoomEnabled", true));
            web.getSettings().setUseWideViewPort(config.optBoolean("webWideViewPortEnabled", true));
            web.getSettings().setLoadWithOverviewMode(config.optBoolean("webOverviewModeEnabled", true));
            web.getSettings().setMediaPlaybackRequiresUserGesture(!config.optBoolean("webMediaAutoplayEnabled", true));
            web.getSettings().setCacheMode(config.optBoolean("offlineCache", true) ?
                android.webkit.WebSettings.LOAD_DEFAULT : android.webkit.WebSettings.LOAD_NO_CACHE);
            web.setBackgroundColor(android.graphics.Color.parseColor(config.optString("backgroundColor", "#07101F")));
            getWindow().setStatusBarColor(android.graphics.Color.parseColor(config.optString("statusBarColor", "#07101F")));
            getWindow().setNavigationBarColor(android.graphics.Color.parseColor(config.optString("navigationBarColor", "#07101F")));
            String localOrigin = localHttpsAssets() ? AppForgeLocalAssets.ORIGIN : "legacy-file";
            pickerOrigin = "LOCAL".equals(config.optString("mode")) ? localOrigin :
                AppForgeDocuments.httpsOrigin(config.optString("url"));
            String origin = "LOCAL".equals(config.optString("mode")) ? localOrigin
                : config.optBoolean("nativeBridgeAllowRemote", false) ? AppForgeDocuments.httpsOrigin(config.optString("url")) : null;
            r541Event("DOCUMENT_BRIDGE=BEGIN");
            documents = new AppForgeDocuments(this, web, origin, config.optBoolean("downloads", false),
                config.optBoolean("nativeBridge", false) && config.optBoolean("shareBridge", false));
            documents.setLegacy(this::nativeAction, config.optBoolean("nativeBridge", false));
            r541Event("DOCUMENT_BRIDGE=PASS");
            boolean localLocation = "LOCAL".equals(config.optString("mode")) && config.optBoolean("location", false) && config.optBoolean("nativeBridge", false);
            documents.setLocalLocation(localLocation);
            if (localLocation) location = new AppForgeLocation(this,
                () -> foreground && documents != null && documents.allowsNativeEvent(),
                value -> {if (foreground && web != null && documents != null && documents.allowsNativeEvent())
                    web.evaluateJavascript("window.dispatchEvent(new CustomEvent('appforge-location',{detail:"+value.toString()+"}));", ignored -> {});},
                state != null && state.getBoolean("appforge.locationOutstanding", false));
            webPermissions = new AppForgeWebPermissions(this, requested -> {
                String expected = "URL".equals(config.optString("mode")) ? AppForgeDocuments.httpsOrigin(config.optString("url")) : null;
                return foreground && expected != null && expected.equals(AppForgeDocuments.httpsOrigin(requested)) &&
                    documents != null && documents.allowsPicker(expected);
            }, config.optBoolean("camera", false), config.optBoolean("microphone", false), config.optBoolean("location", false),
                state != null && state.getBoolean("appforge.webPermissionOutstanding", false));
            if (config.optBoolean("qrScanner", false)) scanner = new AppForgeQrScanner(this,
                () -> foreground && documents != null && documents.allowsNativeEvent(),
                text -> { if (web != null && foreground && documents != null && documents.allowsNativeEvent())
                    web.evaluateJavascript("window.dispatchEvent(new CustomEvent('appforge-scan',{detail:{text:"+JSONObject.quote(text)+"}}));", ignored -> {}); },
                error -> android.widget.Toast.makeText(this, error, android.widget.Toast.LENGTH_LONG).show());
            if (config.optBoolean("nfc", false)) nfc = new AppForgeNfc(this,
                () -> foreground && documents != null && documents.allowsNativeEvent(),
                id -> { if (web != null && foreground && documents != null && documents.allowsNativeEvent())
                    web.evaluateJavascript("window.dispatchEvent(new CustomEvent('appforge-nfc',{detail:{id:'"+id+"'}}));", ignored -> {}); });
            if (config.optBoolean("billingEnabled", false)) {
                billingSnapshot="{\"state\":\"WAITING_FOR_NETWORK\"}";
                billing = new AppForgeBilling(this, config, () -> foreground && documents != null && documents.allowsNativeEvent(), value -> {
                    billingSnapshot=value.toString();
                    if (foreground && web != null && documents != null && documents.allowsNativeEvent())
                        web.evaluateJavascript("window.dispatchEvent(new CustomEvent('appforge-billing',{detail:"+billingSnapshot+"}));", ignored -> {});
                });
            }
            if (config.optBoolean("networkState", false) || config.optBoolean("billingEnabled", false)) connectivity = new AppForgeConnectivity(this, new AppForgeConnectivity.Sink() {
                @Override public void changed(boolean online, boolean restored) {
                if (!foreground || web == null) return;
                if (billing != null) {
                    billing.network(online);
                    if (!online) android.widget.Toast.makeText(TinyHtmlActivity.this, "İnternet yok. Play Billing pasif; bağlantı açıldığında yeniden bağlanır.", android.widget.Toast.LENGTH_LONG).show();
                }
                if ("URL".equals(config.optString("mode"))) {
                    if (!online) android.widget.Toast.makeText(TinyHtmlActivity.this,
                        "İnternet yok. Çevrimiçi içerik pasif; bağlantı açıldığında yeniden yüklenecek.", android.widget.Toast.LENGTH_LONG).show();
                    String expected = AppForgeDocuments.httpsOrigin(config.optString("url"));
                    if (restored && expected != null && expected.equals(AppForgeDocuments.httpsOrigin(web.getUrl()))) web.reload();
                }
                if (documents != null && documents.allowsNativeEvent()) web.evaluateJavascript(
                    "window.dispatchEvent(new CustomEvent('appforge-connectivity',{detail:{online:"+online+"}}));", ignored -> {});
                }
                @Override public void unavailable() {
                    if (billing != null) billing.network(false);
                    android.widget.Toast.makeText(TinyHtmlActivity.this, "Ağ durumu izlenemiyor; bağlantı durumu bilinmiyor.", android.widget.Toast.LENGTH_LONG).show();
                }
            });
            if ("LOCAL".equals(config.optString("mode")) && !localHttpsAssets())
                web.addJavascriptInterface(new LocalDocuments(), "AppForgeLocalDocuments");
            if (config.optBoolean("downloads", false)) web.setDownloadListener((url, agent, disposition, mime, length) -> {
                try { if(!isAllowedWebNavigation(url))throw new IllegalArgumentException("HTTP host blocked"); documents.enqueueHttp(url, agent, disposition, mime); }
                catch (RuntimeException error) { android.widget.Toast.makeText(this,"Download unavailable",android.widget.Toast.LENGTH_SHORT).show(); }
            });
            r541Event("CONFIGURE=PASS");
            startAfterLanPermission(false);
            r541Event("START_PAGE=RETURNED");
        } catch (Exception error) {
            r541Event("INIT_ERROR="+error.getClass().getSimpleName());
            if(web.getParent()==null)attachWebContent(false,0xffffffff);
            dismissSplash();
            web.loadDataWithBaseURL(null, "<html><body>Unable to open this project.</body></html>", "text/html", "UTF-8", null);
        }
    }

    private boolean localHttpsAssets() {
        return config != null && "LOCAL".equals(config.optString("mode"))
            && config.optBoolean("localHttpsAssets", false);
    }

    private void loadProjectPage() {
        try {
            if ("URL".equals(config.optString("mode"))) {
                String address = config.getString("url");
                Uri uri = Uri.parse(address);
                if (!isAllowedWebNavigation(address)) {
                    throw new IllegalArgumentException("HTTP or HTTPS URL required");
                }
                web.loadUrl(address);
            } else if ("LOCAL".equals(config.optString("mode"))) {
                String entry = config.getString("entry");
                if (entry.isEmpty() || entry.startsWith("/") || entry.contains("..") ||
                    !entry.toLowerCase(java.util.Locale.ROOT).endsWith(".html")) {
                    throw new IllegalArgumentException("Invalid HTML entry path");
                }
                if (localHttpsAssets()) {
                    // Same-origin fetch of packaged WASM without enabling file access.
                    r541Event("LOAD_REQUEST="+AppForgeLocalAssets.entryUrl(entry));
                    web.loadUrl(AppForgeLocalAssets.entryUrl(entry));
                    r541Event("LOAD_URL=RETURNED");
                } else {
                    String localPath = "/android_asset/site/" + entry;
                    // Explicit empty authority yields canonical file:///android_asset/.
                    // Uri.Builder without authority may produce file:/ instead.
                    // Keep the legacy origin and all file-access restrictions unchanged.
                    String assetUrl=new java.net.URI("file", "", localPath, null, null).toASCIIString();
                    r541Event("LOAD_REQUEST="+assetUrl);
                    web.loadUrl(assetUrl);
                    r541Event("LOAD_URL=RETURNED");
                }
            } else {
                throw new IllegalArgumentException("Unknown source type");
            }
        } catch (Exception error) {
            r541Event("LOAD_ERROR="+error.getClass().getSimpleName());
            dismissSplash();
            web.loadDataWithBaseURL(null, "<html><body>Unable to open this project.</body></html>", "text/html", "UTF-8", null);
        }
    }

    private void acceptDeepLink(android.content.Intent intent) {
        pendingDeepLink = null;
        if (config == null || !config.optBoolean("deepLinkEnabled", false) || intent == null ||
            !android.content.Intent.ACTION_VIEW.equals(intent.getAction()) || intent.getData() == null) return;
        pendingDeepLink = AppForgeDeepLink.accept(intent.getData().toString(), config.optString("deepLinkScheme"),
            config.optString("deepLinkHost"), config.optString("deepLinkPathPrefix"));
    }
    private void deliverDeepLink() {
        if (pendingDeepLink == null || !foreground || web == null || documents == null || !documents.allowsNativeEvent()) return;
        String value = pendingDeepLink; pendingDeepLink = null;
        web.evaluateJavascript("window.dispatchEvent(new CustomEvent('appforge-deeplink',{detail:{url:"+
            JSONObject.quote(value)+"}}));", ignored -> {});
    }
    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        acceptDeepLink(intent); deliverDeepLink();
    }

    private byte[] readAsset(String path) throws Exception {
        try (InputStream stream = getAssets().open(path); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192]; int count;
            while ((count = stream.read(buffer)) != -1) bytes.write(buffer, 0, count);
            return bytes.toByteArray();
        }
    }

    @Override public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override protected void onActivityResult(int request, int result, android.content.Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_FILES) {
            java.util.List<Uri> values = new java.util.ArrayList<>();
            boolean valid = result == RESULT_OK && data != null;
            if (valid && data.getClipData() != null) {
                android.content.ClipData clip = data.getClipData();
                valid = clip.getItemCount() <= 32;
                if (valid) for (int i = 0; i < clip.getItemCount(); i++) values.add(clip.getItemAt(i).getUri());
            } else if (valid && data.getData() != null) values.add(data.getData());
            if (!multipleFiles && values.size() > 1) valid = false;
            for (Uri uri : values) if (uri == null || !AppForgeSelection.safeContentUri(uri.toString()) ||
                (getPackageName() + ".appforge.documents").equals(uri.getAuthority())) valid = false;
            // A navigation or lifecycle cancellation retires the callback, but never reuses this request code
            // while a previous system picker is still outstanding.
            selection.finish(valid && !values.isEmpty() ? values : null);
            return;
        }
        if (documents != null) documents.activityResult(request, result, data);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("appforge.locationOutstanding", location != null && location.outstanding());
        state.putBoolean("appforge.scannerPermissionRequested", scannerPermissionRequested);
        state.putString("appforge.pendingDeepLink", pendingDeepLink);
        state.putBoolean("appforge.webPermissionOutstanding", webPermissions != null && webPermissions.outstanding());
        state.putBoolean("appforge.pickerOutstanding", selection.outstanding());
        state.putBoolean("appforge.multipleFiles", multipleFiles);
        state.putBoolean("appforge.notificationPermissionRequested", notificationPermissionRequested);
        state.putBoolean("appforge.lanAttempted", lanAttempted);
        super.onSaveInstanceState(state);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == LAN_REQUEST) { lanRequestInFlight = false; if (lanGranted()) startAfterLanPermission(false); else showLanDenied(); return; }
        if (webPermissions != null) webPermissions.result(request);
        if (location != null) location.permissionsResult(request);
    }

    @Override protected void onResume() {
        super.onResume();
        resumeLanPermission();
        foreground = true;
        if (web != null) web.onResume();
        if (awake != null) {
            try { awake.start(); }
            catch (RuntimeException failure) { android.widget.Toast.makeText(this, "Uyanık tutma başlatılamadı.", android.widget.Toast.LENGTH_LONG).show(); }
        }
        if (documents != null) documents.resume();
        if (config != null && config.optBoolean("mediaPlayerBridge", false)) AppForgeMediaService.observe(mediaObserver);
        deliverDeepLink();
        if (connectivity != null) {
            try { connectivity.start(); }
            catch (RuntimeException failure) {
                android.widget.Toast.makeText(this, "Ağ durumu izlenemiyor; bağlantı durumu bilinmiyor.", android.widget.Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override protected void onPause() {
        foreground = false;
        if (config != null && config.optBoolean("mediaPlayerBridge", false)) AppForgeMediaService.observe(null);
        if (webPermissions != null) webPermissions.cancel();
        if (location != null) location.cancel();
        if (awake != null) awake.close();
        if (nfc != null) nfc.close();
        if (scanner != null) scanner.close();
        if (connectivity != null) connectivity.close();
        if (web != null) {
            // Foreground media only. Background playback requires a separately validated media service.
            web.evaluateJavascript("document.querySelectorAll('audio,video').forEach(function(media){media.pause();});", ignored -> {});
            web.onPause();
        }
        android.os.Vibrator vibrator = (android.os.Vibrator)getSystemService(VIBRATOR_SERVICE);
        if (vibrator != null && config != null && config.optBoolean("vibrationBridge", false) && config.optBoolean("nativeBridge", false)) vibrator.cancel();
        if (documents != null) documents.pause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        selection.cancel();
        if (billing != null) billing.close();
        if (config != null && config.optBoolean("mediaPlayerBridge", false)) AppForgeMediaService.observe(null);
        if (webPermissions != null) webPermissions.cancel();
        if (location != null) location.cancel();
        if (awake != null) awake.close();
        if (nfc != null) nfc.close();
        if (scanner != null) scanner.close();
        if (connectivity != null) connectivity.close();
        dismissSplash();
        if (documents != null) documents.close();
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}
