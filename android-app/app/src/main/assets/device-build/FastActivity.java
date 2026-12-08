package com.appforge.runtime;

import android.Manifest;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.URLUtil;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public final class FastActivity extends Activity {

    private static final int FILE_CHOOSER_REQUEST = 7101;
    private static final int APP_PERMISSION_REQUEST = 7102;

    private WebView webView;
    private ValueCallback<Uri[]> fileChooserCallback;
    private Uri cameraCaptureUri;
    private volatile boolean cameraCaptureRequestedByPage = false;

    private boolean appPermissionRequestInFlight = false;

    private GeolocationPermissions.Callback
        pendingGeolocationCallback;

    private String
        pendingGeolocationOrigin;

    private String
        pendingDeepLink;

    private boolean
        pageReady = false;

    private volatile String
        currentMainUrl = "";

    private AppForgeDocuments documents;
    private String dispatchCompat(JSONObject message) throws Exception {
        String method = message.getString("method");
        org.json.JSONArray args = message.getJSONArray("args");
        FastNativeBridge bridge = new FastNativeBridge();
        switch (method) {
            case "share": return bridge.share(args.optString(0), args.optString(1));
            case "copy": return bridge.copy(args.optString(0));
            case "vibrate": return bridge.vibrate(args.optInt(0, 100));
            case "scanCode": return bridge.scanCode();
            case "download": return new DownloadBridge().download(args.optString(0));
            case "status": return new DownloadBridge().status(args.optString(0));
            case "markCapture": cameraCaptureRequestedByPage = true; return "OK";
            case "clearCapture": cameraCaptureRequestedByPage = false; return "OK";
            default: throw new SecurityException("Unknown native method");
        }
    }


    public final class LocalDocuments {
        @JavascriptInterface public void send(String token, String raw) {
            AppForgeDocuments current=documents;
            if(current==null || raw==null || raw.length()>34000 || !current.matchesCompatToken(token))return;
            runOnUiThread(()->{if(current==documents)current.receiveLocal(token,raw);});
        }
    }

    public final class NativeCompat {
        @JavascriptInterface public String call(String token, String raw) {
            AppForgeDocuments current = documents;
            if (current == null || !current.matchesCompatToken(token) || raw == null || raw.length() > 45000)
                return "ERROR|Native request denied";
            final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.atomic.AtomicReference<String> result =
                new java.util.concurrent.atomic.AtomicReference<>("ERROR|Native request expired");
            final java.util.concurrent.atomic.AtomicBoolean expired = new java.util.concurrent.atomic.AtomicBoolean();
            runOnUiThread(() -> {
                try {
                    JSONObject message = new JSONObject(raw);
                    boolean gesture = !"status".equals(message.optString("method"));
                    if (expired.get() || current != documents || !current.allowsCompat(token, gesture)) return;
                    result.set(dispatchCompat(message));
                } catch (Exception error) { result.set("ERROR|Native action failed"); }
                finally { done.countDown(); }
            });
            try {
                if (!done.await(5, java.util.concurrent.TimeUnit.SECONDS)) expired.set(true);
            } catch (InterruptedException interrupted) { expired.set(true); Thread.currentThread().interrupt(); }
            return result.get();
        }
    }

    private AppForgePdfReader pdfReader;
    private JSONObject config;
    private View splashView;
    private long splashStartedAt;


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
            loadStartPageUnchecked();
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
        webView.stopLoading();
        webView.loadDataWithBaseURL(null, "<html><body>Yerel ağ izni verilmedi. Sayfa yüklenmedi. Yeniden denemek için uygulamadaki düğmeyi veya Android Ayarlar izinlerini kullanın.</body></html>", "text/html", "UTF-8", null);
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
        if (webView == null || config == null) return;
        if (lanBlocked && lanGranted()) startAfterLanPermission(false);
        else if (!lanBlocked && !lanGranted()) {
            lanBlocked = true;
            showLanDenied();
        }
    }
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        lanAttempted = savedInstanceState != null && savedInstanceState.getBoolean("appforge.lanAttempted", false);

        config = loadConfig();
        if (config.optBoolean("pdfDocument", false)) {
            openPdfReader();
            return;
        }

        captureDeepLink(
            getIntent()
        );

        FrameLayout root = new FrameLayout(this);

        webView = new WebView(this);

        configureWebView();
        String documentOrigin = "LOCAL".equals(config.optString("sourceMode"))
            ? (config.optBoolean("assetHttpsEnabled", false) ? "https://appassets.androidplatform.net" : "legacy-file")
            : config.optBoolean("nativeBridgeAllowRemote", false)
                ? AppForgeDocuments.httpsOrigin(config.optString("webUrl")) : null;
        documents = new AppForgeDocuments(this, webView, documentOrigin,
            config.optBoolean("downloads", false),
            config.optBoolean("nativeBridge", false) && config.optBoolean("shareBridge", false));
        documents.setLegacy(this::dispatchCompat, config.optBoolean("nativeBridge", false));
        // Only a private, per-WebView capability can invoke this synchronous legacy adapter.
        // Unlike caller authentication by main URL, this also excludes cross-origin subframes.
        webView.addJavascriptInterface(new NativeCompat(), "AppForgeNativeCompat");
        if ("legacy-file".equals(documentOrigin))
            webView.addJavascriptInterface(new LocalDocuments(), "AppForgeLocalDocuments");

        webView.setBackgroundColor(
            parseColor(
                config.optString(
                    "backgroundColor",
                    "#07101F"
                ),
                Color.BLACK
            )
        );

        root.addView(
            webView,
            new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        );

        if (config.optBoolean("watermark", false)) {
            addWatermark(root);
        }

        if (
            config.optBoolean(
                "splashEnabled",
                false
            )
        ) {
            addSplash(root);
        }

        setContentView(root);

        /*
         * APPFORGE_ANDROID_WINDOW_LIFECYCLE_V1_5
         *
         * WindowInsetsController requires an installed DecorView.
         * Shared HTML/URL/Node-Web wrappers configure system bars only
         * after setContentView().
         */
        configureWindow();
        applyAppForgeSystemBarInsets();

        /*
         * APPFORGE_SYSTEM_BARS_PHYSICAL_V1_6
         *
         * setContentView() creates the content hierarchy, but the final
         * window attachment/focus can still happen after onCreate().
         * Re-apply the requested system-bar state on the UI queue so
         * normal mode cannot inherit a hidden status bar.
         */
        getWindow()
            .getDecorView()
            .post(
                this::applyAppForgeSystemBarMode
            );


        if (splashView != null) {
            splashView.postDelayed(
                this::hideSplash,
                2000L
            );
        }

        loadStartPage();
    }

    private void requestConfiguredPermissions() {
        java.util.ArrayList<String> permissions =
            new java.util.ArrayList<>();

        if (
            Build.VERSION.SDK_INT >=
                Build.VERSION_CODES.TIRAMISU &&
            config.optBoolean(
                "notifications",
                false
            ) &&
            checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            permissions.add(
                Manifest.permission.POST_NOTIFICATIONS
            );
        }

        if (
            config.optBoolean(
                "camera",
                false
            ) &&
            checkSelfPermission(
                Manifest.permission.CAMERA
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            permissions.add(
                Manifest.permission.CAMERA
            );
        }

        if (config.optBoolean("microphone", false) &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.RECORD_AUDIO);
        }

        if (
            config.optBoolean(
                "location",
                false
            ) &&
            !hasLocationPermission()
        ) {
            permissions.add(
                Manifest.permission.ACCESS_COARSE_LOCATION
            );

            permissions.add(
                Manifest.permission.ACCESS_FINE_LOCATION
            );
        }

        if (
            !permissions.isEmpty()
        ) {
            appPermissionRequestInFlight =
                true;

            requestPermissions(
                permissions.toArray(
                    new String[0]
                ),
                APP_PERMISSION_REQUEST
            );
        }
    }

    private boolean hasLocationPermission() {
        return
            checkSelfPermission(
                Manifest.permission.ACCESS_FINE_LOCATION
            ) ==
                PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) ==
                PackageManager.PERMISSION_GRANTED;
    }

    private boolean isTrustedGeolocationOrigin(
        String origin
    ) {
        if (
            origin == null ||
            origin.trim().isEmpty()
        ) {
            return false;
        }

        String sourceMode =
            config.optString(
                "sourceMode",
                "LOCAL"
            );

        if (
            "LOCAL".equalsIgnoreCase(
                sourceMode
            )
        ) {
            if (config.optBoolean("assetHttpsEnabled", false)) {
                return AppForgeLocalAssets.isLocalOrigin(origin);
            }
            return origin.startsWith(
                "file://"
            );
        }

        if (
            !"URL".equalsIgnoreCase(
                sourceMode
            )
        ) {
            return false;
        }

        try {
            Uri expected =
                Uri.parse(
                    config.optString(
                        "webUrl",
                        ""
                    )
                );

            Uri actual =
                Uri.parse(
                    origin
                );

            if (
                !"https".equalsIgnoreCase(
                    expected.getScheme()
                ) ||
                !"https".equalsIgnoreCase(
                    actual.getScheme()
                )
            ) {
                return false;
            }

            String expectedHost =
                expected.getHost();

            String actualHost =
                actual.getHost();

            if (
                expectedHost == null ||
                actualHost == null ||
                !expectedHost.equalsIgnoreCase(
                    actualHost
                )
            ) {
                return false;
            }

            return
                expected.getPort() ==
                actual.getPort();

        } catch (
            Throwable ignored
        ) {
            return false;
        }
    }

    private void resolvePendingGeolocation() {
        GeolocationPermissions.Callback callback =
            pendingGeolocationCallback;

        String origin =
            pendingGeolocationOrigin;

        pendingGeolocationCallback =
            null;

        pendingGeolocationOrigin =
            null;

        if (
            callback == null ||
            origin == null
        ) {
            return;
        }

        boolean allow =
            config.optBoolean(
                "location",
                false
            ) &&
            isTrustedGeolocationOrigin(
                origin
            ) &&
            hasLocationPermission();

        callback.invoke(
            origin,
            allow,
            false
        );
    }

    private boolean isConfiguredDeepLink(
        Uri uri
    ) {
        if (
            uri == null ||
            !config.optBoolean(
                "deepLinkEnabled",
                false
            )
        ) {
            return false;
        }

        if (uri.getUserInfo() != null || uri.getPort() != -1) {
            return false;
        }

        String expectedScheme =
            config.optString(
                "deepLinkScheme",
                ""
            );

        String expectedHost =
            config.optString(
                "deepLinkHost",
                ""
            );

        String expectedPath =
            config.optString(
                "deepLinkPathPrefix",
                "/"
            );

        String actualScheme =
            uri.getScheme();

        String actualHost =
            uri.getHost();

        String actualPath =
            uri.getPath();

        if (
            actualScheme == null ||
            !actualScheme.equalsIgnoreCase(
                expectedScheme
            )
        ) {
            return false;
        }

        if (
            actualHost == null ||
            !actualHost.equalsIgnoreCase(
                expectedHost
            )
        ) {
            return false;
        }

        if (
            actualPath == null
        ) {
            actualPath =
                "/";
        }

        return actualPath.startsWith(
            expectedPath
        );
    }

    private void captureDeepLink(
        Intent intent
    ) {
        if (
            intent == null
        ) {
            return;
        }

        Uri uri =
            intent.getData();

        if (
            isConfiguredDeepLink(
                uri
            )
        ) {
            pendingDeepLink =
                uri.toString();
        }
    }

    private void deliverPendingDeepLink(
        WebView view
    ) {
        if (
            !pageReady ||
            view == null ||
            pendingDeepLink == null
        ) {
            return;
        }

        String link =
            pendingDeepLink;

        pendingDeepLink =
            null;

        String encoded =
            JSONObject.quote(
                link
            );

        String javascript =
            "(function(){" +
            "var url=" + encoded + ";" +
            "window.AppForgeDeepLink=url;" +

            "try{" +
            "window.dispatchEvent(" +
            "new CustomEvent(" +
            "'appforge-deeplink'," +
            "{detail:{url:url}}" +
            ")" +
            ");" +
            "}catch(e){}" +

            "try{" +
            "if(typeof window.onAppForgeDeepLink==='function'){" +
            "window.onAppForgeDeepLink(url);" +
            "}" +
            "}catch(e){}" +

            "})();";

        view.evaluateJavascript(
            javascript,
            null
        );
    }

    private JSONObject loadConfig() {
        try {
            InputStream input =
                getAssets().open("appforge-fast.json");

            ByteArrayOutputStream output =
                new ByteArrayOutputStream();

            byte[] buffer =
                new byte[8192];

            while (true) {
                int read =
                    input.read(buffer);

                if (read < 0) {
                    break;
                }

                output.write(
                    buffer,
                    0,
                    read
                );
            }

            input.close();

            return new JSONObject(
                output.toString(
                    StandardCharsets.UTF_8.name()
                )
            );

        } catch (Throwable ignored) {
            return new JSONObject();
        }
    }

    private void openPdfReader() {
        pdfReader = new AppForgePdfReader(this, config);
        configureWindow();
        applyAppForgeSystemBarInsets();
    }

    private void configureWindow() {
        Window window =
            getWindow();

        int statusBarColor =
            parseColor(
                config.optString(
                    "statusBarColor",
                    "#07101F"
                ),
                Color.BLACK
            );

        int navigationBarColor =
            parseColor(
                config.optString(
                    "navigationBarColor",
                    "#07101F"
                ),
                Color.BLACK
            );

        window.setStatusBarColor(
            statusBarColor
        );

        window.setNavigationBarColor(
            navigationBarColor
        );

        applyAppForgeSystemBarMode();
    }

    /*
     * APPFORGE_SYSTEM_BARS_PHYSICAL_V1_6
     *
     * System-bar state is deliberately idempotent.
     *
     * Normal:
     * - status bar visible
     * - navigation bar visible
     * - no immersive/fullscreen flags
     * - icon foreground explicitly contrasted against configured colors
     *
     * Fullscreen:
     * - system bars hidden
     * - transient reveal by swipe
     *
     * This method is safe to call from onCreate, onResume and
     * onWindowFocusChanged.
     */
    private void applyAppForgeSystemBarMode() {
        if (config == null) {
            return;
        }

        Window window =
            getWindow();

        View decor =
            window.getDecorView();

        if (decor == null) {
            return;
        }

        boolean fullscreen =
            config.optBoolean(
                "fullscreen",
                false
            );

        int statusBarColor =
            parseColor(
                config.optString(
                    "statusBarColor",
                    "#07101F"
                ),
                Color.BLACK
            );

        int navigationBarColor =
            parseColor(
                config.optString(
                    "navigationBarColor",
                    "#07101F"
                ),
                Color.BLACK
            );

        if (!fullscreen) {
            window.clearFlags(
                android.view.WindowManager
                    .LayoutParams
                    .FLAG_FULLSCREEN
            );
        }

        if (
            Build.VERSION.SDK_INT >=
                Build.VERSION_CODES.R
        ) {
            /*
             * Android 15+ enforces edge-to-edge for modern target SDKs.
             * Keep the existing AppForge inset contract and explicitly
             * control visibility instead of relying on theme defaults.
             */
            window.setDecorFitsSystemWindows(
                false
            );

            android.view.WindowInsetsController controller =
                window.getInsetsController();

            if (controller == null) {
                return;
            }

            if (fullscreen) {
                controller.hide(
                    android.view.WindowInsets.Type.systemBars()
                );

                controller.setSystemBarsBehavior(
                    android.view.WindowInsetsController
                        .BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                );

                return;
            }

            /*
             * Do not use only systemBars() here.
             * Keep the physical acceptance contract explicit so the two
             * independently visible bars cannot silently diverge.
             */
            controller.show(
                android.view.WindowInsets.Type.statusBars()
            );

            controller.show(
                android.view.WindowInsets.Type.navigationBars()
            );

            int appearance =
                0;

            int appearanceMask =
                android.view.WindowInsetsController
                    .APPEARANCE_LIGHT_STATUS_BARS
                |
                android.view.WindowInsetsController
                    .APPEARANCE_LIGHT_NAVIGATION_BARS;

            if (
                isLightSystemBarColor(
                    statusBarColor
                )
            ) {
                appearance |=
                    android.view.WindowInsetsController
                        .APPEARANCE_LIGHT_STATUS_BARS;
            }

            if (
                isLightSystemBarColor(
                    navigationBarColor
                )
            ) {
                appearance |=
                    android.view.WindowInsetsController
                        .APPEARANCE_LIGHT_NAVIGATION_BARS;
            }

            controller.setSystemBarsAppearance(
                appearance,
                appearanceMask
            );

            return;
        }

        int flags =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE;

        if (fullscreen) {
            flags |=
                View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        }

        if (
            !fullscreen &&
            Build.VERSION.SDK_INT >=
                Build.VERSION_CODES.M &&
            isLightSystemBarColor(
                statusBarColor
            )
        ) {
            flags |=
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        }

        if (
            !fullscreen &&
            Build.VERSION.SDK_INT >=
                Build.VERSION_CODES.O &&
            isLightSystemBarColor(
                navigationBarColor
            )
        ) {
            flags |=
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }

        decor.setSystemUiVisibility(
            flags
        );
    }

    private boolean isLightSystemBarColor(
        int color
    ) {
        return Color.luminance(
            color
        ) > 0.5d;
    }

    private int parseColor(
        String value,
        int fallback
    ) {
        try {
            return Color.parseColor(
                value
            );
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private void configureWebView() {
        WebSettings settings =
            webView.getSettings();

        boolean javaScriptEnabled =
            config.optBoolean(
                "webJavaScriptEnabled",
                true
            );

        boolean domStorageEnabled =
            config.optBoolean(
                "webDomStorageEnabled",
                true
            );

        boolean zoomEnabled =
            config.optBoolean(
                "webZoomEnabled",
                true
            );

        boolean wideViewPortEnabled =
            config.optBoolean(
                "webWideViewPortEnabled",
                true
            );

        boolean overviewModeEnabled =
            config.optBoolean(
                "webOverviewModeEnabled",
                true
            );

        boolean mediaAutoplayEnabled =
            config.optBoolean(
                "webMediaAutoplayEnabled",
                true
            );

        boolean mixedContentAllowed =
            config.optBoolean(
                "webMixedContentAllowed",
                false
            );

        settings.setJavaScriptEnabled(
            javaScriptEnabled
        );

        settings.setDomStorageEnabled(
            domStorageEnabled
        );

        settings.setDatabaseEnabled(
            domStorageEnabled
        );

        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);

        settings.setSupportZoom(
            zoomEnabled
        );

        settings.setBuiltInZoomControls(
            zoomEnabled
        );

        settings.setDisplayZoomControls(
            false
        );

        settings.setUseWideViewPort(
            wideViewPortEnabled
        );

        settings.setLoadWithOverviewMode(
            overviewModeEnabled
        );

        settings.setMediaPlaybackRequiresUserGesture(
            !mediaAutoplayEnabled
        );

        settings.setMixedContentMode(
            mixedContentAllowed
                ? WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                : WebSettings.MIXED_CONTENT_NEVER_ALLOW
        );

        settings.setGeolocationEnabled(
            config.optBoolean(
                "location",
                false
            )
        );

        if (
            config.optBoolean(
                "offlineCache",
                true
            )
        ) {
            settings.setCacheMode(
                WebSettings.LOAD_DEFAULT
            );
        } else {
            settings.setCacheMode(
                WebSettings.LOAD_NO_CACHE
            );
        }

        webView.setWebViewClient(
            new WebViewClient() {
                @Override
                public WebResourceResponse shouldInterceptRequest(
                    WebView view,
                    WebResourceRequest request
                ) {
                    if (!config.optBoolean("assetHttpsEnabled", false)) {
                        return null;
                    }
                    return new AppForgeLocalAssets(getAssets(), documents == null ? null : documents.bootstrap()).intercept(request);
                }

                @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
                    currentMainUrl = "";
                    if (documents != null) documents.pageStarted();
                    super.onPageStarted(view, url, icon);
                }

                @Override
                public void onPageFinished(
                    WebView view,
                    String url
                ) {
                    super.onPageFinished(
                        view,
                        url
                    );

                    currentMainUrl =
                        url != null
                            ? url
                            : "";

                    if (documents != null) documents.pageFinished(url);
                    hideSplash();

                    applyZoomPolicy(
                        view
                    );

                    installDownloadInterceptor(
                        view
                    );

                    installCaptureDetector(
                        view
                    );

                    installNativeBridgeShim(
                        view
                    );

                    pageReady =
                        true;

                    deliverPendingDeepLink(
                        view
                    );
                }

                @Override
                public boolean shouldOverrideUrlLoading(
                    WebView view,
                    WebResourceRequest request
                ) {
                    String url =
                        request != null &&
                        request.getUrl() != null
                            ? request.getUrl().toString()
                            : "";

                    return request != null && request.isForMainFrame() && request.hasGesture()
                        && handlePotentialDownload(url);
                }

                @SuppressWarnings("deprecation")
                @Override
                public boolean shouldOverrideUrlLoading(
                    WebView view,
                    String url
                ) {
                    return false;
                }
            }
        );

        webView.setWebChromeClient(
            new WebChromeClient() {

                @Override
                public void onPermissionRequest(
                    PermissionRequest request
                ) {
                    if (
                        request == null
                    ) {
                        return;
                    }

                    runOnUiThread(
                        () -> {
                            // Media capture requires the same trusted source boundary as location.
                            if (!isTrustedGeolocationOrigin(request.getOrigin() == null ? null : request.getOrigin().toString())) {
                                request.deny();
                                return;
                            }
                            java.util.ArrayList<String> granted =
                                new java.util.ArrayList<>();

                            for (
                                String resource :
                                request.getResources()
                            ) {
                                if (
                                    PermissionRequest
                                        .RESOURCE_VIDEO_CAPTURE
                                        .equals(resource) &&
                                    config.optBoolean(
                                        "camera",
                                        false
                                    ) &&
                                    checkSelfPermission(
                                        Manifest.permission.CAMERA
                                    ) ==
                                        PackageManager
                                            .PERMISSION_GRANTED
                                ) {
                                    granted.add(
                                        resource
                                    );
                                }
                                if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource) &&
                                    config.optBoolean("microphone", false) &&
                                    checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                    granted.add(resource);
                                }
                            }

                            if (
                                granted.isEmpty()
                            ) {
                                request.deny();
                            } else {
                                request.grant(
                                    granted.toArray(
                                        new String[0]
                                    )
                                );
                            }
                        }
                    );
                }

                @Override
                public void onGeolocationPermissionsShowPrompt(
                    String origin,
                    GeolocationPermissions.Callback callback
                ) {
                    if (
                        callback == null
                    ) {
                        return;
                    }

                    boolean trusted =
                        config.optBoolean(
                            "location",
                            false
                        ) &&
                        isTrustedGeolocationOrigin(
                            origin
                        );

                    if (
                        !trusted
                    ) {
                        callback.invoke(
                            origin,
                            false,
                            false
                        );

                        return;
                    }

                    if (
                        hasLocationPermission()
                    ) {
                        callback.invoke(
                            origin,
                            true,
                            false
                        );

                        return;
                    }

                    pendingGeolocationOrigin =
                        origin;

                    pendingGeolocationCallback =
                        callback;

                    if (
                        !appPermissionRequestInFlight
                    ) {
                        appPermissionRequestInFlight =
                            true;

                        requestPermissions(
                            new String[] {
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                Manifest.permission.ACCESS_FINE_LOCATION
                            },
                            APP_PERMISSION_REQUEST
                        );
                    }
                }

                @Override
                public boolean onShowFileChooser(
                    WebView webView,
                    ValueCallback<Uri[]> filePathCallback,
                    FileChooserParams fileChooserParams
                ) {
                    if (
                        !config.optBoolean(
                            "fileUpload",
                            true
                        )
                    ) {
                        return false;
                    }

                    if (
                        fileChooserCallback != null
                    ) {
                        fileChooserCallback.onReceiveValue(
                            null
                        );
                    }

                    fileChooserCallback =
                        filePathCallback;

                    try {
                        Intent fileIntent =
                            fileChooserParams
                                .createIntent();

                        boolean imageRequested =
                            false;

                        String[] acceptTypes =
                            fileChooserParams
                                .getAcceptTypes();

                        if (
                            acceptTypes != null
                        ) {
                            for (
                                String type :
                                acceptTypes
                            ) {
                                if (
                                    type != null &&
                                    (
                                        type.startsWith(
                                            "image/"
                                        ) ||
                                        "image/*".equals(
                                            type
                                        )
                                    )
                                ) {
                                    imageRequested =
                                        true;

                                    break;
                                }
                            }
                        }

                        boolean captureRequested =
                            fileChooserParams
                                .isCaptureEnabled() ||
                            cameraCaptureRequestedByPage;

                        cameraCaptureRequestedByPage =
                            false;

                        boolean cameraAvailable =
                            Build.VERSION.SDK_INT >=
                                Build.VERSION_CODES.Q &&
                            (
                                imageRequested ||
                                captureRequested
                            ) &&
                            config.optBoolean(
                                "camera",
                                false
                            ) &&
                            checkSelfPermission(
                                Manifest.permission.CAMERA
                            ) ==
                                PackageManager
                                    .PERMISSION_GRANTED;

                        if (
                            cameraAvailable
                        ) {
                            ContentValues values =
                                new ContentValues();

                            values.put(
                                MediaStore.Images.Media
                                    .DISPLAY_NAME,
                                "AppForge_" +
                                    System.currentTimeMillis() +
                                    ".jpg"
                            );

                            values.put(
                                MediaStore.Images.Media
                                    .MIME_TYPE,
                                "image/jpeg"
                            );

                            values.put(
                                MediaStore.Images.Media
                                    .RELATIVE_PATH,
                                Environment
                                    .DIRECTORY_PICTURES +
                                    "/AppForge"
                            );

                            cameraCaptureUri =
                                getContentResolver()
                                    .insert(
                                        MediaStore.Images.Media
                                            .EXTERNAL_CONTENT_URI,
                                        values
                                    );

                            if (
                                cameraCaptureUri != null
                            ) {
                                Intent cameraIntent =
                                    new Intent(
                                        MediaStore
                                            .ACTION_IMAGE_CAPTURE
                                    );

                                cameraIntent.putExtra(
                                    MediaStore.EXTRA_OUTPUT,
                                    cameraCaptureUri
                                );

                                cameraIntent.addFlags(
                                    Intent
                                        .FLAG_GRANT_READ_URI_PERMISSION |
                                    Intent
                                        .FLAG_GRANT_WRITE_URI_PERMISSION
                                );

                                if (
                                    captureRequested
                                ) {
                                    startActivityForResult(
                                        cameraIntent,
                                        FILE_CHOOSER_REQUEST
                                    );
                                } else {
                                    Intent chooser =
                                        Intent.createChooser(
                                            fileIntent,
                                            "Dosya seç"
                                        );

                                    chooser.putExtra(
                                        Intent
                                            .EXTRA_INITIAL_INTENTS,
                                        new Intent[] {
                                            cameraIntent
                                        }
                                    );

                                    startActivityForResult(
                                        chooser,
                                        FILE_CHOOSER_REQUEST
                                    );
                                }

                                return true;
                            }
                        }

                        startActivityForResult(
                            fileIntent,
                            FILE_CHOOSER_REQUEST
                        );

                        return true;

                    } catch (Throwable error) {
                        fileChooserCallback =
                            null;

                        cleanupCameraCapture();

                        return false;
                    }
                }
            }
        );


        if (
            config.optBoolean(
                "downloads",
                false
            )
        ) {
            webView.setDownloadListener(
                (
                    url,
                    userAgent,
                    contentDisposition,
                    mimeType,
                    contentLength
                ) ->
                    enqueueDownload(
                        url,
                        userAgent,
                        contentDisposition,
                        mimeType
                    )
            );
        }

    }

    private boolean isTrustedNativeBridgePage() {
        if (
            !config.optBoolean(
                "nativeBridge",
                false
            )
        ) {
            return false;
        }

        String mode =
            config.optString(
                "sourceMode",
                "LOCAL"
            );

        String actual =
            currentMainUrl != null
                ? currentMainUrl.trim()
                : "";

        if (
            "LOCAL".equalsIgnoreCase(
                mode
            )
        ) {
            if (config.optBoolean("assetHttpsEnabled", false)) {
                return AppForgeLocalAssets.isLocalPage(actual);
            }
            return AppForgeDocuments.legacyLocalPage(actual);
        }

        if (
            !"URL".equalsIgnoreCase(
                mode
            ) ||
            !config.optBoolean(
                "nativeBridgeAllowRemote",
                false
            )
        ) {
            return false;
        }

        try {
            Uri expected =
                Uri.parse(
                    config.optString(
                        "webUrl",
                        ""
                    )
                );

            Uri page =
                Uri.parse(
                    actual
                );

            if (
                !"https".equalsIgnoreCase(
                    expected.getScheme()
                ) ||
                !"https".equalsIgnoreCase(
                    page.getScheme()
                )
            ) {
                return false;
            }

            String expectedHost =
                expected.getHost();

            String pageHost =
                page.getHost();

            if (
                expectedHost == null ||
                pageHost == null ||
                !expectedHost.equalsIgnoreCase(
                    pageHost
                )
            ) {
                return false;
            }

            return
                expected.getUserInfo() == null && page.getUserInfo() == null &&
                AppForgeDocuments.httpsOrigin(expected.toString()).equals(AppForgeDocuments.httpsOrigin(page.toString()));

        } catch (
            Throwable ignored
        ) {
            return false;
        }
    }


    private String safeBridgeText(
        String value,
        int maxLength
    ) {
        String text =
            value != null
                ? value
                : "";

        if (
            text.length() >
            maxLength
        ) {
            return text.substring(
                0,
                maxLength
            );
        }

        return text;
    }


    public final class FastNativeBridge {

        public boolean isEnabled() {
            return isTrustedNativeBridgePage();
        }


        public String share(
            String title,
            String text
        ) {
            if (
                !isTrustedNativeBridgePage() ||
                !config.optBoolean(
                    "shareBridge",
                    false
                )
            ) {
                return "ERROR|Share kapalı";
            }

            final String safeTitle =
                safeBridgeText(
                    title,
                    400
                );

            final String safeText =
                safeBridgeText(
                    text,
                    40000
                );

            try {
                Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain");
                intent.putExtra(Intent.EXTRA_SUBJECT, safeTitle);
                intent.putExtra(Intent.EXTRA_TEXT, safeText);
                startActivity(Intent.createChooser(intent, safeTitle.isEmpty() ? "Paylaş" : safeTitle));
                return "OK";
            } catch (Exception error) {
                return "ERROR|Paylaşım açılamadı";
            }
        }



        public String copy(
            String text
        ) {
            if (
                !isTrustedNativeBridgePage() ||
                !config.optBoolean(
                    "clipboardBridge",
                    false
                )
            ) {
                return "ERROR|Clipboard kapalı";
            }

            final String safeText =
                safeBridgeText(
                    text,
                    40000
                );

            runOnUiThread(
                () -> {
                    android.content.ClipboardManager clipboard =
                        (android.content.ClipboardManager)
                            getSystemService(
                                Context.CLIPBOARD_SERVICE
                            );

                    if (
                        clipboard != null
                    ) {
                        clipboard.setPrimaryClip(
                            android.content.ClipData
                                .newPlainText(
                                    "AppForge",
                                    safeText
                                )
                        );
                    }
                }
            );

            return "OK";
        }


        public String vibrate(
            int milliseconds
        ) {
            if (
                !isTrustedNativeBridgePage() ||
                !config.optBoolean(
                    "vibrationBridge",
                    false
                )
            ) {
                return "ERROR|Vibration kapalı";
            }

            final int duration =
                Math.max(
                    1,
                    Math.min(
                        1000,
                        milliseconds
                    )
                );

            runOnUiThread(
                () -> {
                    android.os.Vibrator vibrator =
                        (android.os.Vibrator)
                            getSystemService(
                                Context.VIBRATOR_SERVICE
                            );

                    if (
                        vibrator == null
                    ) {
                        return;
                    }

                    if (
                        Build.VERSION.SDK_INT >=
                        Build.VERSION_CODES.O
                    ) {
                        vibrator.vibrate(
                            android.os.VibrationEffect
                                .createOneShot(
                                    duration,
                                    android.os.VibrationEffect
                                        .DEFAULT_AMPLITUDE
                                )
                        );
                    } else {
                        vibrator.vibrate(
                            duration
                        );
                    }
                }
            );

            return "OK";
        }


        public String scanCode() {
            if (
                !isTrustedNativeBridgePage() ||
                !config.optBoolean(
                    "qrScanner",
                    false
                )
            ) {
                return "ERROR|QR tarayıcı kapalı";
            }

            try {
                Class<?> runtime =
                    Class.forName(
                        "com.appforge.features.qr.FastQrRuntime"
                    );

                java.lang.reflect.Method start =
                    runtime.getMethod(
                        "start",
                        Activity.class,
                        WebView.class
                    );

                start.invoke(
                    null,
                    FastActivity.this,
                    webView
                );

                return "OK";

            } catch (
                Throwable error
            ) {
                final String message =
                    error.getMessage() != null
                        ? error.getMessage()
                        : error
                            .getClass()
                            .getSimpleName();

                runOnUiThread(
                    () -> {
                        try {
                            JSONObject detail =
                                new JSONObject();

                            detail.put(
                                "message",
                                message
                            );

                            String script =
                                "window.dispatchEvent(" +
                                "new CustomEvent(" +
                                "'appforge-scan-error'," +
                                "{detail:" +
                                detail.toString() +
                                "}" +
                                ")" +
                                ");";

                            if (webView != null) {
                                webView.evaluateJavascript(
                                    script,
                                    null
                                );
                            }

                        } catch (
                            Throwable ignored
                        ) {
                        }
                    }
                );

                return "ERROR|QR başlatılamadı";
            }
        }
    }


    private void installNativeBridgeShim(
        WebView view
    ) {
        if (
            view == null ||
            !config.optBoolean(
                "nativeBridge",
                false
            )
        ) {
            return;
        }

        String javascript =
            "(function(){" +

            "if(window.__appforgeFastBridgeV1)return;" +
            "window.__appforgeFastBridgeV1=true;" +

            "if(!window.AppForgeFastNative)return;" +

            "var bridge={" +

            "platform:function(){" +
            "return 'android';" +
            "}," +

            "appVersion:function(){" +
            "return " +
            JSONObject.quote(
                config.optString(
                    "versionName",
                    "1.0.0"
                )
            ) +
            ";" +
            "}," +

            (
                config.optBoolean(
                    "shareBridge",
                    false
                )
                    ? (
                        "share:function(title,text){" +
                        "return window.AppForgeFastNative.share(" +
                        "String(title||'').slice(0,400)," +
                        "String(text||'').slice(0,40000)" +
                        ");" +
                        "},"
                    )
                    : ""
            ) +

            (
                config.optBoolean(
                    "clipboardBridge",
                    false
                )
                    ? (
                        "copy:function(text){" +
                        "return window.AppForgeFastNative.copy(" +
                        "String(text||'').slice(0,40000)" +
                        ");" +
                        "},"
                    )
                    : ""
            ) +

            (
                config.optBoolean(
                    "vibrationBridge",
                    false
                )
                    ? (
                        "vibrate:function(ms){" +
                        "var n=Number(ms);" +
                        "if(!Number.isFinite(n))n=100;" +
                        "n=Math.max(1,Math.min(1000,Math.round(n)));" +
                        "return window.AppForgeFastNative.vibrate(n);" +
                        "},"
                    )
                    : ""
            ) +

            (
                config.optBoolean(
                    "qrScanner",
                    false
                )
                    ? (
                        "scanCode:function(){" +
                        "return window.AppForgeFastNative.scanCode();" +
                        "},"
                    )
                    : ""
            ) +

            "isEnabled:function(){" +
            "return window.AppForgeFastNative.isEnabled();" +
            "}" +

            "};" +

            "try{" +
            "Object.defineProperty(" +
            "window," +
            "'AppForge'," +
            "{" +
            "value:Object.freeze(bridge)," +
            "configurable:false," +
            "writable:false" +
            "}" +
            ");" +
            "}catch(e){" +
            "window.AppForge=bridge;" +
            "}" +

            "})();";

        view.evaluateJavascript(
            javascript,
            null
        );
    }


    public final class CaptureHintBridge {

        public void markCapture() {
            cameraCaptureRequestedByPage =
                true;
        }

        public void clearCapture() {
            cameraCaptureRequestedByPage =
                false;
        }
    }

    private void installCaptureDetector(
        WebView view
    ) {
        if (
            view == null ||
            !config.optBoolean(
                "camera",
                false
            )
        ) {
            return;
        }

        String javascript =
            "(function(){" +

            "if(window.__appforgeCaptureDetectorV2)return;" +
            "window.__appforgeCaptureDetectorV2=true;" +

            "function findFileInput(target){" +

            "if(!target)return null;" +

            "if(" +
            "target.tagName==='INPUT'&&" +
            "String(target.type).toLowerCase()==='file'" +
            "){" +
            "return target;" +
            "}" +

            "var label=null;" +

            "try{" +
            "label=target.closest?target.closest('label'):null;" +
            "}catch(e){}" +

            "if(label){" +
            "var inside=label.querySelector(" +
            "'input[type=file]'" +
            ");" +

            "if(inside)return inside;" +

            "var forId=label.getAttribute('for');" +

            "if(forId){" +
            "var byId=document.getElementById(forId);" +

            "if(" +
            "byId&&" +
            "byId.tagName==='INPUT'&&" +
            "String(byId.type).toLowerCase()==='file'" +
            "){" +
            "return byId;" +
            "}" +
            "}" +
            "}" +

            "return null;" +
            "}" +

            "function inspect(target){" +

            "if(!window.AppForgeCaptureHint)return;" +

            "var input=findFileInput(target);" +

            "if(!input)return;" +

            "var accept=String(" +
            "input.getAttribute('accept')||''" +
            ").toLowerCase();" +

            "var capture=" +
            "input.hasAttribute('capture');" +

            "var image=" +
            "accept.indexOf('image')!==-1;" +

            "if(capture&&image){" +
            "window.AppForgeCaptureHint.markCapture();" +
            "}else{" +
            "window.AppForgeCaptureHint.clearCapture();" +
            "}" +
            "}" +

            "document.addEventListener(" +
            "'pointerdown'," +
            "function(e){inspect(e.target);}," +
            "true" +
            ");" +

            "document.addEventListener(" +
            "'click'," +
            "function(e){inspect(e.target);}," +
            "true" +
            ");" +

            "})();";

        view.evaluateJavascript(
            javascript,
            null
        );
    }

    private final java.util.Set<Long> issuedDownloads = new java.util.HashSet<>();
    public final class DownloadBridge {

        public boolean isEnabled() {
            return config.optBoolean(
                "downloads",
                false
            );
        }

        public String download(
            String url
        ) {
            if (
                !config.optBoolean(
                    "downloads",
                    false
                )
            ) {
                return "ERROR|Downloads kapalı";
            }

            if (
                url == null ||
                !(
                    url.startsWith("https://") ||
                    url.startsWith("http://")
                )
            ) {
                return "ERROR|Geçersiz URL";
            }

            if (documents == null || !documents.allowHttpDownload()) return "ERROR|Download request denied";
            try {
                String fileName =
                    URLUtil.guessFileName(
                        url,
                        null,
                        null
                    );

                DownloadManager.Request request =
                    new DownloadManager.Request(
                        Uri.parse(url)
                    );

                fileName = AppForgeDocuments.safeDownloadName(fileName);
                request.setTitle(fileName);

                request.setDescription(
                    "Dosya indiriliyor..."
                );

                request.setAllowedOverMetered(
                    true
                );

                request.setAllowedOverRoaming(
                    true
                );

                request.setNotificationVisibility(
                    DownloadManager.Request
                        .VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                );

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
                } else {
                    request.setDestinationInExternalFilesDir(FastActivity.this, Environment.DIRECTORY_DOWNLOADS, fileName);
                }

                DownloadManager manager =
                    (DownloadManager)
                        getSystemService(
                            Context.DOWNLOAD_SERVICE
                        );

                if (manager == null) {
                    return "ERROR|DownloadManager null";
                }

                String cookies = CookieManager.getInstance().getCookie(url);
                if (cookies != null && !cookies.isEmpty()) request.addRequestHeader("Cookie", cookies);
                if (webView != null) request.addRequestHeader("User-Agent", webView.getSettings().getUserAgentString());
                long id = manager.enqueue(request);
                issuedDownloads.add(id);

                return (
                    "OK|" +
                    id +
                    "|" +
                    fileName
                );

            } catch (Throwable error) {
                return (
                    "ERROR|" +
                    error.getClass().getSimpleName() +
                    "|" +
                    String.valueOf(
                        error.getMessage()
                    )
                );
            }
        }

        public String status(
            String idText
        ) {
            try {
                long id =
                    Long.parseLong(
                        idText
                    );

                DownloadManager manager =
                    (DownloadManager)
                        getSystemService(
                            Context.DOWNLOAD_SERVICE
                        );

                if (manager == null) {
                    return "ERROR|DownloadManager null";
                }

                if (!issuedDownloads.contains(id)) return "ERROR|Unknown download";
                DownloadManager.Query query =
                    new DownloadManager.Query()
                        .setFilterById(id);

                android.database.Cursor cursor =
                    manager.query(
                        query
                    );

                if (
                    cursor == null ||
                    !cursor.moveToFirst()
                ) {
                    if (cursor != null) {
                        cursor.close();
                    }

                    return "ERROR|Kayıt bulunamadı";
                }

                int status =
                    cursor.getInt(
                        cursor.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_STATUS
                        )
                    );

                int reason =
                    cursor.getInt(
                        cursor.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_REASON
                        )
                    );

                long downloaded =
                    cursor.getLong(
                        cursor.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR
                        )
                    );

                long total =
                    cursor.getLong(
                        cursor.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_TOTAL_SIZE_BYTES
                        )
                    );

                String localUri =
                    cursor.getString(
                        cursor.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_LOCAL_URI
                        )
                    );

                cursor.close();

                return (
                    "STATUS|" +
                    status +
                    "|REASON|" +
                    reason +
                    "|BYTES|" +
                    downloaded +
                    "/" +
                    total +
                    "|URI|" +
                    String.valueOf(
                        localUri
                    )
                );

            } catch (Throwable error) {
                return (
                    "ERROR|" +
                    error.getClass().getSimpleName() +
                    "|" +
                    String.valueOf(
                        error.getMessage()
                    )
                );
            }
        }
    }

    private void applyZoomPolicy(
        WebView view
    ) {
        if (
            view == null ||
            config.optBoolean(
                "webZoomEnabled",
                true
            )
        ) {
            return;
        }

        view.getSettings()
            .setSupportZoom(false);

        view.getSettings()
            .setBuiltInZoomControls(false);

        view.setInitialScale(
            100
        );

        view.evaluateJavascript(
            "(function(){" +
            "var m=document.querySelector(" +
            "'meta[name=\\\"viewport\\\"]'" +
            ");" +
            "if(!m){" +
            "m=document.createElement('meta');" +
            "m.name='viewport';" +
            "(document.head||document.documentElement)" +
            ".appendChild(m);" +
            "}" +
            "m.setAttribute(" +
            "'content'," +
            "'width=device-width, initial-scale=1.0, " +
            "minimum-scale=1.0, maximum-scale=1.0, " +
            "user-scalable=no'" +
            ");" +
            "})();",
            null
        );
    }


    private void installDownloadInterceptor(
        WebView view
    ) {
        if (
            view == null ||
            !config.optBoolean(
                "downloads",
                false
            )
        ) {
            return;
        }

        String javascript =
            "(function(){" +
            "if(window.__appforgeDownloadInterceptor)return;" +
            "window.__appforgeDownloadInterceptor=true;" +
            "document.addEventListener('click',function(e){" +
            "var n=e.target;" +
            "while(n&&n.tagName!=='A'){n=n.parentElement;}" +
            "if(!n||!n.href)return;" +
            "var h=n.href;" +
            "var p='';" +
            "try{p=(new URL(h)).pathname.toLowerCase();}" +
            "catch(x){p=h.toLowerCase();}" +
            "var ok=/\\.(pdf|zip|apk|aab|rar|7z|doc|docx|xls|xlsx|ppt|pptx|csv|txt)$/.test(p);" +
            "if(!ok)return;" +
            "e.preventDefault();" +
            "e.stopPropagation();" +
            "if(window.AppForgeDownloads){" +
            "window.AppForgeDownloads.download(h);" +
            "}" +
            "},true);" +
            "})();";

        view.evaluateJavascript(
            javascript,
            null
        );
    }

    private boolean handlePotentialDownload(
        String url
    ) {
        if (
            !config.optBoolean(
                "downloads",
                false
            )
        ) {
            return false;
        }

        if (
            url == null ||
            url.trim().isEmpty()
        ) {
            return false;
        }

        String path;

        try {
            path =
                Uri.parse(url)
                    .getPath();

        } catch (Throwable ignored) {
            path =
                url;
        }

        if (path == null) {
            path =
                url;
        }

        String lower =
            path
                .toLowerCase()
                .trim();

        boolean downloadable =
            lower.endsWith(".pdf") ||
            lower.endsWith(".zip") ||
            lower.endsWith(".apk") ||
            lower.endsWith(".aab") ||
            lower.endsWith(".rar") ||
            lower.endsWith(".7z") ||
            lower.endsWith(".doc") ||
            lower.endsWith(".docx") ||
            lower.endsWith(".xls") ||
            lower.endsWith(".xlsx") ||
            lower.endsWith(".ppt") ||
            lower.endsWith(".pptx") ||
            lower.endsWith(".csv") ||
            lower.endsWith(".txt");

        if (!downloadable) {
            return false;
        }

        String userAgent =
            webView != null
                ? webView
                    .getSettings()
                    .getUserAgentString()
                : "";

        enqueueDownload(
            url,
            userAgent,
            null,
            null
        );

        return true;
    }

    private void enqueueDownload(
        String url,
        String userAgent,
        String contentDisposition,
        String mimeType
    ) {
        if (documents == null || !documents.allowHttpDownload()) return;
        if (
            url == null ||
            !(
                url.startsWith("https://") ||
                url.startsWith("http://")
            )
        ) {
            Toast.makeText(
                this,
                "Bu indirme bağlantısı desteklenmiyor.",
                Toast.LENGTH_SHORT
            ).show();

            return;
        }

        try {
            String fileName =
                URLUtil.guessFileName(
                    url,
                    contentDisposition,
                    mimeType
                );

            DownloadManager.Request request =
                new DownloadManager.Request(
                    Uri.parse(url)
                );

            fileName = AppForgeDocuments.safeDownloadName(fileName);
            request.setTitle(fileName);

            request.setDescription(
                "Dosya indiriliyor..."
            );

            request.setAllowedOverMetered(
                true
            );

            request.setAllowedOverRoaming(
                true
            );

            request.setNotificationVisibility(
                DownloadManager.Request
                    .VISIBILITY_VISIBLE_NOTIFY_COMPLETED
            );

            if (
                mimeType != null &&
                !mimeType.trim().isEmpty()
            ) {
                request.setMimeType(
                    mimeType
                );
            }

            if (
                userAgent != null &&
                !userAgent.trim().isEmpty()
            ) {
                request.addRequestHeader(
                    "User-Agent",
                    userAgent
                );
            }

            String cookies =
                CookieManager
                    .getInstance()
                    .getCookie(url);

            if (
                cookies != null &&
                !cookies.trim().isEmpty()
            ) {
                request.addRequestHeader(
                    "Cookie",
                    cookies
                );
            }

            String referer =
                webView != null
                    ? webView.getUrl()
                    : null;

            if (
                referer != null &&
                (
                    referer.startsWith("https://") ||
                    referer.startsWith("http://")
                )
            ) {
                request.addRequestHeader(
                    "Referer",
                    referer
                );
            }

            if (
                Build.VERSION.SDK_INT >=
                Build.VERSION_CODES.Q
            ) {
                request.setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    fileName
                );
            } else {
                /*
                 * Android 8/9:
                 * Ek depolama izni istemeden uygulamanın
                 * harici Downloads klasörüne kaydet.
                 */
                request.setDestinationInExternalFilesDir(
                    this,
                    Environment.DIRECTORY_DOWNLOADS,
                    fileName
                );
            }

            DownloadManager manager =
                (DownloadManager)
                    getSystemService(
                        Context.DOWNLOAD_SERVICE
                    );

            if (manager == null) {
                throw new IllegalStateException(
                    "DownloadManager kullanılamıyor."
                );
            }

            manager.enqueue(
                request
            );

            Toast.makeText(
                this,
                "İndirme başlatıldı: " + fileName,
                Toast.LENGTH_SHORT
            ).show();

        } catch (Throwable error) {
            String reason =
                error.getMessage();

            Toast.makeText(
                this,
                "İndirme hatası: " +
                error.getClass()
                    .getSimpleName() +
                (
                    reason != null
                    ? " • " + reason
                    : ""
                ),
                Toast.LENGTH_LONG
            ).show();
        }
    }

    private void loadStartPage() { startAfterLanPermission(false); }

    private void loadStartPageUnchecked() {
        requestConfiguredPermissions();
        String sourceMode =
            config.optString(
                "sourceMode",
                "LOCAL"
            );

        if (
            "URL".equalsIgnoreCase(
                sourceMode
            )
        ) {
            String url =
                config.optString(
                    "webUrl",
                    ""
                );

            Uri remote = Uri.parse(url);
            String scheme = remote.getScheme();

            if (
                "https".equalsIgnoreCase(scheme) ||
                "http".equalsIgnoreCase(scheme)
            ) {
                webView.loadUrl(url);
                return;
            }
        }

        if (
            "LOCAL".equalsIgnoreCase(sourceMode) &&
            config.optBoolean("assetHttpsEnabled", false)
        ) {
            webView.loadUrl(AppForgeLocalAssets.START_URL);
            return;
        }

        webView.loadUrl(
            "file:///android_asset/site/index.html"
        );
    }

    private void addSplash(
        FrameLayout root
    ) {
        FrameLayout splash =
            new FrameLayout(this);

        splash.setBackgroundColor(
            parseColor(
                config.optString(
                    "backgroundColor",
                    "#07101F"
                ),
                Color.BLACK
            )
        );

        LinearLayout content =
            new LinearLayout(this);

        content.setOrientation(
            LinearLayout.VERTICAL
        );

        content.setGravity(
            Gravity.CENTER
        );

        if (
            config.optBoolean(
                "hasCustomIcon",
                false
            )
        ) {
            try {
                ImageView icon =
                    new ImageView(this);

                icon.setImageDrawable(
                    getApplicationInfo()
                        .loadIcon(
                            getPackageManager()
                        )
                );

                icon.setScaleType(
                    ImageView.ScaleType.FIT_CENTER
                );

                LinearLayout.LayoutParams iconParams =
                    new LinearLayout.LayoutParams(
                        dp(112),
                        dp(112)
                    );

                iconParams.bottomMargin =
                    dp(20);

                content.addView(
                    icon,
                    iconParams
                );

            } catch (
                Throwable ignored
            ) {
            }
        }

        String splashText =
            config.optString(
                "splashText",
                ""
            ).trim();

        if (
            splashText.isEmpty()
        ) {
            splashText =
                config.optString(
                    "appName",
                    "AppForge App"
                );
        }

        if (
            !splashText.isEmpty()
        ) {
            TextView title =
                new TextView(this);

            title.setText(
                splashText
            );

            title.setTextColor(
                Color.WHITE
            );

            title.setTextSize(
                21f
            );

            title.setGravity(
                Gravity.CENTER
            );

            title.setPadding(
                dp(20),
                dp(8),
                dp(20),
                dp(8)
            );

            content.addView(
                title,
                new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            );
        }

        FrameLayout.LayoutParams contentParams =
            new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            );

        contentParams.gravity =
            Gravity.CENTER;

        splash.addView(
            content,
            contentParams
        );

        root.addView(
            splash,
            new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        );

        splashView =
            splash;

        splashStartedAt =
            System.currentTimeMillis();
    }

    private void hideSplash() {
        final View current =
            splashView;

        if (
            current == null
        ) {
            return;
        }

        long elapsed =
            System.currentTimeMillis()
                - splashStartedAt;

        long minimum =
            450L;

        if (
            elapsed < minimum
        ) {
            current.postDelayed(
                this::hideSplash,
                minimum - elapsed
            );

            return;
        }

        splashView =
            null;

        current.setClickable(
            false
        );

        current.setFocusable(
            false
        );

        if (
            current.getParent()
            instanceof android.view.ViewGroup
        ) {
            ((android.view.ViewGroup)
                current.getParent())
                .removeView(
                    current
                );
        }
    }

    private int dp(
        int value
    ) {
        return Math.round(
            value *
            getResources()
                .getDisplayMetrics()
                .density
        );
    }

    private void addWatermark(
        FrameLayout root
    ) {
        TextView watermark =
            new TextView(this);

        watermark.setText(
            "Built with AppForge"
        );

        watermark.setTextColor(
            Color.WHITE
        );

        watermark.setBackgroundColor(
            0xAA111827
        );

        watermark.setPadding(
            24,
            12,
            24,
            12
        );

        FrameLayout.LayoutParams params =
            new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            );

        params.gravity =
            Gravity.BOTTOM
                | Gravity.END;

        params.setMargins(
            16,
            16,
            16,
            32
        );

        root.addView(
            watermark,
            params
        );
    }

    private void cleanupCameraCapture() {
        if (
            cameraCaptureUri == null
        ) {
            return;
        }

        try {
            getContentResolver()
                .delete(
                    cameraCaptureUri,
                    null,
                    null
                );
        } catch (
            Throwable ignored
        ) {
        }

        cameraCaptureUri =
            null;
    }

    @Override
    protected void onNewIntent(
        Intent intent
    ) {
        super.onNewIntent(
            intent
        );

        setIntent(
            intent
        );

        captureDeepLink(
            intent
        );

        deliverPendingDeepLink(
            webView
        );
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("appforge.lanAttempted", lanAttempted);
        super.onSaveInstanceState(state);
    }

    @Override
    public void onRequestPermissionsResult(
        int requestCode,
        String[] permissions,
        int[] grantResults
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        );

        if (requestCode == LAN_REQUEST) {
            lanRequestInFlight = false;
            if (lanGranted()) startAfterLanPermission(false); else showLanDenied();
            return;
        }

        if (
            requestCode !=
                APP_PERMISSION_REQUEST
        ) {
            return;
        }

        appPermissionRequestInFlight =
            false;

        resolvePendingGeolocation();
    }

    @Override
    protected void onActivityResult(
        int requestCode,
        int resultCode,
        Intent data
    ) {
        super.onActivityResult(
            requestCode,
            resultCode,
            data
        );

        if (documents != null && documents.activityResult(requestCode, resultCode, data)) return;

        if (
            requestCode !=
            FILE_CHOOSER_REQUEST
        ) {
            return;
        }

        ValueCallback<Uri[]> callback =
            fileChooserCallback;

        fileChooserCallback =
            null;

        if (
            callback == null
        ) {
            return;
        }

        Uri[] result;

        boolean cameraResult =
            resultCode ==
                RESULT_OK &&
            cameraCaptureUri != null &&
            (
                data == null ||
                data.getData() == null
            );

        if (
            cameraResult
        ) {
            result =
                new Uri[] {
                    cameraCaptureUri
                };

            cameraCaptureUri =
                null;

        } else {
            result =
                WebChromeClient
                    .FileChooserParams
                    .parseResult(
                        resultCode,
                        data
                    );

            cleanupCameraCapture();
        }

        callback.onReceiveValue(
            result
        );
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumeLanPermission();
        if (documents != null) documents.resume();

        if (config != null) {
            getWindow()
                .getDecorView()
                .post(
                    this::applyAppForgeSystemBarMode
                );
        }
    }

    @Override
    public void onWindowFocusChanged(
        boolean hasFocus
    ) {
        super.onWindowFocusChanged(
            hasFocus
        );

        if (
            hasFocus &&
            config != null
        ) {
            getWindow()
                .getDecorView()
                .post(
                    this::applyAppForgeSystemBarMode
                );
        }
    }

    @Override
    public void onBackPressed() {
        if (
            webView != null
            && webView.canGoBack()
        ) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override protected void onPause() {
        if (documents != null) documents.pause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (documents != null) documents.close();
        if (pdfReader != null) pdfReader.close();
        if (
            webView != null
        ) {
            webView.destroy();
        }

        super.onDestroy();
    }

    private void applyAppForgeSystemBarInsets() {
        final android.view.View content =
            getWindow()
                .getDecorView()
                .findViewById(
                    android.R.id.content
                );

        if (content == null) {
            return;
        }

        if (
            config.optBoolean(
                "fullscreen",
                false
            )
        ) {
            content.setPadding(
                0,
                0,
                0,
                0
            );
            return;
        }

        // Before API30 the normal window decor already fits system bars.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        final int baseLeft =
            content.getPaddingLeft();
        final int baseTop =
            content.getPaddingTop();
        final int baseRight =
            content.getPaddingRight();
        final int baseBottom =
            content.getPaddingBottom();

        content.setOnApplyWindowInsetsListener(
            (
                view,
                insets
            ) -> {
                if (insets == null) {
                    return null;
                }

                int left;
                int top;
                int right;
                int bottom;

                if (
                    Build.VERSION.SDK_INT >=
                        Build.VERSION_CODES.R
                ) {
                    android.graphics.Insets bars =
                        insets.getInsetsIgnoringVisibility(
                            android.view.WindowInsets.Type.systemBars()
                            | android.view.WindowInsets.Type.displayCutout()
                        );
                    android.graphics.Insets ime = insets.getInsets(android.view.WindowInsets.Type.ime());

                    left = Math.max(bars.left, ime.left);
                    top = Math.max(bars.top, ime.top);
                    right = Math.max(bars.right, ime.right);
                    bottom = Math.max(bars.bottom, ime.bottom);
                } else {
                    left =
                        insets.getSystemWindowInsetLeft();
                    top =
                        insets.getSystemWindowInsetTop();
                    right =
                        insets.getSystemWindowInsetRight();
                    bottom =
                        insets.getSystemWindowInsetBottom();
                }

                view.setPadding(
                    baseLeft + left,
                    baseTop + top,
                    baseRight + right,
                    baseBottom + bottom
                );

                return insets;
            }
        );

        content.requestApplyInsets();
    }

}
