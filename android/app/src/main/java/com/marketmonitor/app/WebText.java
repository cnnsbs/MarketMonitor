package com.marketmonitor.app;
import android.content.Context;
import android.os.*;
import android.webkit.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/** 화면에 보이지 않는 WebView로 페이지의 글자를 읽습니다. 작업 스레드에서만 호출하세요. */
final class WebText {
    static String read(Context c,String url)throws Exception{
        Handler ui=new Handler(Looper.getMainLooper());CountDownLatch done=new CountDownLatch(1);
        AtomicReference<String> text=new AtomicReference<>("");AtomicReference<WebView> view=new AtomicReference<>();
        ui.post(()->{try{
            WebView w=new WebView(c);view.set(w);w.getSettings().setJavaScriptEnabled(true);w.getSettings().setDomStorageEnabled(true);w.setWebViewClient(new WebViewClient());w.loadUrl(url);
            ui.postDelayed(new Runnable(){public void run(){
                if(done.getCount()==0)return;
                w.evaluateJavascript("document.body?document.body.innerText:''",v->{
                    try{String s=new org.json.JSONArray("["+v+"]").optString(0);text.set(s);if(Market.krxPrice(s)>0)done.countDown();}catch(Exception ignored){}
                });
                ui.postDelayed(this,1000);
            }},1500);
        }catch(Throwable e){done.countDown();}});
        try{done.await(25,TimeUnit.SECONDS);}finally{done.countDown();ui.post(()->{WebView w=view.get();if(w!=null){w.stopLoading();w.destroy();}});}
        return text.get();
    }
}
