package com.marketmonitor.app;
import org.json.*;
import java.util.*;

/** 규칙 기반 신호 계산. 입력은 오래된 순서의 확정 봉입니다. */
final class Strategies {
    static final String[] KINDS={"momentum","donchian","sma","rsi","macd","bollinger"};
    static String name(String k){switch(k){case "momentum":return "월간 모멘텀";case "donchian":return "Donchian 채널";case "sma":return "이동평균 추세";case "rsi":return "RSI 역추세";case "macd":return "MACD 추세";case "bollinger":return "볼린저밴드 역추세";default:return k;}}
    static Map<String,Double> defaults(String k){
        Map<String,Double> p=new LinkedHashMap<>();
        switch(k){
            case "momentum":p.put("buy_months",12d);p.put("sell_months",12d);break;
            case "donchian":p.put("buy_days",50d);p.put("sell_days",65d);break;
            case "sma":p.put("fast",20d);p.put("slow",50d);break;
            case "rsi":p.put("period",14d);p.put("oversold",30d);p.put("overbought",70d);break;
            case "macd":p.put("fast",12d);p.put("slow",26d);p.put("signal",9d);break;
            case "bollinger":p.put("period",20d);p.put("std",2d);break;
            default:throw new IllegalArgumentException("지원하지 않는 전략");
        }
        return p;
    }
    /** 기본값을 채우고 범위를 검사합니다. */
    static Map<String,Double> validate(String kind,JSONObject raw){
        Map<String,Double> p=defaults(kind);
        if(raw!=null)for(String k:p.keySet())if(raw.has(k))p.put(k,raw.optDouble(k,Double.NaN));
        for(Map.Entry<String,Double> e:p.entrySet()){
            String k=e.getKey();double v=e.getValue();
            boolean ok=k.equals("std")?v>=0.1&&v<=5:v==Math.rint(v)&&v>=1&&v<=(k.endsWith("months")?36:500);
            if(!ok)throw new IllegalArgumentException(k+" 값의 범위를 확인하세요");
        }
        if((kind.equals("sma")||kind.equals("macd"))&&p.get("fast")>=p.get("slow"))throw new IllegalArgumentException("fast는 slow보다 작아야 합니다");
        if(kind.equals("rsi")&&!(p.get("oversold")<p.get("overbought")&&p.get("overbought")<100))throw new IllegalArgumentException("RSI 기준을 확인하세요");
        return p;
    }
    static JSONObject params(Map<String,Double> p)throws JSONException{
        JSONObject o=new JSONObject();
        for(Map.Entry<String,Double> e:p.entrySet()){double v=e.getValue();if(v==Math.rint(v))o.put(e.getKey(),(int)v);else o.put(e.getKey(),v);}
        return o;
    }
    static JSONObject config(String kind,JSONObject raw,boolean enabled)throws JSONException{return config(kind,raw,enabled,"1d");}
    /** interval "1mo"은 월봉으로 계산합니다. 월간 모멘텀은 항상 월봉입니다. */
    static JSONObject config(String kind,JSONObject raw,boolean enabled,String interval)throws JSONException{
        return new JSONObject().put("interval",kind.equals("momentum")||"1mo".equals(interval)?"1mo":"1d").put("kind",kind).put("params",params(validate(kind,raw))).put("enabled",enabled);
    }

