package id.polressingkawang.buser;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.ViewGroup;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class MainActivity extends Activity {

    private static final int FILE_CHOOSER_REQUEST_CODE = 1001;
    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#0B1C36"));

        webView = new WebView(this);
        webView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));
        root.addView(webView);
        setContentView(root);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccessFromFileURLs(true);
        settings.setAllowUniversalAccessFromFileURLs(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);

        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme();
                if (scheme == null) return false;
                if (scheme.equals("file")) {
                    return false; // stay inside WebView for index.html <-> lpa.html <-> lpb.html
                }
                if (scheme.equals("http") || scheme.equals("https")) {
                    Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                    try {
                        startActivity(intent);
                    } catch (Exception ignored) {}
                    return true;
                }
                if (scheme.equals("whatsapp") || scheme.equals("mailto") || scheme.equals("tel")) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    } catch (Exception e) {
                        Toast.makeText(MainActivity.this, "Aplikasi tidak ditemukan", Toast.LENGTH_SHORT).show();
                    }
                    return true;
                }
                return false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                injectDownloadInterceptor();
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView webView,
                                             ValueCallback<Uri[]> filePathCallback,
                                             FileChooserParams fileChooserParams) {
                if (MainActivity.this.filePathCallback != null) {
                    MainActivity.this.filePathCallback.onReceiveValue(null);
                }
                MainActivity.this.filePathCallback = filePathCallback;

                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                String[] mimeTypes = {"image/*", "application/pdf", "text/plain"};
                intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);

                try {
                    startActivityForResult(
                            Intent.createChooser(intent, "Pilih Foto / PDF"),
                            FILE_CHOOSER_REQUEST_CODE
                    );
                } catch (Exception e) {
                    MainActivity.this.filePathCallback = null;
                    Toast.makeText(MainActivity.this, "Gagal membuka pemilih file", Toast.LENGTH_SHORT).show();
                    return false;
                }
                return true;
            }
        });

        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                        String mimeType, long contentLength) {
                if (url.startsWith("data:")) {
                    handleDataUrl(url, mimeType, "laporan_buser");
                } else if (url.startsWith("blob:")) {
                    String js = "javascript:(function(){fetch('" + url + "').then(r=>r.blob()).then(b=>{"
                            + "var fr=new FileReader();fr.onloadend=function(){"
                            + "AndroidBridge.saveFile(fr.result, 'laporan_buser', b.type||'application/octet-stream');"
                            + "};fr.readAsDataURL(b);});})();";
                    webView.evaluateJavascript(js, null);
                }
            }
        });

        webView.loadUrl("file:///android_asset/index.html");
    }

    private void injectDownloadInterceptor() {
        String js = "(function(){"
                + "if(window.__buserAndroidHooked) return;"
                + "window.__buserAndroidHooked = true;"
                + "var origClick = HTMLAnchorElement.prototype.click;"
                + "HTMLAnchorElement.prototype.click = function(){"
                + "  var href = this.getAttribute('href') || '';"
                + "  var dl = this.getAttribute('download') || this.download || '';"
                + "  if(dl && href.indexOf('blob:') === 0){"
                + "    fetch(href).then(function(r){return r.blob();}).then(function(blob){"
                + "      var reader = new FileReader();"
                + "      reader.onloadend = function(){"
                + "        AndroidBridge.saveFile(reader.result, dl, blob.type || 'application/octet-stream');"
                + "      };"
                + "      reader.readAsDataURL(blob);"
                + "    });"
                + "    return;"
                + "  }"
                + "  if(dl && href.indexOf('data:') === 0){"
                + "    AndroidBridge.saveFile(href, dl, '');"
                + "    return;"
                + "  }"
                + "  return origClick.apply(this, arguments);"
                + "};"
                + "})();";
        webView.evaluateJavascript(js, null);
    }

    private void handleDataUrl(String dataUrl, String mimeType, String filename) {
        int comma = dataUrl.indexOf(',');
        if (comma == -1) return;
        String header = dataUrl.substring(5, comma);
        String b64 = dataUrl.substring(comma + 1);
        if ((mimeType == null || mimeType.isEmpty()) && header.contains(";")) {
            mimeType = header.substring(0, header.indexOf(';'));
        }
        saveBytesToDownloads(Base64.decode(b64, Base64.DEFAULT), filename, mimeType);
    }

    private void saveBytesToDownloads(byte[] data, String filename, String mimeType) {
        try {
            if (filename == null || filename.trim().isEmpty()) {
                filename = "Laporan_BUSER_" + System.currentTimeMillis();
            }
            if (mimeType == null || mimeType.trim().isEmpty()) {
                mimeType = "application/octet-stream";
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentResolver resolver = getContentResolver();
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, filename);
                values.put(MediaStore.Downloads.MIME_TYPE, mimeType);
                values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (uri != null) {
                    try (OutputStream out = resolver.openOutputStream(uri)) {
                        if (out != null) out.write(data);
                    }
                }
            } else {
                File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                if (!dir.exists()) dir.mkdirs();
                File outFile = new File(dir, filename);
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    fos.write(data);
                }
            }
            final String savedName = filename;
            runOnUiThread(() -> Toast.makeText(
                    MainActivity.this,
                    "Tersimpan di Downloads: " + savedName,
                    Toast.LENGTH_LONG
            ).show());
        } catch (Exception e) {
            runOnUiThread(() -> Toast.makeText(
                    MainActivity.this,
                    "Gagal menyimpan file: " + e.getMessage(),
                    Toast.LENGTH_LONG
            ).show());
        }
    }

    public class AndroidBridge {
        @JavascriptInterface
        public void saveFile(String dataUrl, String filename, String mimeType) {
            handleDataUrl(dataUrl, mimeType, filename);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_CHOOSER_REQUEST_CODE) {
            if (filePathCallback == null) return;
            Uri[] results = null;
            if (resultCode == Activity.RESULT_OK && data != null) {
                String dataString = data.getDataString();
                if (dataString != null) {
                    results = new Uri[]{Uri.parse(dataString)};
                }
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
