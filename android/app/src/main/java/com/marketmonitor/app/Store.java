package com.marketmonitor.app;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;

/** 관심 종목, 알림, 기록을 앱 전용 파일 하나에 저장합니다. */
final class Store {
    interface Edit{void apply(JSONObject state)throws Exception;}
    private static final Object LOCK=new Object();
    private final File file,charts;
    Store(File dir){file=new File(dir,"state.json");charts=new File(dir,"charts");}

    private File chart(String symbol){return new File(charts,Market.enc(symbol)+".csv");}
    /** 차트용 일봉은 종목별 파일에 따로 둡니다 (최근 5년). */
    void saveChart(String symbol,java.util.List<Market.Bar> bars)throws IOException{synchronized(LOCK){
        charts.mkdirs();LocalDate from=bars.get(bars.size()-1).date.minusYears(5).minusDays(7);StringBuilder b=new StringBuilder();
        for(Market.Bar x:bars)if(!x.date.isBefore(from))b.append(x.date).append(',').append(x.open).append(',').append(x.high).append(',').append(x.low).append(',').append(x.close).append('\n');
        replace(chart(symbol),b.toString());
    }}
    java.util.List<Market.Bar> loadChart(String symbol){synchronized(LOCK){
        java.util.List<Market.Bar> r=new java.util.ArrayList<>();File f=chart(symbol);if(!f.exists())return r;
        try{for(String l:Files.readAllLines(f.toPath())){String[] c=l.split(",");double v=Double.parseDouble(c[4]);r.add(new Market.Bar(LocalDate.parse(c[0]),Double.parseDouble(c[1]),Double.parseDouble(c[2]),Double.parseDouble(c[3]),v,v));}}catch(Exception e){r.clear();}
        return r;
    }}
    boolean hasChart(String symbol){return chart(symbol).exists();}
    void deleteChart(String symbol){synchronized(LOCK){chart(symbol).delete();}}

    JSONObject load()throws Exception{synchronized(LOCK){
        if(!file.exists()){JSONObject s=initial(LocalDateTime.now());write(s);return s;}
        return new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
    }}
    JSONObject update(Edit e)throws Exception{synchronized(LOCK){JSONObject s=load();e.apply(s);write(s);return s;}}
    private void write(JSONObject s)throws IOException{replace(file,s.toString());}
    private static void replace(File file,String text)throws IOException{
        File tmp=new File(file.getPath()+".tmp");
        try(FileOutputStream o=new FileOutputStream(tmp)){o.write(text.getBytes(StandardCharsets.UTF_8));o.getFD().sync();}
        Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
    }

    static JSONObject asset(String symbol,String name,JSONObject... strategies)throws JSONException{
        JSONArray a=new JSONArray();for(JSONObject s:strategies)a.put(s);
        return new JSONObject().put("symbol",symbol).put("name",name).put("strategies",a).put("signals",new JSONArray()).put("summary",Strategies.aggregate(new JSONArray())).put("signal_alert",true);
    }
    private static JSONObject two(String kind,String a,int x,String b,int y)throws JSONException{return Strategies.config(kind,new JSONObject().put(a,x).put(b,y),true);}
    static JSONObject initial(LocalDateTime now)throws JSONException{
        JSONArray a=new JSONArray();
        a.put(asset("GC=F","금 선물",two("momentum","buy_months",18,"sell_months",18)));
        a.put(asset("SI=F","은 선물",two("momentum","buy_months",8,"sell_months",10)));
        a.put(asset("SPY","S&P 500 ETF",Strategies.config("momentum",null,true)));
        a.put(asset("BTC-USD","비트코인",Strategies.config("donchian",null,true)));
        a.put(asset("TSLA","테슬라",two("donchian","buy_days",15,"sell_days",300)));
        a.put(asset(Market.PREMIUM,"금 김치 프리미엄"));
        a.put(asset("KRW=X","원·달러 환율"));
        return new JSONObject().put("version",2).put("assets",a).put("alerts",new JSONArray()).put("events",new JSONArray()).put("last_cycle","").put("last_slot",now.toString()).put("report_month",YearMonth.from(now).toString())
            .put("settings",new JSONObject().put("hour",8).put("minute",0).put("daily_report",true).put("monthly_report",true).put("gold_key",""));
    }
    static JSONObject find(JSONObject state,String symbol)throws JSONException{
        JSONArray a=state.getJSONArray("assets");for(int i=0;i<a.length();i++)if(a.getJSONObject(i).getString("symbol").equals(symbol))return a.getJSONObject(i);return null;
    }
    static JSONArray without(JSONArray a,String key,String value)throws JSONException{JSONArray r=new JSONArray();for(int i=0;i<a.length();i++)if(!a.getJSONObject(i).optString(key).equals(value))r.put(a.getJSONObject(i));return r;}

    /** 백업에는 인증키, 시세, 기록을 넣지 않습니다. */
    static String export(JSONObject s)throws JSONException{
        JSONArray assets=new JSONArray(),src=s.getJSONArray("assets");
        for(int i=0;i<src.length();i++){JSONObject x=src.getJSONObject(i);assets.put(new JSONObject().put("symbol",x.getString("symbol")).put("name",x.getString("name")).put("strategies",x.getJSONArray("strategies")).put("signal_alert",x.optBoolean("signal_alert",true)));}
        JSONObject set=new JSONObject(s.getJSONObject("settings").toString());set.remove("gold_key");
        return new JSONObject().put("app","MarketMonitor").put("version",2).put("assets",assets).put("alerts",s.getJSONArray("alerts")).put("settings",set).toString(2);
    }
    static void restore(JSONObject state,String text)throws Exception{
        JSONObject b=new JSONObject(text);if(!b.optString("app").equals("MarketMonitor"))throw new IllegalArgumentException("Market Monitor 백업 파일이 아닙니다");
        JSONArray in=b.getJSONArray("assets"),out=new JSONArray();
        for(int i=0;i<in.length();i++){JSONObject x=in.getJSONObject(i);JSONArray st=x.getJSONArray("strategies");JSONObject[] c=new JSONObject[st.length()];
            for(int j=0;j<c.length;j++){JSONObject y=st.getJSONObject(j);c[j]=Strategies.config(y.getString("kind"),y.optJSONObject("params"),y.optBoolean("enabled",true),y.optString("interval"));}
            out.put(asset(x.getString("symbol"),x.getString("name"),c).put("signal_alert",x.optBoolean("signal_alert",true)));}
        JSONArray alerts=b.getJSONArray("alerts"),ok=new JSONArray();
        for(int i=0;i<alerts.length();i++){JSONObject x=alerts.getJSONObject(i);ok.put(new JSONObject().put("id",x.getString("id")).put("symbol",x.getString("symbol")).put("direction",x.getString("direction").equals("below")?"below":"above").put("target",x.getDouble("target")).put("repeat",x.optBoolean("repeat")).put("enabled",x.optBoolean("enabled")).put("armed",true).put("since",LocalDate.now().toString()));}
        JSONObject set=b.getJSONObject("settings"),old=state.getJSONObject("settings");
        old.put("hour",Math.max(0,Math.min(23,set.optInt("hour",8)))).put("minute",Math.max(0,Math.min(59,set.optInt("minute",0)))).put("daily_report",set.optBoolean("daily_report",true)).put("monthly_report",set.optBoolean("monthly_report",true));
        state.put("assets",out).put("alerts",ok);
    }
}
