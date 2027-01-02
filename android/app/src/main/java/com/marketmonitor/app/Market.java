package com.marketmonitor.app;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.regex.*;

/** 시세 수집과 계산. Yahoo Finance 등 비공식 공개 시세이므로 지연되거나 형식이 바뀔 수 있습니다. */
final class Market {
    static final String PREMIUM="KRX-PREMIUM";
    static final ZoneId KST=ZoneId.of("Asia/Seoul");
    static final double OUNCE=31.1034768;
    static final String GOLD_PAGE="https://korea-gold-premium.vercel.app/";

    static final class Bar{final LocalDate date;final double open,high,low,close,adj;Bar(LocalDate d,double o,double h,double l,double c,double a){date=d;open=o;high=h;low=l;close=c;adj=a;}}
    static final class Month{final String label;final double close;Month(String l,double c){label=l;close=c;}}
    static final class Result{JSONObject quote;List<Bar> bars=new ArrayList<>();List<Month> months=new ArrayList<>();
        /** 아직 확정되지 않은 봉을 포함한 전체 일봉. 가격 알림의 고가/저가 확인용. */
        List<Bar> all=new ArrayList<>();}
    static final class Krx{final double price;final LocalDate date;final boolean live;final String source;Krx(double p,LocalDate d,boolean l,String s){price=p;date=d;live=l;source=s;}}

    interface Http{String get(String url)throws Exception;}
    /** 자바스크립트로 그려지는 페이지의 글자를 읽는 보조 수단 (WebView). */
    interface Page{String text(String url)throws Exception;}

    final Http http;final Page page;final String goldKey;
    Market(Http h,Page p,String key){http=h;page=p;goldKey=key==null?"":key.trim();}

