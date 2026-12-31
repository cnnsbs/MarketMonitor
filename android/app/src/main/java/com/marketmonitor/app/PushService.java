package com.marketmonitor.app;
import com.google.firebase.messaging.*;
public class PushService extends FirebaseMessagingService {
    @Override public void onNewToken(String token){
        Api.prefs(this).edit().putString("fcm_token",token).putBoolean("fcm_registered",false).apply();
    }
    @Override public void onMessageReceived(RemoteMessage m){
        RemoteMessage.Notification n=m.getNotification();
        if(n!=null)Notifications.show(this,m.getData().getOrDefault("event_id",m.getMessageId()==null?"push":m.getMessageId()),n.getTitle(),n.getBody());
    }
}
