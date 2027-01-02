package com.marketmonitor.app;
import org.json.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 전진 분석(walk-forward) 백테스트.
 * 각 구간의 설정은 그 이전 데이터만으로 고르고, 고른 설정의 성과는 그다음 구간에서만 잽니다.
 * 매수 신호면 보유, 매도 신호면 현금, 중립이면 직전 상태를 유지합니다.
 */
final class Backtest {
    static final double COST=0.001;
    static final int FOLDS=5;

    static final class Data{
        LocalDate[] date;double[] close,high,low;
        /** 월말 가격이 아니라 월평균인 봉. 신호를 한 달 늦게 적용해 평균값 특유의 가짜 추세를 막습니다. */
        boolean[] average;
        boolean monthly;String note="";
        int size(){return close.length;}
        Data last(int years){
            if(years<=0)return this;LocalDate from=date[size()-1].minusYears(years);int i=0;while(i<size()&&date[i].isBefore(from))i++;
            Data d=new Data();d.monthly=monthly;d.note=note;int n=size();d.date=Arrays.copyOfRange(date,i,n);d.close=Arrays.copyOfRange(close,i,n);d.high=Arrays.copyOfRange(high,i,n);d.low=Arrays.copyOfRange(low,i,n);d.average=Arrays.copyOfRange(average,i,n);return d;
        }
    }
    static final class Candidate{final String kind;final Map<String,Double> params;byte[] position;double[] sum,square;Candidate(String k,Map<String,Double> p){kind=k;params=p;}}

    // ---- 데이터 준비 ----
    static Data daily(List<Market.Bar> bars){
        Data d=blank(bars.size(),false);
        for(int i=0;i<bars.size();i++){Market.Bar b=bars.get(i);double f=b.adj/b.close;d.date[i]=b.date;d.close[i]=b.adj;d.high[i]=b.high*f;d.low[i]=b.low*f;}
        return d;
    }
    private static Data blank(int n,boolean monthly){Data d=new Data();d.monthly=monthly;d.date=new LocalDate[n];d.close=new double[n];d.high=new double[n];d.low=new double[n];d.average=new boolean[n];return d;}
    /** older는 월평균 장기 시세. 거래소 시세가 시작되기 전 구간에만 이어 붙입니다. */
    static Data monthly(List<Market.Month> months,TreeMap<YearMonth,Double> older){
        TreeMap<YearMonth,Double> m=new TreeMap<>();for(Market.Month x:months)m.put(YearMonth.parse(x.label),x.close);
        YearMonth start=m.isEmpty()?null:m.firstKey();TreeMap<YearMonth,Double> all=new TreeMap<>(m);
        if(older!=null&&start!=null&&older.containsKey(start)){double f=m.get(start)/older.get(start);for(Map.Entry<YearMonth,Double> e:older.headMap(start).entrySet())all.put(e.getKey(),e.getValue()*f);}
        if(all.isEmpty())return blank(0,true);
        int n=(int)ChronoUnit.MONTHS.between(all.firstKey(),all.lastKey())+1;Data d=blank(n,true);double last=0;
        for(int i=0;i<n;i++){YearMonth k=all.firstKey().plusMonths(i);Double v=all.get(k);if(v!=null)last=v;d.date[i]=k.atEndOfMonth();d.close[i]=d.high[i]=d.low[i]=last;d.average[i]=k.isBefore(start);}
        return d;
    }
    /** 장기 월별 CSV. 배당 열이 있으면 배당을 재투자한 지수로 바꿉니다. */
    static TreeMap<YearMonth,Double> csv(String text,boolean dividends){
        TreeMap<YearMonth,Double> r=new TreeMap<>();double index=0,before=0;
        for(String line:text.split("\\r?\\n")){
            String[] c=line.split(",",-1);if(c.length<2||c[0].length()<7||!Character.isDigit(c[0].charAt(0)))continue;
            double p;try{p=Double.parseDouble(c[1]);}catch(NumberFormatException e){continue;}if(!(p>0))continue;
            double div=0;if(dividends&&c.length>2&&!c[2].isEmpty())div=Double.parseDouble(c[2])/12;
            index=before==0?p:index*(p+div)/before;before=p;r.put(YearMonth.parse(c[0].substring(0,7)),index);
        }
        return r;
    }

