package com.marketmonitor.app;
import android.content.Context;
import androidx.work.*;
import org.json.*;
import java.util.*;

public class SyncWorker extends Worker {
    public SyncWorker(Context c,WorkerParameters p){super(c,p);}
    @Override public Result doWork(){
        Context c=getApplicationContext();
        if(Api.base(c).isEmpty())return Result.success();
        try{
            String token=Api.prefs(c).getString("fcm_token","");
            if(!token.isEmpty()&&!Api.prefs(c).getBoolean("fcm_registered",false)){
                try{Api.call(c,"POST","/devices",Api.json("token",token));Api.prefs(c).edit().putBoolean("fcm_registered",true).apply();}catch(Exception ignored){}
            }
            JSONObject data=Api.call(c,"GET","/snapshot",null);
            JSONArray events=data.optJSONArray("events");
            if(events!=null){
                Set<String> seen=new HashSet<>(Api.prefs(c).getStringSet("seen",Collections.emptySet()));
                boolean first=!Api.prefs(c).getBoolean("sync_initialized",false);
                boolean push=data.optBoolean("push_configured")&&Api.prefs(c).getBoolean("fcm_registered",false);
                Set<String> next=new HashSet<>();
                for(int i=events.length()-1;i>=0;i--){JSONObject e=events.optJSONObject(i);if(e==null)continue;String id=e.optString("id");next.add(id);
                    if(!first&&!push&&!seen.contains(id)&&!e.optBoolean("read"))Notifications.show(c,id,e.optString("title"),e.optString("body"));
                }
                Api.prefs(c).edit().putStringSet("seen",next).putBoolean("sync_initialized",true).apply();
            }
            return Result.success();
        }catch(Exception e){return Result.retry();}
    }
}
