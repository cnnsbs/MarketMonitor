package com.marketmonitor.app;
import android.content.Context;
import androidx.work.*;
import org.json.JSONObject;
import java.time.LocalDateTime;

public class SyncWorker extends Worker {
    private static final Object LOCK=new Object();
    public SyncWorker(Context c,WorkerParameters p){super(c,p);}
    static Engine engine(Context c)throws Exception{
        Store store=new Store(c.getFilesDir());String key=store.load().getJSONObject("settings").optString("gold_key");
        return new Engine(store,new Market(Market::download,url->WebText.read(c,url),key));
    }
    @Override public Result doWork(){synchronized(LOCK){
        Context c=getApplicationContext();
        try{
            Engine engine=engine(c);LocalDateTime slot=Scheduler.due(engine.store.load(),LocalDateTime.now());
            if(slot==null)return Result.success();
            Engine.Outcome out=engine.run();
            boolean retry=out.ok==0&&out.failed>0&&getRunAttemptCount()<4;
            if(!retry)engine.finish(slot,out);
            for(JSONObject e:out.events)Notifications.show(c,e.optString("id"),e.optString("title"),e.optString("body"));
            return retry?Result.retry():Result.success();
        }catch(Exception e){android.util.Log.e("MarketMonitor","check",e);return getRunAttemptCount()<4?Result.retry():Result.failure();}
    }}
}