    // ---- 후보 설정 ----
    static List<Candidate> grid(boolean monthly){
        List<Candidate> r=new ArrayList<>();
        int[] mo={3,6,8,10,12,18,24};for(int b:mo)for(int s:mo)add(r,"momentum","buy_months",b,"sell_months",s);
        if(monthly){
            for(int b:new int[]{3,6,9,12,18,24})for(int s:new int[]{3,6,9,12,18,24})add(r,"donchian","buy_days",b,"sell_days",s);
            for(int f:new int[]{1,2,3})for(int s:new int[]{6,8,10,12,18,24})add(r,"sma","fast",f,"slow",s);
            for(int p:new int[]{6,9,14})for(int l:new int[]{20,30,40})for(int h:new int[]{60,70,80})add(r,"rsi","period",p,"oversold",l,"overbought",h);
            for(int[] m:new int[][]{{12,26,9},{6,13,5},{3,10,6},{5,20,5}})add(r,"macd","fast",m[0],"slow",m[1],"signal",m[2]);
            for(int p:new int[]{6,10,12,20})for(double k:new double[]{1,1.5,2})add(r,"bollinger","period",p,"std",k);
        }else{
            for(int b:new int[]{15,20,50,100,200})for(int s:new int[]{10,20,50,65,100,200,300})add(r,"donchian","buy_days",b,"sell_days",s);
            for(int f:new int[]{5,10,20,50})for(int s:new int[]{50,100,150,200,250})if(f<s)add(r,"sma","fast",f,"slow",s);
            for(int p:new int[]{7,14,21})for(int l:new int[]{20,30,40})for(int h:new int[]{60,70,80})add(r,"rsi","period",p,"oversold",l,"overbought",h);
            for(int[] m:new int[][]{{12,26,9},{8,17,9},{5,35,5},{19,39,9}})add(r,"macd","fast",m[0],"slow",m[1],"signal",m[2]);
            for(int p:new int[]{10,20,50})for(double k:new double[]{1,1.5,2,2.5})add(r,"bollinger","period",p,"std",k);
        }
        return r;
    }
    private static void add(List<Candidate> r,String kind,Object... kv){Map<String,Double> p=new LinkedHashMap<>();for(int i=0;i<kv.length;i+=2)p.put((String)kv[i],((Number)kv[i+1]).doubleValue());r.add(new Candidate(kind,p));}
    static int lookback(Candidate c,boolean monthly){
        int n=0;for(Map.Entry<String,Double> e:c.params.entrySet())if(!e.getKey().equals("std")&&!e.getKey().startsWith("over"))n=Math.max(n,e.getValue().intValue());
        if(c.kind.equals("macd"))n=(int)(c.params.get("slow")+c.params.get("signal"));
        return c.kind.equals("momentum")&&!monthly?(n+1)*21:n+1;
    }

