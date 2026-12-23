package solutions.concilio.campus;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.print.PrintManager;
import android.util.Base64;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.util.Arrays;

/** The school website owns authentication, permissions, data and session rotation. */
public final class CampusActivity extends Activity {
    private static final String SITE = "https://campus.concilio.solutions";
    private static final String ASSETS = "https://appassets.androidplatform.net";
    private static final String HOME = ASSETS + "/index.html";
    private static final int PICK = 10, SAVE = 11, AUDIO = 12, NOTIFY = 13;
    private WebView web;
    private ProgressBar loading;
    private LinearLayout toolbar;
    private ValueCallback<Uri[]> upload;
    private PermissionRequest audio;
    private WebMessagePort channel;
    private byte[] pendingSave;
    private boolean failed;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(18,63,53));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        toolbar = new LinearLayout(this);
        action("‹ Back", v -> back());
        action("Portals", v -> home());
        action("Refresh", v -> confirmRefresh());
        action("More ⋮", v -> menu());
        toolbar.setVisibility(View.GONE);
        root.addView(toolbar, -1, dp(48));
        loading = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        root.addView(loading, -1, dp(3));
        web = new WebView(this);
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setUserAgentString(settings.getUserAgentString() + " ConcilioCampus/1.1");
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new Pages());
        web.setWebChromeClient(new Chrome());
        web.setDownloadListener((url, agent, disposition, mime, size) -> external(Uri.parse(url)));
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::back);
        }
        open(getIntent());
    }

    /** A tapped message opens its own page; only a path on our site is accepted. */
    private void open(Intent intent) {
        String path = intent == null ? null : intent.getStringExtra(Messages.PATH);
        if (path != null && path.matches("/[a-z][a-z/-]*")) web.loadUrl(SITE + path);
        else home();
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.hasExtra(Messages.PATH)) { setIntent(intent); open(intent); }
    }

    /** The signed-in page hands over, or withdraws, the key that fetches this person's messages. */
    private void messages(JSONObject request) throws Exception {
        if (request.optBoolean("off")) { Messages.stop(this); return; }
        if (request.optBoolean("check")) { Messages.checkNow(this); return; }
        String url = request.getString("url");
        if (!Messages.FEED.equals(url)) return;
        Messages.start(this, url, request.getString("token"), request.getLong("after"));
        if (android.os.Build.VERSION.SDK_INT >= 33 && Messages.askOnce(this) &&
            checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, NOTIFY);
    }

    /**
     * Payment opens in the phone's browser. Bank verification windows and UPI apps are not
     * dependable inside an embedded page, and a payment is the wrong thing to have stop half way.
     */
    private void pay(String path) {
        if (path.matches("/pay/[A-Za-z0-9%_-]+#key=[A-Za-z0-9._-]+")) external(Uri.parse(SITE + path + "&app=1"));
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private void action(String title, View.OnClickListener handler) {
        TextView item = new TextView(this);
        item.setText(title);
        item.setTextColor(Color.WHITE);
        item.setTextSize(14);
        item.setGravity(Gravity.CENTER);
        item.setOnClickListener(handler);
        item.setFocusable(true);
        toolbar.addView(item, new LinearLayout.LayoutParams(0, -1, 1));
    }
    private boolean campus(String url) { return url != null && url.startsWith(SITE + "/"); }
    private void home() { web.loadUrl(HOME); }
    private void back() {
        if (HOME.equals(web.getUrl())) finish();
        else if (web.canGoBack()) web.goBack();
        else home();
    }
    @Override public void onBackPressed() { back(); }
    private void confirmRefresh() {
        new AlertDialog.Builder(this).setMessage("Reload from Campus? Unsaved changes will be lost.")
            .setPositiveButton("Reload", (d,i) -> web.reload()).setNegativeButton("Cancel", null).show();
    }
    private void menu() {
        new AlertDialog.Builder(this).setItems(new String[]{"Print or save as PDF","Open in browser"},
            (d,i) -> { if (i == 0) printPage(); else if (campus(web.getUrl())) external(Uri.parse(web.getUrl())); }).show();
    }
    private void printPage() {
        if (campus(web.getUrl())) getSystemService(PrintManager.class).print("Campus", web.createPrintDocumentAdapter("Campus"), null);
    }
    private void tell(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
    private void external(Uri uri) {
        if (!Arrays.asList("https","tel","mailto","upi").contains(uri.getScheme())) {
            tell("Use Open in browser for this link."); return;
        }
        try { startActivity(new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)); }
        catch (Exception e) { tell("No available app can open this link."); }
    }

    private final class Pages extends WebViewClient {
        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
            Uri url = req.getUrl();
            if (!ASSETS.equals(url.getScheme()+"://"+url.getAuthority())) return null;
            String file = url.getLastPathSegment();
            if (file != null && file.matches("index\\.html|icon-(180|192|512)\\.png|app\\.webmanifest")) {
                String type = file.endsWith("png") ? "image/png" : file.endsWith("html") ? "text/html" : "application/manifest+json";
                try { return new WebResourceResponse(type, "UTF-8", getAssets().open(file)); }
                catch (IOException ignored) { }
            }
            return new WebResourceResponse("text/plain","UTF-8",null);
        }
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            Uri uri = req.getUrl();
            if (!req.isForMainFrame()) {
                if ("upi".equals(uri.getScheme()) && req.hasGesture()) { external(uri); return true; }
                return false;
            }
            String url = uri.toString();
            if (HOME.equals(url)) return false;
            if (url.startsWith(ASSETS + "/")) {
                view.loadUrl(SITE + url.substring(ASSETS.length()));
                return true;
            }
            if (url.equals(SITE + "/campus/index.html")) { home(); return true; }
            if (campus(url)) return false;
            if (req.hasGesture()) external(uri);
            else tell("Open this page in your browser to continue.");
            return true;
        }
        @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
            if (audio != null) { audio.deny(); audio = null; }
            if (upload != null) { upload.onReceiveValue(null); upload = null; }
            failed = false;
            if (channel != null) { channel.close(); channel = null; }
            toolbar.setVisibility(HOME.equals(url) ? View.GONE : View.VISIBLE);
        }
        @Override public void onPageFinished(WebView view, String url) {
            if (HOME.equals(url) || (campus(url) && Arrays.asList("/login", "/provider/login").contains(Uri.parse(url).getPath()))) {
                web.clearHistory();
            }
            if (!failed && campus(url) && url.equals(web.getUrl())) connectDocuments();
            if (campus(url) && Arrays.asList("/login", "/provider/login").contains(Uri.parse(url).getPath())) {
                Messages.stop(CampusActivity.this);
            }
            CookieManager.getInstance().flush();
        }
        @Override public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError error) {
            if (!req.isForMainFrame() || failed || isFinishing()) return;
            failed = true;
            new AlertDialog.Builder(CampusActivity.this).setTitle("Campus is unavailable")
                .setMessage("Check your connection and try again. No changes were queued.")
                .setPositiveButton("Retry", (d,i) -> web.loadUrl(req.getUrl().toString()))
                .setNegativeButton("Portals", (d,i) -> home()).show();
        }
    }

    private final class Chrome extends WebChromeClient {
        @Override public void onProgressChanged(WebView view, int percent) {
            loading.setProgress(percent);
            loading.setVisibility(percent == 100 ? View.GONE : View.VISIBLE);
        }
        @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> result, FileChooserParams params) {
            if (!campus(view.getUrl())) return false;
            if (upload != null) upload.onReceiveValue(null);
            upload = result;
            try {
                Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                picker.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                startActivityForResult(picker, PICK);
            } catch (Exception e) { upload = null; result.onReceiveValue(null); tell("No file picker available."); }
            return true;
        }
        @Override public void onPermissionRequest(PermissionRequest request) {
            if (!campus(web.getUrl()) || !SITE.equals(request.getOrigin().getScheme() + "://" + request.getOrigin().getAuthority()) ||
                !Arrays.asList(request.getResources()).contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE) || audio != null) {
                request.deny(); return;
            }
            audio = request;
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) allowAudio();
            else requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, AUDIO);
        }
        @Override public void onPermissionRequestCanceled(PermissionRequest request) { if (audio == request) audio = null; }
    }
    private void allowAudio() {
        if (audio == null) return;
        if (campus(web.getUrl()) && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            audio.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
        else audio.deny();
        audio = null;
    }
    @Override public void onRequestPermissionsResult(int code, String[] names, int[] result) {
        if (code == AUDIO) allowAudio();
    }

    // Blob links are private to the renderer. Transfer only user-requested documents
    // through a port scoped to the first-party top frame. Android chooses the save path.
    private void connectDocuments() {
        if (channel != null) return;
        WebMessagePort[] ports = web.createWebMessageChannel();
        channel = ports[0];
        channel.setWebMessageCallback(new WebMessagePort.WebMessageCallback() {
            @Override public void onMessage(WebMessagePort port, WebMessage message) {
                if (port != channel || !campus(web.getUrl())) return;
                if ("print".equals(message.getData())) { printPage(); return; }
                if (message.getData() != null && message.getData().startsWith("{\"notify\":")) {
                    try { messages(new JSONObject(message.getData()).getJSONObject("notify")); } catch (Exception ignored) { }
                    return;
                }
                if (message.getData() != null && message.getData().startsWith("{\"pay\":")) {
                    try { pay(new JSONObject(message.getData()).getString("pay")); } catch (Exception ignored) { }
                    return;
                }
                if (pendingSave != null) return;
                try {
                    JSONObject file = new JSONObject(message.getData());
                    String data = file.getString("data");
                    if (data.length() > 16000000) throw new IOException();
                    pendingSave = Base64.decode(data, Base64.DEFAULT);
                    String name = file.getString("name").replaceAll("[^a-zA-Z0-9._ -]", "_");
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, name), SAVE);
                } catch (Exception e) { pendingSave = null; tell("Please use Open in browser for this download."); }
            }
        });
        web.evaluateJavascript("window.addEventListener('message',function init(e){"+
            "if(e.data!=='campus:documents'||!e.ports[0]||e.source)return;window.removeEventListener('message',init);"+
            "const port=e.ports[0];window.print=()=>port.postMessage('print');"+
            "window.campusNotify=m=>port.postMessage(JSON.stringify({notify:m}));window.campusPay=p=>port.postMessage(JSON.stringify({pay:p}));window.dispatchEvent(new Event('campus:app'));"+
            // The site's CSP disallows fetching blob: URLs. Capture the Blob synchronously
            // before exporters revoke its URL immediately after triggering the click.
            "const blobs=new Map(),create=URL.createObjectURL.bind(URL),revoke=URL.revokeObjectURL.bind(URL);"+
            "URL.createObjectURL=b=>{const url=create(b);if(b instanceof Blob)blobs.set(url,b);return url};"+
            "URL.revokeObjectURL=url=>{blobs.delete(String(url));revoke(url)};"+
            "const original=HTMLAnchorElement.prototype.click;"+
            "function save(a){if(!a.hasAttribute('download')||!a.href.startsWith('blob:'))return false;"+
            "const blob=blobs.get(a.href),name=a.download||'Campus';"+
            "if(!blob||blob.size>11500000){port.postMessage('error');return true}"+
            "const f=new FileReader();f.onload=()=>port.postMessage(JSON.stringify({name,data:f.result.split(',')[1]}));"+
            "f.onerror=()=>port.postMessage('error');f.readAsDataURL(blob);return true}"+
            "HTMLAnchorElement.prototype.click=function(){if(!save(this))original.call(this)};"+
            "document.addEventListener('click',ev=>{const a=ev.target.closest('a');if(a&&save(a))ev.preventDefault()},true)})",
            ignored -> { if (channel == ports[0]) web.postWebMessage(new WebMessage("campus:documents",new WebMessagePort[]{ports[1]}), Uri.parse(SITE)); });
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == PICK && upload != null) {
            Uri[] chosen = WebChromeClient.FileChooserParams.parseResult(result, data);
            if (chosen != null) for (Uri uri : chosen) if (uri == null || !"content".equals(uri.getScheme())) { chosen = null; break; }
            upload.onReceiveValue(campus(web.getUrl()) ? chosen : null);
            upload = null;
        }
        if (code == SAVE && pendingSave != null) {
            byte[] bytes = pendingSave;
            pendingSave = null;
            if (result != RESULT_OK || data == null || data.getData() == null) return;
            Uri destination = data.getData();
            new Thread(() -> {
                try (OutputStream stream = getContentResolver().openOutputStream(destination)) {
                    stream.write(bytes);
                    runOnUiThread(() -> tell("Document saved"));
                } catch (Exception e) { runOnUiThread(() -> tell("Could not save document")); }
            }).start();
        }
    }

    @Override protected void onDestroy() {
        if (channel != null) channel.close();
        if (upload != null) upload.onReceiveValue(null);
        web.destroy();
        super.onDestroy();
    }
}
