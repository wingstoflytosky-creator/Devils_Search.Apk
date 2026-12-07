package com.devilsbookmark.search;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.webkit.*;
import android.graphics.Color;
import android.widget.FrameLayout;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import androidx.webkit.JavaScriptReplyProxy;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import java.util.Collections;
import java.util.concurrent.*;
import org.json.*;

public class MainActivity extends Activity {
    private static final String ORIGIN = "https://search.devilsbookmark.com";
    private final ThreadPoolExecutor work = new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(1));
    private WebView web;
    private volatile boolean closed = false;

    private boolean trusted(Uri uri) {
        return uri != null && "https".equals(uri.getScheme()) && "search.devilsbookmark.com".equals(uri.getHost()) && (uri.getPort()==-1 || uri.getPort()==443) && uri.getUserInfo()==null;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(12,12,19));
        getWindow().setNavigationBarColor(Color.rgb(12,12,19));
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(9,9,13));
        web = new WebView(this); root.addView(web); setContentView(root);
        ViewCompat.setOnApplyWindowInsetsListener(root,(v,insets)->{
            androidx.core.graphics.Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;
        });
        WebView.setWebContentsDebuggingEnabled(false);
        web.setBackgroundColor(Color.rgb(9,9,13));
        WebSettings settings=web.getSettings();
        settings.setJavaScriptEnabled(true); settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false); settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){
                Uri uri=req.getUrl();
                if(trusted(uri))return false;
                if(req.isForMainFrame()&&req.hasGesture()&&("https".equals(uri.getScheme())||"http".equals(uri.getScheme()))){
                    try{startActivity(new Intent(Intent.ACTION_VIEW,uri));}catch(Exception ignored){}
                }
                return true;
            }
        });
        web.setDownloadListener((url,ua,disposition,mime,size)->{
            if(url.startsWith("https://"))try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception ignored){}
            else android.widget.Toast.makeText(this,"Use the browser for this file download in the preview.",android.widget.Toast.LENGTH_LONG).show();
        });
        if(WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)){
            WebViewCompat.addWebMessageListener(web,"DevilsNative",Collections.singleton(ORIGIN),(view,message,sourceOrigin,isMainFrame,reply)->{
                if(closed||!isMainFrame||!trusted(sourceOrigin)||!trusted(Uri.parse(view.getUrl()==null?"":view.getUrl())))return;
                String raw=message.getData();if(raw==null||raw.length()>2048)return;
                try{
                    JSONObject req=new JSONObject(raw);
                    String id=req.optString("id"),type=req.optString("type");
                    if(!id.matches("[A-Za-z0-9-]{1,80}"))return;
                    if(type.equals("ping")){
                        reply.postMessage(new JSONObject().put("id",id).put("ready",true).put("mobile",true).put("version",1).toString());return;
                    }
                    if(!type.equals("search"))return;
                    String q=req.optString("query").trim();
                    if(q.isEmpty()||q.length()>300)return;
                    String kind=req.optString("kind","general");
                    if(!java.util.Arrays.asList("news","general","office","verification").contains(kind))kind="general";
                    final String k=kind;
                    final int days=Math.max(1,Math.min(30,req.optInt("days",7)));
                    try{work.execute(()->{
                        JSONArray rows=Research.search(q,k,days);
                        runOnUiThread(()->{if(!closed&&web!=null&&trusted(Uri.parse(web.getUrl()==null?"":web.getUrl())))send(reply,id,rows);});
                    });}catch(RejectedExecutionException e){send(reply,id,new JSONArray());}
                }catch(Exception ignored){}
            });
        }
        web.loadUrl(ORIGIN+"/");
    }
    private void send(JavaScriptReplyProxy reply,String id,JSONArray rows){
        try{reply.postMessage(new JSONObject().put("id",id).put("rows",rows).toString());}catch(Exception ignored){}
    }
    @Override public void onBackPressed(){if(web!=null&&web.canGoBack())web.goBack();else super.onBackPressed();}
    @Override protected void onDestroy(){closed=true;work.shutdownNow();if(web!=null){web.stopLoading();web.destroy();web=null;}super.onDestroy();}
}
