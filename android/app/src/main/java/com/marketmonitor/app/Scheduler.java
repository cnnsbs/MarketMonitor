package com.marketmonitor.app;
import android.app.*;
import android.content.*;
import android.os.Build;
import androidx.work.*;
import org.json.*;
import java.time.*;
import java.util.concurrent.TimeUnit;

/** 매일 정한 시각의 확인을 예약합니다. 알람이 누락돼도 6시간마다 밀린 확인을 찾아 실행합니다. */
final class Scheduler {
    static LocalDateTime previous(LocalDateTime now,int hour,int minute){LocalDateTime t=now.toLocalDate().atTime(hour,minute);return t.isAfter(now)?t.minusDays(1):t;}
    static LocalDateTime next(LocalDateTime now,int hour,int minute){return previous(now,hour,minute).plusDays(1);}
    /** 아직 처리하지 않은 예약 시각. 없으면 null. */
    static LocalDateTime due(JSONObject state,LocalDateTime now)throws JSONException{
        JSONObject s=state.getJSONObject("settings");LocalDateTime p=previous(now,s.optInt("hour",8),s.optInt("minute",0));
        LocalDateTime last=LocalDateTime.parse(state.getString("last_slot"));
        // 시계가 과거로 바뀐 경우에도 멈추지 않게 합니다.
        return last.isBefore(p)||last.isAfter(now.plusDays(1))?p:null;
    }
    static void schedule(Context c){
        try{
            JSONObject s=new Store(c.getFilesDir()).load().getJSONObject("settings");
            long at=next(LocalDateTime.now(),s.optInt("hour",8),s.optInt("minute",0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            PendingIntent p=PendingIntent.getBroadcast(c,1,new Intent(c,CheckReceiver.class).setAction("com.marketmonitor.app.CHECK"),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            c.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,p);
        }catch(Exception e){android.util.Log.e("MarketMonitor","schedule",e);}
        WorkManager.getInstance(c).enqueueUniquePeriodicWork("market_safety",ExistingPeriodicWorkPolicy.KEEP,new PeriodicWorkRequest.Builder(SyncWorker.class,6,TimeUnit.HOURS).setConstraints(network()).build());
    }
    static Constraints network(){return new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();}
    static void check(Context c){
        OneTimeWorkRequest.Builder b=new OneTimeWorkRequest.Builder(SyncWorker.class).setConstraints(network());
        if(Build.VERSION.SDK_INT>=31)b.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST);
        WorkManager.getInstance(c).enqueueUniqueWork("market_check",ExistingWorkPolicy.KEEP,b.build());
    }
}
