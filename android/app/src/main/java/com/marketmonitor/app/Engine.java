package com.marketmonitor.app;
import org.json.*;
import java.time.*;
import java.util.*;

/** 한 번의 확인 작업: 시세 수집 → 전략 계산 → 알림 판단 → 기록 저장. */
final class Engine {
    private static final Object RUN=new Object();
    final Store store;final Market market;
    Engine(Store s,Market m){store=s;market=m;}

    static final class Outcome{final List<JSONObject> events=new ArrayList<>();int ok,failed;}

    static String label(String s){switch(s){case "buy":return "매수";case "sell":return "매도";case "neutral":return "중립";default:return "데이터 부족";}}
    static String num(double v){return String.format(Locale.US,Math.abs(v)<1?"%,.4f":"%,.2f",v);}
    static String value(JSONObject q){double p=q.optDouble("price",Double.NaN);return q.optString("unit").equals("%")?String.format(Locale.US,"%+.2f%%",p):num(p)+" "+q.optString("unit");}
    static JSONObject event(JSONObject state,String kind,String title,String body,Instant now)throws JSONException{
        JSONObject e=new JSONObject().put("id",UUID.randomUUID().toString()).put("kind",kind).put("title",title).put("body",body).put("time",now.toString()).put("read",false);
        JSONArray old=state.getJSONArray("events"),list=new JSONArray().put(e);for(int i=0;i<old.length()&&i<299;i++)list.put(old.get(i));state.put("events",list);return e;
    }

    /** 지난 확인 이후 확정된 일봉의 고가/저가까지 살펴, 확인 사이에 스친 목표가도 잡아냅니다. */
    static boolean checkAlert(JSONObject a,Market.Result r,Instant now)throws JSONException{
        if(!a.optBoolean("enabled"))return false;
        double target=a.getDouble("target"),price=r.quote.getDouble("price");boolean above=a.getString("direction").equals("above");
        boolean current=above?price>=target:price<=target,touched=false;
        if(Duration.between(Instant.parse(r.quote.getString("asof")),now).toDays()>7)return false;
        LocalDate since=LocalDate.parse(a.getString("since"));
        for(Market.Bar b:r.bars)if(b.date.isAfter(since)&&(above?b.high>=target:b.low<=target))touched=true;
        if(!r.bars.isEmpty()){LocalDate last=r.bars.get(r.bars.size()-1).date;if(last.isAfter(since))a.put("since",last.toString());}
        if(!a.optBoolean("armed",true)){if(!current)a.put("armed",true);return false;}
        if(!current&&!touched)return false;
        if(a.optBoolean("repeat"))a.put("armed",!current);else a.put("enabled",false);
        return true;
    }