    static String download(String address)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();
        try{
            c.setConnectTimeout(15000);c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36");
            c.setRequestProperty("Accept","application/json,text/html,*/*");
            int code=c.getResponseCode();InputStream s=code<400?c.getInputStream():c.getErrorStream();String body="";
            if(s!=null)try(InputStream in=s;ByteArrayOutputStream b=new ByteArrayOutputStream()){byte[] x=new byte[8192];int n;while((n=in.read(x))!=-1)b.write(x,0,n);body=b.toString("UTF-8");}
            if(code==404)throw new FileNotFoundException("종목을 찾을 수 없습니다");
            if(code>=400)throw new IOException("시세 서버 응답 오류 "+code);
            return body;
        }finally{c.disconnect();}
    }
    static String enc(String s){try{return URLEncoder.encode(s,"UTF-8").replace("+","%20");}catch(UnsupportedEncodingException e){throw new IllegalStateException(e);}}

    JSONObject chart(String symbol,String range,String interval)throws Exception{return request(symbol,"range="+range+"&interval="+interval);}
    private JSONObject request(String symbol,String query)throws Exception{
        String tail="/v8/finance/chart/"+enc(symbol)+"?"+query;String body;
        try{body=http.get("https://query1.finance.yahoo.com"+tail);}
        catch(FileNotFoundException e){throw e;}
        catch(IOException e){body=http.get("https://query2.finance.yahoo.com"+tail);}
        JSONArray r=new JSONObject(body).getJSONObject("chart").optJSONArray("result");
        if(r==null||r.length()==0)throw new FileNotFoundException("종목을 찾을 수 없습니다");
        return r.getJSONObject(0);
    }

    Result fetch(String symbol,Instant now)throws Exception{return fetch(symbol,now,false);}
    Result fetch(String symbol,Instant now,boolean longer)throws Exception{return symbol.equals(PREMIUM)?premium(now):daily(chart(symbol,longer?"10y":"5y","1d"),symbol,now);}

    private static final String DATASETS="https://raw.githubusercontent.com/datasets/";
    /** 백테스트용 전체 기록. 금·은·S&P 500은 거래소 시세 이전 구간을 장기 월별 시세로 보충합니다. */
    Backtest.Data longHistory(String symbol,boolean monthly,Instant now)throws Exception{
        Result r=daily(request(symbol,"period1=-2208988800&period2="+now.getEpochSecond()+"&interval=1d"),symbol,now);
        if(!monthly)return Backtest.daily(r.bars);
        String file=symbol.equals("GC=F")?"gold-prices/main/data/monthly.csv":symbol.equals("SI=F")?"silver-prices/main/data/monthly.csv":symbol.equals("SPY")?"s-and-p-500/main/data/data.csv":"";
        TreeMap<YearMonth,Double> older=null;String note="";
        if(!file.isEmpty())try{older=Backtest.csv(http.get(DATASETS+file),symbol.equals("SPY"));}catch(Exception e){note="장기 시세를 받지 못해 Yahoo 기록만 사용했습니다.";}
        // 금은 달러의 금 태환이 끝난 뒤, 자유롭게 거래된 기간만 씁니다.
        if(older!=null&&symbol.equals("GC=F"))older=new TreeMap<>(older.tailMap(YearMonth.of(1971,9)));
        Backtest.Data d=Backtest.monthly(r.months,older);d.note=note;return d;
    }

    static Result daily(JSONObject root,String symbol,Instant now)throws JSONException{
        JSONObject meta=root.getJSONObject("meta");ZoneId tz=ZoneId.of(meta.optString("exchangeTimezoneName","UTC"));
        JSONArray ts=root.optJSONArray("timestamp");if(ts==null)throw new IllegalStateException("일봉 데이터 없음");
        JSONObject ind=root.getJSONObject("indicators"),q=ind.getJSONArray("quote").getJSONObject(0);
        JSONArray o=q.getJSONArray("open"),h=q.getJSONArray("high"),l=q.getJSONArray("low"),c=q.getJSONArray("close");
        JSONArray adjs=ind.optJSONArray("adjclose"),adj=adjs==null||adjs.length()==0?null:adjs.getJSONObject(0).optJSONArray("adjclose");
        TreeMap<LocalDate,Bar> map=new TreeMap<>();
        for(int i=0;i<ts.length();i++){
            double a=o.optDouble(i,Double.NaN),b=h.optDouble(i,Double.NaN),d=l.optDouble(i,Double.NaN),e=c.optDouble(i,Double.NaN);
            if(!(e>0))continue;if(!(a>0))a=e;if(!(b>0))b=Math.max(a,e);if(!(d>0))d=Math.min(a,e);
            double x=adj==null?e:adj.optDouble(i,e);LocalDate day=Instant.ofEpochSecond(ts.getLong(i)).atZone(tz).toLocalDate();
            map.put(day,new Bar(day,a,b,d,e,x>0?x:e));
        }
        if(map.isEmpty())throw new IllegalStateException("유효 일봉 없음");
        // 오늘 봉은 정규장이 끝난 뒤(지연 여유 20분)에만 확정으로 봅니다.
        LocalDate today=now.atZone(tz).toLocalDate();boolean closed=false;
        JSONObject period=meta.optJSONObject("currentTradingPeriod");JSONObject regular=period==null?null:period.optJSONObject("regular");
        if(regular!=null){long start=regular.optLong("start"),end=regular.optLong("end");closed=Instant.ofEpochSecond(start).atZone(tz).toLocalDate().equals(today)&&now.getEpochSecond()>=end+1200;}
        Result r=new Result();r.all.addAll(map.values());
        for(Bar b:r.all)if(b.date.isBefore(today)||(closed&&b.date.equals(today)))r.bars.add(b);
        if(r.bars.isEmpty())throw new IllegalStateException("확정 일봉 없음");
        YearMonth current=YearMonth.from(today);TreeMap<YearMonth,Double> month=new TreeMap<>();
        for(Bar b:r.bars)if(YearMonth.from(b.date).isBefore(current))month.put(YearMonth.from(b.date),b.adj);
        for(Map.Entry<YearMonth,Double> e:month.entrySet())r.months.add(new Month(e.getKey().toString(),e.getValue()));

        Bar last=r.all.get(r.all.size()-1);double price=meta.optDouble("regularMarketPrice",last.close);long at=meta.optLong("regularMarketTime",0);
        Instant asof=at>0?Instant.ofEpochSecond(at):last.date.atStartOfDay(tz).toInstant();LocalDate day=asof.atZone(tz).toLocalDate();
        double prev=Double.NaN;for(Bar b:r.all)if(b.date.isBefore(day))prev=b.close;
        String unit=symbol.equals("GC=F")||symbol.equals("SI=F")?"USD/oz":symbol.equals("KRW=X")?"KRW/USD":meta.optString("currency","");
        r.quote=new JSONObject().put("price",price).put("asof",asof.toString()).put("source","Yahoo Finance (지연 가능)").put("unit",unit);
        if(prev>0)r.quote.put("change",(price/prev-1)*100);
        return r;
    }

    /** 지정 시각까지 끝난 30분 봉 중 마지막 종가. 4일보다 오래된 값은 쓰지 않습니다. */
    static double priceAt(JSONObject root,Instant when)throws JSONException{
        JSONArray ts=root.optJSONArray("timestamp"),c=root.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0).optJSONArray("close");
        if(ts!=null&&c!=null)for(int i=ts.length()-1;i>=0;i--){
            long t=ts.getLong(i);double v=c.optDouble(i,Double.NaN);
            if(t+1800<=when.getEpochSecond()&&v>0){if(when.getEpochSecond()-t>4*86400)break;return v;}
        }
        throw new IllegalStateException("KRX 마감 시각의 국제 시세 없음");
    }

    private static final Pattern KRX_PRICE=Pattern.compile("KRX 금 가격[^\\d]*₩\\s*([\\d,]+)\\s*per gram");
    static double krxPrice(String text){
        if(text==null)return Double.NaN;
        Matcher m=KRX_PRICE.matcher(text.replaceAll("(?s)<script.*?</script>"," ").replaceAll("(?s)<!--.*?-->","").replaceAll("<[^>]+>"," ").replace("&nbsp;"," ").replaceAll("\\s+"," "));
        if(!m.find())return Double.NaN;
        double v=Double.parseDouble(m.group(1).replace(",",""));return v>10000&&v<10000000?v:Double.NaN;
    }
    private Krx official(Instant now)throws Exception{
        String key=goldKey.contains("%")?goldKey:enc(goldKey);
        String from=now.atZone(KST).toLocalDate().minusDays(20).toString().replace("-","");
        String body=http.get("https://apis.data.go.kr/1160100/GetGeneralProductInfoService_V3/getGoldPriceInfo_V3?serviceKey="+key+"&resultType=json&pageNo=1&numOfRows=100&beginBasDt="+from);
        return official(body);
    }
    static Krx official(String body)throws JSONException{
        JSONObject items=new JSONObject(body).getJSONObject("response").getJSONObject("body").optJSONObject("items");
        JSONArray a=items==null?null:items.optJSONArray("item");String best="";double price=0;
        if(a!=null)for(int i=0;i<a.length();i++){JSONObject x=a.getJSONObject(i);String d=x.optString("basDt");
            if(x.optString("srtnCd").endsWith("04020000")&&d.compareTo(best)>0){best=d;price=Double.parseDouble(x.getString("clpr").replace(",",""));}}
        if(best.length()!=8||price<=0)throw new IllegalStateException("공공데이터 금 시세 없음");
        return new Krx(price,LocalDate.parse(best.substring(0,4)+"-"+best.substring(4,6)+"-"+best.substring(6)),false,"공공데이터포털 KRX 종가");
    }
    private Krx krx(Instant now)throws Exception{
        double v=Double.NaN;
        try{v=krxPrice(http.get(GOLD_PAGE));}catch(IOException ignored){}
        if(!(v>0)&&page!=null)v=krxPrice(page.text(GOLD_PAGE));
        if(!(v>0))throw new IllegalStateException("KRX 금 시세를 읽지 못했습니다");
        // 코스피와 KRX 금시장은 휴장일이 같으므로 코스피의 마지막 거래일을 사용합니다.
        LocalDate day=Instant.ofEpochSecond(chart("^KS11","5d","1d").getJSONObject("meta").getLong("regularMarketTime")).atZone(KST).toLocalDate();
        ZonedDateTime k=now.atZone(KST);boolean live=day.equals(k.toLocalDate())&&k.toLocalTime().isBefore(LocalTime.of(15,40));
        return new Krx(v,day,live,"KRX 금 현물");
    }
    /** (KRX 금값 ÷ 같은 시각의 국제 금 현물 원화 환산값 − 1) × 100 */
    private Result premium(Instant now)throws Exception{
        Krx k=null;Exception first=null;
        try{k=krx(now);}catch(Exception e){first=e;}
        if(k==null){if(goldKey.isEmpty())throw first;k=official(now);}
        Instant when=k.live?now:k.date.atTime(15,30).atZone(KST).toInstant();
        JSONObject gold=chart("GC=F","1mo","30m"),fxr=chart("KRW=X","1mo","30m");
        double future=priceAt(gold,when),fx=priceAt(fxr,when),ratio=1;boolean spot=false;
        // 선물 가격을 현물로 맞추기 위해 현재의 현물/선물 비율을 적용합니다.
        try{double s=new JSONObject(http.get("https://api.gold-api.com/price/XAU")).getDouble("price"),x=s/gold.getJSONObject("meta").getDouble("regularMarketPrice");if(x>.97&&x<1.03){ratio=x;spot=true;}}catch(Exception ignored){}
        double usd=future*ratio,krw=usd/OUNCE*fx,value=(k.price/krw-1)*100;
        Result r=new Result();
        r.quote=new JSONObject().put("price",value).put("asof",when.toString()).put("unit","%").put("source",k.source+" · "+(spot?"국제 현물 환산":"국제 선물 기준"))
            .put("basis",k.date+(k.live?" 장중 (잠정)":" 15:30 마감 기준")).put("krx_krw_g",k.price).put("international_krw_g",krw).put("gold_usd",usd).put("usdkrw",fx).put("live",k.live);
        return r;
    }
}
