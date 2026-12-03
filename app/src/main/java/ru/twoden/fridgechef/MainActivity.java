package ru.twoden.fridgechef;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.webkit.*;
import android.view.WindowInsets;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.label.ImageLabeling;
import com.google.mlkit.vision.label.ImageLabeler;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public class MainActivity extends Activity {
    private WebView web;
    private ValueCallback<Uri[]> chooser;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private ImageLabeler labeler;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        labeler = ImageLabeling.getClient(new ImageLabelerOptions.Builder().setConfidenceThreshold(0.45f).build());
        web = new WebView(this);
        web.setOnApplyWindowInsetsListener((v, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) { android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()); v.setPadding(bars.left,bars.top,bars.right,bars.bottom); }
            return insets;
        });
        setContentView(web);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true); settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false); settings.setAllowContentAccess(true);
        settings.setAllowFileAccessFromFileURLs(false); settings.setAllowUniversalAccessFromFileURLs(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return !r.getUrl().toString().startsWith("file:///android_asset/index.html"); }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (chooser != null) chooser.onReceiveValue(null);
                chooser = cb;
                try {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT); intent.setType("image/*"); intent.addCategory(Intent.CATEGORY_OPENABLE); intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
                    startActivityForResult(intent, 21); return true;
                } catch (Exception e) { chooser.onReceiveValue(null); chooser=null; return true; }
            }
        });
        web.addJavascriptInterface(new Scanner(), "LocalScanner");
        web.loadUrl("file:///android_asset/index.html");
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data) {
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode==21 && chooser!=null) {
            if(resultCode==RESULT_OK && data!=null && data.getClipData()!=null){
                android.content.ClipData clips=data.getClipData(); Uri[] uris=new Uri[clips.getItemCount()];
                for(int i=0;i<uris.length;i++) uris[i]=clips.getItemAt(i).getUri();
                chooser.onReceiveValue(uris);
            } else chooser.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode,data));
            chooser=null;
        }
    }
    private void respond(String token, JSONArray labels, String error) {
        runOnUiThread(() -> { if (!isFinishing() && web!=null) web.evaluateJavascript("window.scanResult("+JSONObject.quote(token)+","+labels.toString()+","+JSONObject.quote(error)+")",null); });
    }
    public class Scanner {
        @JavascriptInterface public void recognize(String token,String base64) {
            worker.execute(() -> {
                try {
                    if (base64.length()>5000000) throw new IllegalArgumentException("Фото слишком большое");
                    byte[] bytes=Base64.decode(base64,Base64.DEFAULT);
                    Bitmap bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length);
                    if(bitmap==null) throw new IllegalArgumentException("Не удалось прочитать фото");
                    labeler.process(InputImage.fromBitmap(bitmap,0)).addOnSuccessListener(items -> {
                        JSONArray out=new JSONArray();
                        for (com.google.mlkit.vision.label.ImageLabel item:items) { try { JSONObject o=new JSONObject(); o.put("name",item.getText()); o.put("confidence",item.getConfidence()); out.put(o); } catch(Exception ignored){} }
                        bitmap.recycle(); respond(token,out,"");
                    }).addOnFailureListener(e -> { bitmap.recycle(); respond(token,new JSONArray(),"Модель не смогла обработать фото"); });
                } catch(Exception e) { respond(token,new JSONArray(),"Не удалось обработать фото"); }
            });
        }
    }
    @Override protected void onDestroy() { if(chooser!=null) chooser.onReceiveValue(null); worker.shutdownNow(); if(labeler!=null) labeler.close(); if(web!=null){web.removeJavascriptInterface("LocalScanner");web.destroy();web=null;} super.onDestroy(); }
}