    /** 모든 종목을 한 번 확인합니다. 정기 요약은 finish에서 만듭니다. */
    Outcome run()throws Exception{synchronized(RUN){
        Outcome out=new Outcome();JSONArray assets=store.load().getJSONArray("assets");
        for(int i=0;i<assets.length();i++)one(assets.getJSONObject(i).getString("symbol"),out);
        Instant now=Instant.now();
        store.update(s->{s.put("last_cycle",now.toString());});
        return out;
    }}
    void one(String symbol,Outcome out)throws Exception{
        Market.Result r=null;String error="";Instant now=Instant.now();
        try{
            JSONObject before=Store.find(store.load(),symbol);if(before==null)return;boolean longer=false;JSONArray cfg=before.getJSONArray("strategies");
            for(int i=0;i<cfg.length();i++)if(cfg.getJSONObject(i).optString("interval").equals("1mo")&&!cfg.getJSONObject(i).getString("kind").equals("momentum"))longer=true;
            r=market.fetch(symbol,now,longer);if(!r.bars.isEmpty())store.saveChart(symbol,r.bars);}catch(Exception e){error=e instanceof java.io.IOException&&!(e instanceof java.io.FileNotFoundException)?"시세를 가져오지 못했습니다 (네트워크 또는 서버)":e.getMessage()==null||e instanceof JSONException?"시세 형식을 읽지 못했습니다":e.getMessage();}
        final Market.Result result=r;final String problem=error;if(r==null)out.failed++;else out.ok++;
        store.update(s->{JSONObject a=Store.find(s,symbol);if(a==null)return;if(result==null)a.put("error",problem);else apply(s,a,result,now,out);});
    }
    static void apply(JSONObject s,JSONObject a,Market.Result r,Instant now,Outcome out)throws JSONException{
        String symbol=a.getString("symbol"),name=a.getString("name");
        if(symbol.equals(Market.PREMIUM))history(a,r.quote);
        JSONArray cfg=a.getJSONArray("strategies"),old=a.getJSONArray("signals"),signals=new JSONArray();
        boolean fresh=!r.bars.isEmpty()&&Duration.between(r.bars.get(r.bars.size()-1).date.atStartOfDay(ZoneOffset.UTC).toInstant(),now).toDays()<=7;
        for(int i=0;i<cfg.length();i++){
            JSONObject c=cfg.getJSONObject(i);if(!c.optBoolean("enabled"))continue;String kind=c.getString("kind");
            JSONObject x=Strategies.evaluate(c,r.bars,r.months);String status=x.getString("status"),known="";
            for(int j=0;j<old.length();j++)if(old.getJSONObject(j).getString("kind").equals(kind))known=old.getJSONObject(j).optString("known");
            // 일시적인 데이터 부족은 건너뛰고, 마지막으로 확인된 상태와 비교합니다.
            if(fresh&&!status.equals("unavailable")&&!known.isEmpty()&&!known.equals(status)&&a.optBoolean("signal_alert",true))
                out.events.add(event(s,"signal",name+" · "+x.getString("name")+" "+label(known)+" → "+label(status),x.getString("detail")+" · "+x.getString("asof"),now));
            x.put("known",status.equals("unavailable")?known:status);signals.put(x);
        }
        a.put("quote",r.quote).put("signals",signals).put("summary",Strategies.aggregate(signals)).put("error","");
        JSONArray alerts=s.getJSONArray("alerts");
        for(int i=0;i<alerts.length();i++){JSONObject x=alerts.getJSONObject(i);
            if(x.getString("symbol").equals(symbol)&&checkAlert(x,r,now))
                out.events.add(event(s,"price",name+" 목표값 도달","현재 "+value(r.quote)+" · 목표 "+num(x.getDouble("target"))+(x.getString("direction").equals("above")?" 이상":" 이하"),now));}
    }
    /** 김치 프리미엄은 날짜별 마감 값을 직접 쌓아 차트로 보여줍니다. */
    static void history(JSONObject a,JSONObject q)throws JSONException{
        JSONObject old=a.optJSONObject("quote");JSONArray h=old==null?null:old.optJSONArray("history");if(h==null)h=new JSONArray();
        if(!q.optBoolean("live")){
            String day=q.getString("basis").substring(0,10);h=Store.without(h,"date",day);double v=q.getDouble("price");
            h.put(new JSONObject().put("date",day).put("open",v).put("high",v).put("low",v).put("close",v));
            if(h.length()>1)q.put("change_pp",v-h.getJSONObject(h.length()-2).getDouble("close"));
        }
        JSONArray keep=new JSONArray();for(int i=Math.max(0,h.length()-2000);i<h.length();i++)keep.put(h.get(i));q.put("history",keep);
    }

    /** 백테스트를 실행하고 결과를 종목에 저장합니다. */
    void backtest(String symbol,boolean monthly,int years)throws Exception{
        JSONObject asset=Store.find(store.load(),symbol);if(asset==null)return;
        JSONObject r=Backtest.run(market.longHistory(symbol,monthly,Instant.now()).last(years),asset.getJSONArray("strategies")).put("years",years).put("at",Instant.now().toString());
        store.update(s->{JSONObject a=Store.find(s,symbol);if(a!=null)a.put("backtest",r);});
    }

    /** 정기 확인의 마무리: 처리한 시각을 기록하고 요약을 만듭니다. */
    void finish(LocalDateTime slot,Outcome out)throws Exception{
        store.update(s->{
            Instant now=Instant.now();s.put("last_slot",slot.toString());JSONObject set=s.getJSONObject("settings");String month=YearMonth.from(slot).toString();
            if(!s.optString("report_month").equals(month)){s.put("report_month",month);if(set.optBoolean("monthly_report",true))out.events.add(event(s,"report","월간 모멘텀 요약 · "+month,report(s,true),now));}
            if(set.optBoolean("daily_report",true))out.events.add(event(s,"report","일일 시장 요약",report(s,false),now));
            else if(out.ok==0&&out.failed>0)out.events.add(event(s,"report","오늘 시세를 확인하지 못했습니다","앱을 열어 다시 시도하세요.",now));
        });
    }
    static String report(JSONObject s,boolean monthly)throws JSONException{
        StringBuilder b=new StringBuilder();JSONArray as=s.getJSONArray("assets");
        for(int i=0;i<as.length();i++){JSONObject a=as.getJSONObject(i),q=a.optJSONObject("quote");JSONArray sg=a.getJSONArray("signals");StringBuilder t=new StringBuilder();
            for(int j=0;j<sg.length();j++){JSONObject x=sg.getJSONObject(j);if(!monthly||x.getString("kind").equals("momentum"))t.append(" · ").append(x.getString("name")).append(" ").append(label(x.getString("status")));}
            if(monthly&&t.length()==0)continue;
            if(b.length()>0)b.append("\n");b.append(a.getString("name")).append(": ");
            if(!a.optString("error").isEmpty()||q==null){b.append("확인 실패");continue;}
            b.append(value(q));if(q.has("change"))b.append(String.format(Locale.US," (%+.2f%%)",q.getDouble("change")));b.append(t);
        }
        return b.length()==0?"해당 종목 없음":b.toString();
    }
}
