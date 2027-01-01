package com.marketmonitor.app;
import android.content.*;

/** 예약 알람, 재부팅, 앱 업데이트, 시간대 변경 때 호출됩니다. */
public class CheckReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){Scheduler.schedule(c);Scheduler.check(c);}
}