    // ---- 신호: 1 매수, -1 매도, 0 중립 또는 데이터 부족 (Strategies와 같은 규칙) ----
    static byte[] signals(Candidate c,Data d){
        int n=d.size();byte[] s=new byte[n];double[] x=d.close;Map<String,Double> p=c.params;
        switch(c.kind){
            case "momentum":{
                int b=p.get("buy_months").intValue(),l=p.get("sell_months").intValue();int[] end=new int[n];int m=0;
                for(int i=0;i<n;i++)if(d.monthly||(i+1<n&&!YearMonth.from(d.date[i]).equals(YearMonth.from(d.date[i+1]))))end[m++]=i;
                for(int k=Math.max(b,l);k<m;k++){double v=x[end[k]];s[end[k]]=(byte)(v/x[end[k-l]]-1<0?-1:v/x[end[k-b]]-1>0?1:0);}
                break;}
            case "donchian":{
                int b=p.get("buy_days").intValue(),l=p.get("sell_days").intValue();
                for(int i=Math.max(b,l);i<n;i++){
                    boolean up=true;for(int j=i-b;j<i&&up;j++)up=d.high[j]<x[i];
                    if(up){s[i]=1;continue;}
                    boolean down=true;for(int j=i-l;j<i&&down;j++)down=d.low[j]>x[i];
                    if(down)s[i]=-1;}
                break;}
            case "sma":{
                int f=p.get("fast").intValue(),l=p.get("slow").intValue();double[] c0=new double[n+1];for(int i=0;i<n;i++)c0[i+1]=c0[i]+x[i];
                for(int i=l-1;i<n;i++)s[i]=sign((c0[i+1]-c0[i+1-f])/f-(c0[i+1]-c0[i+1-l])/l,x[i]);
                break;}
            case "rsi":{
                int k=p.get("period").intValue();double lo=p.get("oversold"),hi=p.get("overbought"),g=0,l=0;
                for(int i=1;i<n;i++){double v=x[i]-x[i-1],a=Math.max(v,0),b=Math.max(-v,0);
                    if(i<=k){g+=a/k;l+=b/k;}else{g=(g*(k-1)+a)/k;l=(l*(k-1)+b)/k;}
                    if(i>=k){double r=g==0&&l==0?50:l==0?100:100-100/(1+g/l);s[i]=(byte)(r<=lo?1:r>=hi?-1:0);}}
                break;}
            case "macd":{
                double a=2/(p.get("fast")+1),b=2/(p.get("slow")+1),q=2/(p.get("signal")+1),f=x[0],l=x[0],g=0;int need=(int)(p.get("slow")+p.get("signal"));
                for(int i=1;i<n;i++){f=a*x[i]+(1-a)*f;l=b*x[i]+(1-b)*l;double m=f-l;g=q*m+(1-q)*g;if(i+1>=need)s[i]=sign(m-g,x[i]);}
                break;}
            default:{
                int k=p.get("period").intValue();double w=p.get("std");
                for(int i=k-1;i<n;i++){double m=0,v=0;for(int j=i-k+1;j<=i;j++)m+=x[j];m/=k;for(int j=i-k+1;j<=i;j++)v+=(x[j]-m)*(x[j]-m);double e=Math.sqrt(v/k)*w;s[i]=(byte)(x[i]<m-e?1:x[i]>m+e?-1:0);}
            }
        }
        return s;
    }
    private static byte sign(double v,double scale){return (byte)(v>scale*1e-12?1:v<-scale*1e-12?-1:0);}

    /** position[i]는 i → i+1 구간의 보유 여부. 일봉은 다음 날 거래하는 것으로 계산합니다. */
    static byte[] position(byte[] s,Data d){
        int n=d.size();byte[] hold=new byte[n],r=new byte[Math.max(0,n-1)];byte now=0;for(int i=0;i<n;i++){if(s[i]>0)now=1;else if(s[i]<0)now=0;hold[i]=now;}
        for(int i=0;i<r.length;i++){int j=!d.monthly||d.average[i]||d.average[i+1]?i-1:i;r[i]=j<0?0:hold[j];}
        return r;
    }
    private static double gain(byte[] p,double[] x,int i){return p[i]*(x[i+1]/x[i]-1)-(p[i]!=(i==0?0:p[i-1])?COST:0);}
    private static void prepare(Candidate c,Data d){
        c.position=position(signals(c,d),d);int n=c.position.length;c.sum=new double[n+1];c.square=new double[n+1];
        for(int i=0;i<n;i++){double v=gain(c.position,d.close,i);c.sum[i+1]=c.sum[i]+v;c.square[i+1]=c.square[i]+v*v;}
    }
    /** 기간 [a,b)의 샤프 비율(연환산 전). 거래가 없으면 0. */
    private static double score(Candidate c,int a,int b){int n=b-a;double m=(c.sum[b]-c.sum[a])/n,v=(c.square[b]-c.square[a])/n-m*m;return v<1e-14?0:m/Math.sqrt(v);}
    private static Candidate best(List<Candidate> list,int a,int b){Candidate r=null;double top=Double.NEGATIVE_INFINITY;for(Candidate c:list){double v=score(c,a,b);if(v>top+1e-12){top=v;r=c;}}return r;}

    private static JSONObject stats(double[] r,byte[] pos,double[] move,double perYear)throws JSONException{
        double eq=1,peak=1,dd=0,s=0,q=0;int hit=0,all=0,up=0,trades=0,held=0;
        for(int i=0;i<r.length;i++){eq*=1+r[i];peak=Math.max(peak,eq);dd=Math.min(dd,eq/peak-1);s+=r[i];q+=r[i]*r[i];held+=pos[i];
            if(i>0&&pos[i]!=pos[i-1])trades++;if(move[i]!=0){all++;if(move[i]>0)up++;if((pos[i]==1)==(move[i]>0))hit++;}}
        int n=r.length;double m=s/n,v=q/n-m*m;
        return new JSONObject().put("cagr",(Math.pow(Math.max(eq,1e-9),perYear/n)-1)*100).put("mdd",dd*100).put("sharpe",v<1e-14?0:m/Math.sqrt(v)*Math.sqrt(perYear)).put("hit",all==0?0:100d*hit/all).put("up",all==0?0:100d*up/all).put("trades",trades).put("held",100d*held/n);
    }