    static JSONObject evaluate(JSONObject config,List<Market.Bar> bars,List<Market.Month> months)throws JSONException{
        String kind=config.getString("kind");JSONObject raw=config.optJSONObject("params");
        if(kind.equals("momentum")||!config.optString("interval").equals("1mo"))return evaluate(kind,raw,bars,months);
        List<Market.Bar> m=new ArrayList<>();for(Market.Month x:months)m.add(new Market.Bar(java.time.YearMonth.parse(x.label).atEndOfMonth(),x.close,x.close,x.close,x.close,x.close));
        JSONObject r=evaluate(kind,raw,m,months);return r.put("name",name(kind)+" (월봉)").put("asof",months.isEmpty()?"":months.get(months.size()-1).label);
    }
    static JSONObject evaluate(String kind,JSONObject raw,List<Market.Bar> bars,List<Market.Month> months)throws JSONException{
        Map<String,Double> p=validate(kind,raw);
        String asof=kind.equals("momentum")?(months.isEmpty()?"":months.get(months.size()-1).label):(bars.isEmpty()?"":bars.get(bars.size()-1).date.toString());
        String[] r=kind.equals("momentum")?momentum(p,months):daily(kind,p,bars);
        return new JSONObject().put("kind",kind).put("name",name(kind)).put("status",r[0]).put("detail",r[1]).put("asof",asof);
    }
    private static final String[] NONE={"unavailable","확정 봉 데이터 부족"};
    private static String[] out(boolean buy,boolean sell,String detail,Object... args){return new String[]{buy?"buy":sell?"sell":"neutral",String.format(Locale.US,detail,args)};}
    private static String[] momentum(Map<String,Double> p,List<Market.Month> m){
        int b=p.get("buy_months").intValue(),s=p.get("sell_months").intValue(),n=m.size();
        if(n<=Math.max(b,s))return NONE;
        double last=m.get(n-1).close,mb=last/m.get(n-1-b).close-1,ms=last/m.get(n-1-s).close-1;
        if(!Double.isFinite(mb)||!Double.isFinite(ms))return NONE;
        return ms<0?out(false,true,"매수 %dM %+.2f%% · 매도 %dM %+.2f%% (매도 우선)",b,mb*100,s,ms*100):out(mb>0,false,"매수 %dM %+.2f%% · 매도 %dM %+.2f%% (매도 우선)",b,mb*100,s,ms*100);
    }
    private static double[] ema(double[] x,int span){double a=2d/(span+1);double[] r=new double[x.length];r[0]=x[0];for(int i=1;i<x.length;i++)r[i]=a*x[i]+(1-a)*r[i-1];return r;}
    private static double mean(double[] x,int n){double s=0;for(int i=x.length-n;i<x.length;i++)s+=x[i];return s/n;}
    private static String[] daily(String kind,Map<String,Double> p,List<Market.Bar> bars){
        int n=bars.size();if(n==0)return NONE;
        double[] c=new double[n];for(int i=0;i<n;i++)c[i]=bars.get(i).close;
        double last=c[n-1];
        switch(kind){
            case "donchian":{
                int b=p.get("buy_days").intValue(),s=p.get("sell_days").intValue();if(n<=Math.max(b,s))return NONE;
                double hi=Double.NEGATIVE_INFINITY,lo=Double.POSITIVE_INFINITY;
                for(int i=n-1-b;i<n-1;i++)hi=Math.max(hi,bars.get(i).high);
                for(int i=n-1-s;i<n-1;i++)lo=Math.min(lo,bars.get(i).low);
                return out(last>hi,last<lo,"상단 %,.4f · 하단 %,.4f · 종가 %,.4f",hi,lo,last);}
            case "sma":{
                int f=p.get("fast").intValue(),s=p.get("slow").intValue();if(n<s)return NONE;
                double a=mean(c,f),b=mean(c,s);return out(a>b,a<b,"SMA %d: %,.4f · SMA %d: %,.4f",f,a,s,b);}
            case "rsi":{
                int k=p.get("period").intValue();if(n<=k)return NONE;
                double g=0,l=0;for(int i=1;i<=k;i++){double d=c[i]-c[i-1];g+=Math.max(d,0);l+=Math.max(-d,0);}g/=k;l/=k;
                for(int i=k+1;i<n;i++){double d=c[i]-c[i-1];g=(g*(k-1)+Math.max(d,0))/k;l=(l*(k-1)+Math.max(-d,0))/k;}
                double r=g==0&&l==0?50:l==0?100:100-100/(1+g/l),lo=p.get("oversold"),hi=p.get("overbought");
                return out(r<=lo,r>=hi,"RSI %.2f · 기준 %.0f/%.0f",r,lo,hi);}
            case "macd":{
                int f=p.get("fast").intValue(),s=p.get("slow").intValue(),g=p.get("signal").intValue();if(n<s+g)return NONE;
                double[] a=ema(c,f),b=ema(c,s),m=new double[n];for(int i=0;i<n;i++)m[i]=a[i]-b[i];
                double sig=ema(m,g)[n-1];return out(m[n-1]>sig,m[n-1]<sig,"MACD %.5f · Signal %.5f",m[n-1],sig);}
            default:{
                int k=p.get("period").intValue();if(n<k)return NONE;
                double m=mean(c,k),v=0;for(int i=n-k;i<n;i++)v+=(c[i]-m)*(c[i]-m);
                double w=Math.sqrt(v/k)*p.get("std");return out(last<m-w,last>m+w,"하단 %,.4f · 상단 %,.4f",m-w,m+w);}
        }
    }
    static JSONObject aggregate(JSONArray signals)throws JSONException{
        JSONObject c=new JSONObject();for(String k:new String[]{"buy","sell","neutral","unavailable"})c.put(k,0);
        for(int i=0;i<signals.length();i++){String s=signals.getJSONObject(i).getString("status");c.put(s,c.getInt(s)+1);}
        int b=c.getInt("buy"),s=c.getInt("sell"),t=b+s+c.getInt("neutral");
        return new JSONObject().put("status",t==0?"unavailable":b*2>t?"buy":s*2>t?"sell":"neutral").put("counts",c);
    }
}
