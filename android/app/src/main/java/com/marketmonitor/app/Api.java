package com.marketmonitor.app;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

final class Api {
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("market",Context.MODE_PRIVATE);}
    static String base(Context c){return prefs(c).getString("url","").replaceAll("/+$","");}
    static JSONObject call(Context c,String method,String path,JSONObject body)throws Exception{
        String base=base(c);
        if(!base.startsWith("https://"))throw new IOException("HTTPS 서버 주소를 설정하세요");
        HttpURLConnection conn=(HttpURLConnection)new URL(base+path).openConnection();
        try{
            conn.setConnectTimeout(12000);conn.setReadTimeout(20000);conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod(method);conn.setRequestProperty("Authorization","Bearer "+prefs(c).getString("token",""));
            conn.setRequestProperty("Accept","application/json");
            if(body!=null){conn.setDoOutput(true);conn.setRequestProperty("Content-Type","application/json");try(OutputStream out=conn.getOutputStream()){out.write(body.toString().getBytes(StandardCharsets.UTF_8));}}
            int code=conn.getResponseCode();
            InputStream stream=code<400?conn.getInputStream():conn.getErrorStream();
            String msg="";
            if(stream!=null){try(InputStream in=stream;ByteArrayOutputStream buf=new ByteArrayOutputStream()){byte[] bytes=new byte[8192];int n;while((n=in.read(bytes))!=-1)buf.write(bytes,0,n);msg=buf.toString("UTF-8");}}
            if(code<200||code>=300){String detail;try{detail=new JSONObject(msg).optString("detail",msg);}catch(Exception e){detail=msg;}throw new IOException("HTTP "+code+" "+detail);}
            return new JSONObject(msg);
        } finally {conn.disconnect();}
    }
    static JSONObject json(Object... kv){JSONObject o=new JSONObject();try{for(int i=0;i<kv.length;i+=2)o.put(String.valueOf(kv[i]),kv[i+1]);}catch(JSONException e){throw new IllegalArgumentException(e);}return o;}
}