    static JSONObject run(Data d,JSONArray configs)throws JSONException{
        int n=d.size(),minimum=d.monthly?72:750;
        if(n<minimum)throw new IllegalStateException("과거 데이터가 부족합니다 ("+(d.monthly?n+"개월, 최소 72개월":n+"일, 최소 750일")+")");
        Map<String,List<Candidate>> groups=new LinkedHashMap<>();int warm=0;
        for(Candidate c:grid(d.monthly)){int l=lookback(c,d.monthly);if(l>n/5)continue;warm=Math.max(warm,l);prepare(c,d);groups.computeIfAbsent(c.kind,k->new ArrayList<>()).add(c);}
        int end=n-1,start=Math.max((int)(n*.4),warm+(d.monthly?24:250)),length=end-start;
        double years=ChronoUnit.DAYS.between(d.date[start],d.date[end])/365.25,perYear=length/years;
        double[] move=new double[length];byte[] one=new byte[length];Arrays.fill(one,(byte)1);for(int i=0;i<length;i++)move[i]=d.close[start+i+1]/d.close[start+i]-1;
        JSONObject hold=stats(move,one,move,perYear);
        List<JSONObject> rows=new ArrayList<>();
        Candidate always=new Candidate("hold",new HashMap<>());always.sum=new double[n];always.square=new double[n];for(int i=0;i<end;i++){double v=d.close[i+1]/d.close[i]-1;always.sum[i+1]=always.sum[i]+v;always.square[i+1]=always.square[i]+v*v;}
        double base=score(always,warm,end);
        for(Map.Entry<String,List<Candidate>> g:groups.entrySet()){
            byte[] pos=new byte[length];
            for(int f=0;f<FOLDS;f++){int a=start+length*f/FOLDS,b=start+length*(f+1)/FOLDS;Candidate c=best(g.getValue(),warm,a);for(int i=a;i<b;i++)pos[i-start]=c.position[i];}
            Candidate pick=best(g.getValue(),warm,end);int better=0;for(Candidate c:g.getValue())if(score(c,warm,end)>base)better++;
            rows.add(row(pick.kind,pick.params,pos,move,perYear,d.monthly).put("better",better).put("tested",g.getValue().size()));
        }
        rows.sort((a,b)->Double.compare(b.optDouble("sharpe"),a.optDouble("sharpe")));
        JSONArray out=new JSONArray(),current=new JSONArray();for(JSONObject r:rows)out.put(r);
        for(int i=0;configs!=null&&i<configs.length();i++){JSONObject x=configs.getJSONObject(i);String kind=x.getString("kind");if(!x.optBoolean("enabled"))continue;
            if(!kind.equals("momentum")&&x.optString("interval").equals("1mo")!=d.monthly)continue;
            Candidate c=new Candidate(kind,Strategies.validate(kind,x.optJSONObject("params")));if(lookback(c,d.monthly)>start)continue;prepare(c,d);current.put(row(kind,c.params,Arrays.copyOfRange(c.position,start,end),move,perYear,d.monthly));}
        JSONObject top=rows.get(0);double gap=top.getDouble("sharpe")-hold.getDouble("sharpe");
        String verdict=gap>=.15&&top.getDouble("cagr")>0?"recommend":gap>0&&top.getDouble("cagr")>0?"weak":"hold";
        int averaged=0;for(boolean b:d.average)if(b)averaged++;
        return new JSONObject().put("monthly",d.monthly).put("from",d.date[0].toString()).put("to",d.date[end].toString()).put("test_from",d.date[start].toString()).put("bars",n).put("averaged",averaged).put("hold",hold).put("rows",out).put("current",current).put("verdict",verdict).put("note",d.note);
    }
    private static JSONObject row(String kind,Map<String,Double> p,byte[] pos,double[] move,double perYear,boolean monthly)throws JSONException{
        double[] r=new double[pos.length];for(int i=0;i<r.length;i++)r[i]=pos[i]*move[i]-(i>0&&pos[i]!=pos[i-1]?COST:0);
        return stats(r,pos,move,perYear).put("kind",kind).put("params",Strategies.params(p)).put("interval",monthly||kind.equals("momentum")?"1mo":"1d");
    }
}
