package com.marketmonitor.app;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.io.*;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    static final int BG=0xff0D1524,PANEL=0xff182438,LINE=0xff2A3C52,WHITE=0xffEDF4FA,MUTED=0xff9AADC4,GREEN=0xff56D6B0,RED=0xffFF838B,GOLD=0xffF5C974;
    final ExecutorService io=Executors.newSingleThreadExecutor();
    JSONObject data=new JSONObject(); LinearLayout root,body,nav; TextView headStatus; String page="home",selected="",shown="",testing="",progress=""; int chartMonths=12,testYears=50; boolean testMonthly=true; ScrollView scroller; boolean busy=false;
    Store store;
    int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    @Override public void onCreate(Bundle saved){super.onCreate(saved);Notifications.channel(this);
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},6);
        store=new Store(getFilesDir());
        try{data=store.load();}catch(Exception e){toast("저장된 데이터를 읽지 못했습니다: "+e.getMessage());}
        Scheduler.schedule(this);
        if(getIntent().hasExtra("event_id")||getIntent().getBooleanExtra("events",false))page="events";
        if(saved!=null){page=saved.getString("page","home");selected=saved.getString("selected","");}
        render();if(stale())refresh(false);
    }
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);page="events";reload();render();}
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putString("page",page.equals("detail")||page.equals("backtest")?"home":page);out.putString("selected",selected);}
    @Override public void onBackPressed(){if(page.equals("backtest")){page="detail";render();}else if(!page.equals("home")){page="home";render();}else super.onBackPressed();}
    @Override protected void onResume(){super.onResume();String before=data.optString("last_cycle");reload();if(!busy&&!before.equals(data.optString("last_cycle"))&&!page.equals("settings"))render();}
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
    void reload(){try{data=store.load();}catch(Exception ignored){}}
    /** 마지막 확인이 30분 넘게 지났으면 앱을 열 때 새로 수집합니다. */
    boolean stale(){for(String s:symbols())if(!s.equals(Market.PREMIUM)&&!store.hasChart(s)&&error(asset(s)).isEmpty())return true;try{return Duration.between(Instant.parse(data.optString("last_cycle")),Instant.now()).toMinutes()>=30;}catch(Exception e){return true;}}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    String fmt(double v){if(!Double.isFinite(v))return "—";return String.format(Locale.US,Math.abs(v)<1?"%,.4f":"%,.2f",v);}
    String time(String s){try{return Instant.parse(s).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MM/dd HH:mm z"));}catch(Exception e){return s.isEmpty()||s.equals("null")?"미확인":s;}}
    String date(JSONObject x){return x.isNull("asof")?"—":x.optString("asof","—");}
    String label(String v){switch(v){case "buy":return "매수";case "sell":return "매도";case "neutral":return "중립";default:return "미확인";}}
    int signalColor(String s){return s.equals("buy")?GREEN:s.equals("sell")?RED:s.equals("neutral")?GOLD:MUTED;}
    JSONObject obj(JSONObject p,String k){JSONObject v=p.optJSONObject(k);return v==null?new JSONObject():v;}
    JSONArray arr(JSONObject p,String k){JSONArray v=p.optJSONArray(k);return v==null?new JSONArray():v;}
    String error(JSONObject a){return a.optString("error","");}
    String status(JSONObject a){return obj(a,"summary").optString("status","unavailable");}
    GradientDrawable shape(int fill,int stroke,int corner){GradientDrawable g=new GradientDrawable();g.setColor(fill);g.setCornerRadius(dp(corner));if(stroke!=0)g.setStroke(dp(1),stroke);return g;}
    LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);t.setPadding(0,dp(3),0,dp(3));return t;}
    void add(LinearLayout l,View v){l.addView(v,new LinearLayout.LayoutParams(-1,-2));}
    void weight(LinearLayout l,View v){l.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    void gap(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(-1,dp(n)));}
    LinearLayout card(LinearLayout parent){LinearLayout c=col();c.setBackground(shape(PANEL,LINE,16));c.setPadding(dp(15),dp(12),dp(15),dp(12));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);parent.addView(c,lp);return c;}
    TextView action(String s,Runnable r){TextView b=text(s,14,GREEN,true);b.setGravity(Gravity.CENTER);b.setPadding(dp(11),dp(10),dp(11),dp(10));b.setBackground(shape(0xff20394A,0,10));b.setOnClickListener(v->r.run());return b;}
    void title(LinearLayout l,String s,String sub){add(l,text(s,24,WHITE,true));if(!sub.isEmpty())add(l,text(sub,13,MUTED,false));gap(l,12);}
    void refresh(boolean toastAfter){
        if(busy){if(toastAfter)toast("이미 확인 중입니다");return;}
        busy=true;if(headStatus!=null)headStatus.setText("확인 중");
        io.execute(()->{String message;try{Engine.Outcome o=SyncWorker.engine(getApplicationContext()).run();message=o.failed==0?"확인 완료":"확인 완료 · 실패 "+o.failed+"개";for(JSONObject e:o.events)Notifications.show(getApplicationContext(),e.optString("id"),e.optString("title"),e.optString("body"));}
            catch(Exception e){message="확인 실패: "+e.getMessage();}
            String m=message;runOnUiThread(()->{busy=false;reload();if(page.equals("settings")){if(headStatus!=null)headStatus.setText(checked());}else render();if(toastAfter)toast(m);});});
    }
    /** 설정 변경을 저장합니다. symbol이 있으면 그 종목만 바로 다시 계산합니다. */
    void change(Store.Edit edit,String symbol){
        try{data=store.update(edit);}catch(Exception e){toast(e.getMessage());render();return;}
        render();if(symbol==null)return;
        io.execute(()->{try{Engine.Outcome o=new Engine.Outcome();SyncWorker.engine(getApplicationContext()).one(symbol,o);}catch(Exception ignored){}
            runOnUiThread(()->{reload();if(!page.equals("settings"))render();});});
    }
    JSONObject target(JSONObject s,String symbol)throws Exception{JSONObject a=Store.find(s,symbol);if(a==null)throw new IllegalStateException("종목이 없습니다");return a;}
    String checked(){return data.optString("last_cycle").isEmpty()?"확인 전":"확인 "+time(data.optString("last_cycle"));}
    void render(){
        String now=page+"|"+selected;int y=scroller!=null&&now.equals(shown)?scroller.getScrollY():0;shown=now;
        root=col();root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v,insets)->{if(Build.VERSION.SDK_INT>=30){android.graphics.Insets a=insets.getInsets(WindowInsets.Type.systemBars());v.setPadding(a.left,a.top,a.right,a.bottom);}else v.setPadding(0,insets.getSystemWindowInsetTop(),0,insets.getSystemWindowInsetBottom());return insets;});
        setContentView(root);root.requestApplyInsets();
        LinearLayout top=row();top.setPadding(dp(16),dp(9),dp(16),dp(7));
        TextView brand=text("Market Monitor",21,WHITE,true);weight(top,brand);headStatus=text(busy?"확인 중":checked(),12,busy?GOLD:MUTED,false);top.addView(headStatus);TextView refresh=action("↻",()->refresh(true));top.addView(refresh);add(root,top);
        ScrollView scroll=new ScrollView(this);scroller=scroll;scroll.setFillViewport(true);body=col();body.setPadding(dp(16),dp(12),dp(16),dp(10));scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        switch(page){case "detail":detail();break;case "backtest":backtest();break;case "signals":signals();break;case "alerts":alerts();break;case "events":events();break;case "settings":settings();break;default:home();}
        nav=row();nav.setBackgroundColor(PANEL);String[] ids={"home","signals","alerts","events","settings"};String[] labels={"시세","전략","가격알림","기록","설정"};
        for(int i=0;i<ids.length;i++){String p=ids[i];TextView t=text(labels[i],13,p.equals(page)?GREEN:MUTED,true);t.setGravity(Gravity.CENTER);t.setPadding(0,dp(14),0,dp(14));t.setOnClickListener(v->{page=p;render();});weight(nav,t);}add(root,nav);
        if(y>0)scroll.post(()->scroll.scrollTo(0,y));
    }
    JSONObject asset(String s){try{JSONObject a=Store.find(data,s);return a==null?new JSONObject():a;}catch(JSONException e){return new JSONObject();}}
    ArrayList<String> symbols(){ArrayList<String> a=new ArrayList<>();JSONArray x=arr(data,"assets");for(int i=0;i<x.length();i++)a.add(x.optJSONObject(i).optString("symbol"));return a;}
    void home(){
        LinearLayout r=row();TextView t=text("관심 종목",24,WHITE,true);weight(r,t);r.addView(action("+ 종목 추가",this::addAsset));add(body,r);
        add(body,text("매일 "+clock()+" 자동 확인 · 마지막 "+time(data.optString("last_cycle","")),12,MUTED,false));gap(body,12);
        if(symbols().isEmpty())add(body,text("관심 종목을 추가하세요.",15,MUTED,false));
        for(String s:symbols()){
            JSONObject a=asset(s),q=obj(a,"quote");LinearLayout c=card(body),h=row();LinearLayout names=col();add(names,text(a.optString("name",s),17,WHITE,true));add(names,text(s,12,MUTED,false));weight(h,names);
            LinearLayout values=col();TextView price=text(s.equals(Market.PREMIUM)&&q.has("price")?Engine.value(q):fmt(q.optDouble("price",Double.NaN)),22,WHITE,true);price.setGravity(Gravity.END);add(values,price);
            double ch=q.optDouble("change",Double.NaN);TextView change=text(Double.isFinite(ch)?String.format(Locale.US,"%+.2f%%",ch):q.optString("unit",""),13,Double.isFinite(ch)?ch>=0?GREEN:RED:MUTED,false);change.setGravity(Gravity.END);add(values,change);h.addView(values);add(c,h);
            LinearLayout foot=row();String st=status(a);weight(foot,s.equals(Market.PREMIUM)?text(q.optString("basis",""),12,MUTED,false):text(label(st),13,signalColor(st),true));foot.addView(text(time(q.optString("asof",""))+"  ›",12,MUTED,false));add(c,foot);
            if(!error(a).isEmpty())add(c,text(error(a),12,GOLD,false));
            c.setOnClickListener(v->{selected=s;page="detail";render();});
        }
        add(body,text("시세는 지연될 수 있으며 전략 의견은 규칙 기반 참고 정보입니다.",12,MUTED,false));
    }
    EditText edit(String hint,String value){EditText e=new EditText(this);e.setHint(hint);e.setText(value);e.setSingleLine(true);e.setTextColor(WHITE);e.setHintTextColor(MUTED);return e;}
    LinearLayout dialogBox(){LinearLayout c=col();c.setPadding(dp(20),dp(6),dp(20),dp(4));return c;}
    void addAsset(){LinearLayout c=dialogBox();EditText s=edit("Yahoo 티커 예: AAPL, 005930.KS",""),n=edit("표시 이름 (선택)","");add(c,s);add(c,n);new AlertDialog.Builder(this).setTitle("관심 종목 추가").setView(c).setNegativeButton("취소",null).setPositiveButton("추가",(d,w)->{if(s.getText().toString().trim().isEmpty()){toast("티커를 입력하세요");return;}addAsset(s.getText().toString().trim().toUpperCase(Locale.ROOT),n.getText().toString().trim());}).show();}
    void addAsset(String symbol,String name){
        if(!symbol.matches("[A-Z0-9.^=_-]{1,32}")){toast("Yahoo Finance 티커 형식을 확인하세요");return;}
        if(symbols().contains(symbol)){toast("이미 등록된 종목입니다");return;}
        if(symbols().size()>=50){toast("최대 50개까지 등록할 수 있습니다");return;}
        toast(symbol+" 확인 중");
        io.execute(()->{String message;try{
            String title=name;
            if(symbol.equals(Market.PREMIUM))title=name.isEmpty()?"금 김치 프리미엄":name;
            else{JSONObject meta=new Market(Market::download,null,"").chart(symbol,"5d","1d").getJSONObject("meta");if(title.isEmpty())title=meta.optString("shortName",symbol);}
            String t=title;store.update(s->{if(Store.find(s,symbol)==null)s.getJSONArray("assets").put(symbol.equals(Market.PREMIUM)?Store.asset(symbol,t):Store.asset(symbol,t,Strategies.config("sma",null,true),Strategies.config("rsi",null,true),Strategies.config("macd",null,true)));});
            SyncWorker.engine(getApplicationContext()).one(symbol,new Engine.Outcome());message=t+" 추가됨";
        }catch(Exception e){message=e instanceof FileNotFoundException?symbol+" 종목을 찾을 수 없습니다":"추가하지 못했습니다. 인터넷 연결을 확인하세요.";}
        String m=message;runOnUiThread(()->{reload();if(!page.equals("settings"))render();toast(m);});});
    }
    void detail(){
        JSONObject a=asset(selected);if(a.length()==0){page="home";home();return;}
        JSONObject q=obj(a,"quote");add(body,action("‹ 관심 종목",()->{page="home";render();}));gap(body,12);title(body,a.optString("name"),selected+" · "+q.optString("source","수집 대기"));
        LinearLayout c=card(body);add(c,text(q.has("price")?Engine.value(q):"—",30,WHITE,true));if(q.has("basis"))add(c,text(q.optString("basis"),14,GOLD,false));if(q.has("change_pp"))add(c,text(String.format(Locale.US,"이전 기록 대비 %+.2f%%p",q.optDouble("change_pp")),14,WHITE,false));
        add(c,text("시세 기준 "+time(q.optString("asof","")),12,MUTED,false));if(!error(a).isEmpty())add(c,text(error(a),13,GOLD,false));
        chart(c);
        if(selected.equals(Market.PREMIUM)&&q.has("krx_krw_g")){
            add(c,text("KRX 금  "+fmt(q.optDouble("krx_krw_g"))+" 원/g",15,WHITE,false));add(c,text("국제 금 환산  "+fmt(q.optDouble("international_krw_g"))+" 원/g",15,WHITE,false));
            add(c,text("국제 금  "+fmt(q.optDouble("gold_usd"))+" USD/oz",15,WHITE,false));add(c,text("환율  "+fmt(q.optDouble("usdkrw"))+" 원/달러",15,WHITE,false));
            add(c,text("KRX 마감(한국시간 15:30) 시점의 국제 금값과 환율로 계산합니다.",12,MUTED,false));
        }
        add(c,action("+ 가격 알림",()->addAlert(selected)));
        if(!selected.equals(Market.PREMIUM)){
            gap(body,8);add(body,text("개별 전략",19,WHITE,true));
            add(body,action("최적 전략 찾기 (백테스트)",()->{page="backtest";render();}));gap(body,10);strategyCards(a,true);add(body,action("+ 전략 설정",()->strategyChooser(a)));
        }
        gap(body,10);if(!selected.equals(Market.PREMIUM)){String target=selected;Switch sw=new Switch(this);sw.setText("전략 전환 알림");sw.setTextColor(WHITE);sw.setChecked(a.optBoolean("signal_alert",true));sw.setOnCheckedChangeListener((b,v)->change(s->target(s,target).put("signal_alert",v),null));add(body,sw);}
        gap(body,12);add(body,action("관심 종목 삭제",()->new AlertDialog.Builder(this).setTitle("종목 삭제").setMessage("해당 종목의 등록된 가격 알림도 삭제됩니다.").setNegativeButton("취소",null).setPositiveButton("삭제",(d,w)->{String s=selected;page="home";store.deleteChart(s);change(x->{x.put("assets",Store.without(x.getJSONArray("assets"),"symbol",s));x.put("alerts",Store.without(x.getJSONArray("alerts"),"symbol",s));},null);}).show()));
    }
    void signals(){title(body,"전략 의견","유효 전략 과반수 · 동률/과반수 없음은 중립");
        for(String s:symbols()){JSONObject a=asset(s);if(s.equals(Market.PREMIUM))continue;LinearLayout c=card(body),r=row();weight(r,text(a.optString("name",s),18,WHITE,true));r.addView(text(label(status(a)),17,signalColor(status(a)),true));add(c,r);
            JSONObject counts=obj(obj(a,"summary"),"counts");add(c,text("매수 "+counts.optInt("buy")+"  ·  매도 "+counts.optInt("sell")+"  ·  중립 "+counts.optInt("neutral")+"  ·  미확인 "+counts.optInt("unavailable"),12,MUTED,false));
            if(!error(a).isEmpty())add(c,text("최근 수집 오류 · 이전 신호일 수 있음",13,GOLD,false));
            JSONArray ss=arr(a,"signals");for(int i=0;i<ss.length();i++){JSONObject x=ss.optJSONObject(i);if(x==null)continue;add(c,text(x.optString("name")+"  "+label(x.optString("status"))+"  ·  "+date(x),14,signalColor(x.optString("status")),false));}
            add(c,action("전략 상세 및 수정",()->{selected=s;page="detail";render();}));}
        add(body,text("실제 거래 주문을 실행하지 않습니다. 전략별 조건 충족을 표시하는 참고용 도구입니다.",12,MUTED,false));
    }
    void strategyCards(JSONObject a,boolean editing){
        JSONArray cfg=arr(a,"strategies"), results=arr(a,"signals");JSONObject by=new JSONObject();for(int i=0;i<results.length();i++){JSONObject x=results.optJSONObject(i);if(x!=null)try{by.put(x.optString("kind"),x);}catch(Exception ignored){}}
        for(int i=0;i<cfg.length();i++){JSONObject x=cfg.optJSONObject(i);if(x==null)continue;String kind=x.optString("kind");JSONObject result=obj(by,kind);String name=Strategies.name(kind)+(monthly(x)?" (월봉)":"");
            LinearLayout c=card(body),r=row();weight(r,text(name,16,WHITE,true));r.addView(text(x.optBoolean("enabled")?label(result.optString("status","")):"꺼짐",14,signalColor(result.optString("status")),true));add(c,r);
            add(c,text(result.optString("detail","다음 데이터 수집 후 계산"),13,MUTED,false));add(c,text("확정 봉 "+date(result),12,MUTED,false));
            JSONObject p=obj(x,"params");Iterator<String> keys=p.keys();StringBuilder sb=new StringBuilder();while(keys.hasNext()){String k=keys.next();sb.append(param(k)).append(" ").append(p.optString(k)).append("   ");}add(c,text(sb.toString(),12,MUTED,false));add(c,action("설정 변경",()->strategyEdit(kind,Strategies.name(kind),p,x.optBoolean("enabled"),monthly(x))));}
    }
    void strategyChooser(JSONObject a){
        String[] names=new String[Strategies.KINDS.length];for(int i=0;i<names.length;i++)names[i]=Strategies.name(Strategies.KINDS[i]);
        new AlertDialog.Builder(this).setTitle("전략 선택").setItems(names,(d,i)->{String kind=Strategies.KINDS[i];JSONObject params=null;boolean month=false;JSONArray cfg=arr(a,"strategies");
            for(int j=0;j<cfg.length();j++)if(cfg.optJSONObject(j).optString("kind").equals(kind)){params=obj(cfg.optJSONObject(j),"params");month=monthly(cfg.optJSONObject(j));}
            try{strategyEdit(kind,names[i],params==null?Strategies.params(Strategies.defaults(kind)):params,true,month);}catch(JSONException e){toast("전략을 열 수 없습니다");}}).setNegativeButton("취소",null).show();
    }
    String param(String k){switch(k){case "buy_months":return "매수 기간(개월)";case "sell_months":return "매도 기간(개월)";case "buy_days":return "매수 기간(봉)";case "sell_days":return "매도 기간(봉)";case "fast":return "단기";case "slow":return "장기";case "period":return "기간";case "oversold":return "과매도";case "overbought":return "과매수";case "signal":return "시그널";case "std":return "표준편차 배수";default:return k;}}
    boolean monthly(JSONObject config){return !config.optString("kind").equals("momentum")&&config.optString("interval").equals("1mo");}
    void strategyEdit(String kind,String name,JSONObject params,boolean enabled,boolean month){
        LinearLayout c=dialogBox();Switch sw=new Switch(this);sw.setText("전략 활성화");sw.setChecked(enabled);add(c,sw);Switch mo=new Switch(this);mo.setText("월봉으로 계산");mo.setChecked(month);if(!kind.equals("momentum"))add(c,mo);Map<String,EditText> inputs=new LinkedHashMap<>();Iterator<String> it=params.keys();while(it.hasNext()){String k=it.next();add(c,text(param(k),13,MUTED,true));EditText e=edit(k,params.optString(k));e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);add(c,e);inputs.put(k,e);}
        new AlertDialog.Builder(this).setTitle(name).setView(c).setNegativeButton("취소",null).setPositiveButton("저장",(d,w)->{try{JSONObject p=new JSONObject();for(Map.Entry<String,EditText> e:inputs.entrySet())p.put(e.getKey(),Double.parseDouble(e.getValue().getText().toString()));String symbol=selected;change(s->setStrategy(target(s,symbol),Strategies.config(kind,p,sw.isChecked(),mo.isChecked()?"1mo":"1d"),false),symbol);
            }catch(NumberFormatException e){toast("숫자 형식을 확인하세요");}catch(Exception e){toast(e.getMessage());}}).show();
    }
    /** 같은 종류의 전략을 교체합니다. only면 나머지 전략은 끕니다. */
    static void setStrategy(JSONObject x,JSONObject config,boolean only)throws JSONException{
        String kind=config.getString("kind");JSONArray list=new JSONArray(),old=x.getJSONArray("strategies");boolean found=false;
        for(int i=0;i<old.length();i++){JSONObject y=old.getJSONObject(i);if(y.getString("kind").equals(kind)){list.put(config);found=true;}else list.put(only?y.put("enabled",false):y);}
        if(!found)list.put(config);
        x.put("strategies",list).put("signals",only?new JSONArray():Store.without(x.getJSONArray("signals"),"kind",kind)).put("summary",Strategies.aggregate(x.getJSONArray("signals")));
    }
    Spinner spinner(LinearLayout c,String[] opts){Spinner s=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,opts);a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);add(c,s);return s;}
    void addAlert(String pre){ArrayList<String> sy=symbols();if(sy.isEmpty()){toast("먼저 종목을 추가하세요");return;}LinearLayout c=dialogBox();String[] opts=sy.toArray(new String[0]);Spinner symbol=spinner(c,opts);if(sy.contains(pre))symbol.setSelection(sy.indexOf(pre));Spinner dir=spinner(c,new String[]{"목표값 이상","목표값 이하"});EditText e=edit("목표값 (종목 시세 단위)","");e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);add(c,e);Switch repeat=new Switch(this);repeat.setText("목표값 재돌파마다 반복");add(c,repeat);
        new AlertDialog.Builder(this).setTitle("가격 알림 추가").setView(c).setNegativeButton("취소",null).setPositiveButton("등록",(d,w)->{try{JSONObject rule=new JSONObject().put("id",UUID.randomUUID().toString()).put("symbol",symbol.getSelectedItem().toString()).put("direction",dir.getSelectedItemPosition()==0?"above":"below").put("target",Double.parseDouble(e.getText().toString())).put("repeat",repeat.isChecked()).put("enabled",true).put("armed",true).put("since",LocalDate.now().toString());change(s->s.getJSONArray("alerts").put(rule),null);toast("등록했습니다. 다음 확인 때부터 적용됩니다.");}catch(Exception x){toast("목표값을 확인하세요");}}).show();}
    void alerts(){LinearLayout r=row();weight(r,text("가격 알림",24,WHITE,true));r.addView(action("+ 알림",()->addAlert("")));add(body,r);gap(body,10);JSONArray list=arr(data,"alerts");if(list.length()==0)add(body,text("등록된 알림이 없습니다.",15,MUTED,false));
        for(int i=0;i<list.length();i++){JSONObject x=list.optJSONObject(i);if(x==null)continue;LinearLayout c=card(body),h=row();weight(h,text(x.optString("symbol"),18,WHITE,true));Switch sw=new Switch(this);sw.setChecked(x.optBoolean("enabled"));h.addView(sw);add(c,h);String id=x.optString("id");sw.setOnCheckedChangeListener((b,v)->change(s->{JSONArray l=s.getJSONArray("alerts");for(int j=0;j<l.length();j++)if(l.getJSONObject(j).getString("id").equals(id))l.getJSONObject(j).put("enabled",v).put("armed",true).put("since",LocalDate.now().toString());},null));add(c,text(fmt(x.optDouble("target"))+" "+(x.optString("direction").equals("above")?"이상":"이하"),20,GREEN,true));add(c,text(x.optBoolean("repeat")?"재돌파 반복":"1회",13,MUTED,false));add(c,action("삭제",()->change(s->s.put("alerts",Store.without(s.getJSONArray("alerts"),"id",id)),null)));}
        add(body,text("하루 한 번 확인합니다. 그 사이 일봉의 고가·저가가 목표값에 닿았던 경우도 다음 확인 때 알려드립니다. 김치 프리미엄의 목표값은 % 단위입니다.",12,MUTED,false));}
    void events(){LinearLayout h=row();weight(h,text("알림 기록",24,WHITE,true));h.addView(action("모두 읽음",()->change(s->{JSONArray l=s.getJSONArray("events");for(int j=0;j<l.length();j++)l.getJSONObject(j).put("read",true);},null)));add(body,h);gap(body,10);JSONArray events=arr(data,"events");if(events.length()==0)add(body,text("아직 발생한 알림이 없습니다.",15,MUTED,false));for(int i=0;i<events.length();i++){JSONObject x=events.optJSONObject(i);if(x==null)continue;LinearLayout c=card(body);add(c,text((x.optBoolean("read")?"":"● ")+x.optString("title"),16,x.optBoolean("read")?WHITE:GREEN,true));add(c,text(time(x.optString("time")),12,MUTED,false));add(c,text(x.optString("body"),14,WHITE,false));}}
    String clock(){JSONObject s=obj(data,"settings");return String.format(Locale.US,"%02d:%02d",s.optInt("hour",8),s.optInt("minute",0));}
    Switch option(LinearLayout parent,String label,String key){Switch w=new Switch(this);w.setText(label);w.setTextColor(WHITE);w.setPadding(0,dp(8),0,dp(8));w.setChecked(obj(data,"settings").optBoolean(key,true));w.setOnCheckedChangeListener((b,v)->change(s->s.getJSONObject("settings").put(key,v),null));add(parent,w);return w;}
    void settings(){title(body,"설정","서버 없이 휴대폰이 직접 시세를 확인합니다");
        LinearLayout c=card(body);add(c,text("매일 확인 시각",14,MUTED,true));add(c,text(clock(),30,WHITE,true));add(c,text("휴대폰 시간대 기준 ("+ZoneId.systemDefault().getId()+"). 절전 상태에서는 조금 늦어질 수 있습니다.",12,MUTED,false));gap(c,6);
        add(c,action("시각 변경",()->{JSONObject s=obj(data,"settings");new TimePickerDialog(this,(v,h,m)->{change(x->{x.getJSONObject("settings").put("hour",h).put("minute",m);x.put("last_slot",LocalDateTime.now().toString());},null);Scheduler.schedule(this);toast("다음 확인: "+Scheduler.next(LocalDateTime.now(),h,m).format(DateTimeFormatter.ofPattern("MM/dd HH:mm")));},s.optInt("hour",8),s.optInt("minute",0),true).show();}));
        gap(c,8);add(c,action("지금 확인",()->refresh(true)));
        LinearLayout n=card(body);add(n,text("알림",14,MUTED,true));option(n,"매일 요약 알림","daily_report");option(n,"매월 모멘텀 요약 알림","monthly_report");add(n,text("요약을 꺼도 가격 알림과 전략 전환 알림은 옵니다.",12,MUTED,false));gap(n,6);
        add(n,action("알림 권한 설정",()->startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName()))));gap(n,8);
        add(n,action("배터리 제한 해제 설정",()->{try{startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));}catch(ActivityNotFoundException e){toast("휴대폰 설정에서 앱의 배터리 사용을 '제한 없음'으로 바꾸세요");}}));
        LinearLayout b=card(body);add(b,text("백업",14,MUTED,true));add(b,text("관심 종목, 전략, 가격 알림을 파일로 저장합니다.",12,MUTED,false));gap(b,6);
        add(b,action("백업 파일 저장",()->file(new Intent(Intent.ACTION_CREATE_DOCUMENT).putExtra(Intent.EXTRA_TITLE,"MarketMonitor-"+LocalDate.now()+".json"),21)));gap(b,8);add(b,action("백업 파일 불러오기",()->file(new Intent(Intent.ACTION_OPEN_DOCUMENT),22)));
        LinearLayout g=card(body);add(g,text("KRX 금 예비 데이터 (선택)",14,MUTED,true));add(g,text("기본 출처에서 KRX 금값을 읽지 못할 때만 씁니다. 공공데이터포털 '금융위원회_일반상품시세정보'의 무료 인증키를 입력하세요. 비워 두어도 됩니다.",12,MUTED,false));
        EditText key=edit("인증키 (선택)",obj(data,"settings").optString("gold_key"));add(g,key);add(g,action("인증키 저장",()->{String k=key.getText().toString().trim();change(s->s.getJSONObject("settings").put("gold_key",k),Market.PREMIUM);toast("저장했습니다");}));
        add(body,text("시세는 지연되거나 틀릴 수 있으며 투자 판단의 참고용입니다.\n출처: Yahoo Finance, KRX 금시장(korea-gold-premium), gold-api.com\n장기 시세: World Bank(CC BY 4.0), R. Shiller, datahub.io\n앱 버전 2.1.0",12,MUTED,false));
    }
    void file(Intent i,int code){try{startActivityForResult(i.addCategory(Intent.CATEGORY_OPENABLE).setType(code==21?"application/json":"*/*"),code);}catch(ActivityNotFoundException e){toast("파일 앱을 찾을 수 없습니다");}}
    @Override protected void onActivityResult(int code,int result,Intent i){
        super.onActivityResult(code,result,i);if(result!=RESULT_OK||i==null||i.getData()==null)return;
        try{
            if(code==21){try(OutputStream o=getContentResolver().openOutputStream(i.getData(),"wt")){o.write(Store.export(store.load()).getBytes(StandardCharsets.UTF_8));}toast("백업했습니다");}
            else if(code==22){ByteArrayOutputStream o=new ByteArrayOutputStream();try(InputStream in=getContentResolver().openInputStream(i.getData())){byte[] x=new byte[8192];int n;while((n=in.read(x))!=-1){o.write(x,0,n);if(o.size()>5000000)throw new IOException("파일이 너무 큽니다");}}
                String text=o.toString("UTF-8");data=store.update(s->{Store.restore(s,text);s.put("last_slot",LocalDateTime.now().toString());});Scheduler.schedule(this);page="home";render();toast("백업을 불러왔습니다");refresh(false);}
        }catch(Exception e){toast("파일 처리 실패: "+e.getMessage());}
    }
    List<Market.Bar> history(String symbol){
        if(!symbol.equals(Market.PREMIUM))return store.loadChart(symbol);
        List<Market.Bar> r=new ArrayList<>();JSONArray h=arr(obj(asset(symbol),"quote"),"history");
        for(int i=0;i<h.length();i++){JSONObject x=h.optJSONObject(i);double v=x.optDouble("close");r.add(new Market.Bar(LocalDate.parse(x.optString("date")),v,v,v,v,v));}return r;
    }
    void chart(LinearLayout c){
        boolean premium=selected.equals(Market.PREMIUM);List<Market.Bar> all=history(selected),view=new ArrayList<>();
        if(all.size()<2){add(c,text(premium?"확인한 날의 마감 값이 이틀 이상 쌓이면 그래프가 나타납니다.":"그래프 데이터를 준비 중입니다. 새로고침(↻)을 눌러 주세요.",13,MUTED,false));return;}
        LocalDate last=all.get(all.size()-1).date,from=last.minusMonths(chartMonths);for(Market.Bar b:all)if(!b.date.isBefore(from))view.add(b);
        if(view.size()<2)view=all;
        LinearLayout tabs=row();int[] months={3,6,12,36,60};String[] names={"3개월","6개월","1년","3년","5년"};
        for(int i=0;i<months.length;i++){int m=months[i];boolean on=m==chartMonths;TextView t=text(names[i],13,on?BG:MUTED,true);t.setGravity(Gravity.CENTER);t.setPadding(0,dp(8),0,dp(8));if(on)t.setBackground(shape(GREEN,0,9));t.setOnClickListener(v->{chartMonths=m;render();});weight(tabs,t);}
        gap(c,6);add(c,tabs);
        double a=view.get(0).close,b=view.get(view.size()-1).close,diff=premium?b-a:(b/a-1)*100;boolean candles=!premium&&chartMonths<=6;
        add(c,text(String.format(Locale.US,premium?"기간 변화 %+.2f%%p":"기간 수익률 %+.2f%%",diff)+(candles?" · 일봉":premium?" · 확인한 날의 마감 값":" · 일간 종가"),13,diff>=0?GREEN:RED,false));
        c.addView(new PriceChart(view,candles),new LinearLayout.LayoutParams(-1,dp(230)));
    }
    String paramText(JSONObject p){StringBuilder b=new StringBuilder();Iterator<String> k=p.keys();while(k.hasNext()){String x=k.next();if(b.length()>0)b.append(" · ");b.append(param(x)).append(" ").append(p.optString(x));}return b.toString();}
    String metrics(JSONObject x){return String.format(Locale.US,"연수익률 %+.1f%% · 최대낙폭 %.1f%%\n샤프 %.2f · 방향 적중률 %.0f%%",x.optDouble("cagr"),x.optDouble("mdd"),x.optDouble("sharpe"),x.optDouble("hit"));}
    void backtest(){
        String symbol=selected;JSONObject a=asset(symbol);if(a.length()==0||symbol.equals(Market.PREMIUM)){page="home";home();return;}
        add(body,action("‹ "+a.optString("name"),()->{page="detail";render();}));gap(body,12);title(body,"최적 전략 찾기",a.optString("name")+"의 과거 데이터로 6가지 전략을 비교합니다");
        LinearLayout c=card(body);add(c,text("데이터 주기",13,MUTED,true));LinearLayout f=row();
        for(boolean m:new boolean[]{true,false})choice(f,m?"월간":"일간",m==testMonthly,()->testMonthly=m);add(c,f);gap(c,8);
        add(c,text("검증 기간 (데이터가 짧으면 있는 만큼)",13,MUTED,true));LinearLayout y=row();for(int n:new int[]{10,20,30,50,0})choice(y,n==0?"전체":n+"년",n==testYears,()->testYears=n);add(c,y);gap(c,10);
        boolean running=!testing.isEmpty();
        add(c,action(running?testing+" 계산 중…":"백테스트 시작",()->{if(!testing.isEmpty())return;testing=symbol;progress="";boolean m=testMonthly;int n=testYears;render();
            new Thread(()->{String e="";try{SyncWorker.engine(getApplicationContext()).backtest(symbol,m,n);}catch(IOException x){e="과거 데이터를 받지 못했습니다. 인터넷 연결을 확인하세요.";}catch(JSONException x){e="과거 데이터 형식을 읽지 못했습니다.";}catch(Exception|OutOfMemoryError x){e=x.getMessage()==null?"계산하지 못했습니다.":x.getMessage();}
                String r=e;runOnUiThread(()->{testing="";progress=r;reload();if(page.equals("backtest"))render();else toast(r.isEmpty()?"백테스트 완료":r);});}).start();}));
        if(running)add(c,text("데이터를 받아 계산합니다. 수십 초 걸릴 수 있습니다.",12,MUTED,false));
        if(!progress.isEmpty())add(c,text(progress,13,GOLD,false));
        JSONObject r=a.optJSONObject("backtest");if(r==null||running)return;
        JSONObject hold=obj(r,"hold");JSONArray rows=arr(r,"rows");if(rows.length()==0)return;JSONObject best=rows.optJSONObject(0);String verdict=r.optString("verdict");
        c=card(body);String name=Strategies.name(best.optString("kind"));
        add(c,text(verdict.equals("recommend")?"추천: "+name:verdict.equals("weak")?name+" (근거 약함)":"추천할 전략 없음",21,verdict.equals("recommend")?GREEN:GOLD,true));
        add(c,text(verdict.equals("recommend")?"위험 대비 성과가 단순 보유보다 나았습니다.":verdict.equals("weak")?"단순 보유보다 조금 나았지만 차이가 작아 우연일 수 있습니다.":"위험 대비 성과가 단순 보유를 넘은 전략이 없었습니다.",14,WHITE,false));
        add(c,text((r.optBoolean("monthly")?"월간":"일간")+" 데이터 "+r.optString("from")+" ~ "+r.optString("to")+"\n성과 측정 "+r.optString("test_from")+" 이후 (그 이전은 설정 선택에만 사용)",12,MUTED,false));
        if(r.optInt("averaged")>0)add(c,text("초기 "+r.optInt("averaged")+"개월은 월평균 시세라서 신호를 한 달 늦게 적용했습니다.",12,MUTED,false));
        if(!r.optString("note").isEmpty())add(c,text(r.optString("note"),12,GOLD,false));
        gap(c,6);add(c,text("비교 기준: 단순 보유",14,WHITE,true));add(c,text(String.format(Locale.US,"연수익률 %+.1f%% · 최대낙폭 %.1f%%\n샤프 %.2f · 상승한 기간 %.0f%%",hold.optDouble("cagr"),hold.optDouble("mdd"),hold.optDouble("sharpe"),hold.optDouble("up")),13,MUTED,false));
        for(int i=0;i<rows.length();i++){JSONObject x=rows.optJSONObject(i);c=card(body);String kind=x.optString("kind");boolean month=!kind.equals("momentum")&&x.optString("interval").equals("1mo");
            add(c,text((i+1)+". "+Strategies.name(kind)+(month?" (월봉)":""),17,x.optDouble("sharpe")>hold.optDouble("sharpe")?GREEN:WHITE,true));add(c,text(paramText(obj(x,"params")),13,GOLD,false));add(c,text(metrics(x),13,WHITE,false));
            add(c,text("매매 "+x.optInt("trades")+"회 · 보유 기간 "+Math.round(x.optDouble("held"))+"% · 설정 "+x.optInt("tested")+"개 중 "+x.optInt("better")+"개가 보유보다 우수",12,MUTED,false));gap(c,6);
            add(c,action("이 전략 적용",()->new AlertDialog.Builder(this).setTitle(Strategies.name(kind)+" 적용").setMessage("이 전략만 쓰면 이 종목의 다른 전략은 꺼집니다.").setNeutralButton("취소",null).setNegativeButton("기존 전략에 추가",(d,w)->apply(symbol,x,false)).setPositiveButton("이 전략만 사용",(d,w)->apply(symbol,x,true)).show()));}
        JSONArray now=arr(r,"current");if(now.length()>0){c=card(body);add(c,text("테스트 당시 내 설정",16,WHITE,true));for(int i=0;i<now.length();i++){JSONObject x=now.optJSONObject(i);gap(c,4);add(c,text(Strategies.name(x.optString("kind"))+"  "+paramText(obj(x,"params")),13,GOLD,false));add(c,text(metrics(x),13,WHITE,false));}}
        add(body,text("계산 방식: 매수면 보유, 매도면 현금, 중립이면 직전 상태 유지. 매매마다 비용 0.1%, 현금 이자는 0%로 계산합니다. 각 구간의 설정은 그 이전 데이터만으로 골랐고, 표시된 설정은 전체 기간으로 다시 고른 값입니다. 과거 성과가 미래 수익을 보장하지 않습니다.",12,MUTED,false));
    }
    void apply(String symbol,JSONObject x,boolean only){page="detail";change(s->setStrategy(target(s,symbol),Strategies.config(x.getString("kind"),x.getJSONObject("params"),true,x.optString("interval")),only),symbol);toast("적용했습니다");}
    void choice(LinearLayout l,String label,boolean on,Runnable r){TextView t=text(label,14,on?BG:MUTED,true);t.setGravity(Gravity.CENTER);t.setPadding(0,dp(9),0,dp(9));if(on)t.setBackground(shape(GREEN,0,9));t.setOnClickListener(v->{if(testing.isEmpty()){r.run();render();}});weight(l,t);}

    class PriceChart extends View{
        final List<Market.Bar> bars;final boolean candles;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final Path line=new Path();
        PriceChart(List<Market.Bar> b,boolean c){super(MainActivity.this);bars=b;candles=c;}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);int n=bars.size();double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
            for(Market.Bar b:bars){min=Math.min(min,candles?b.low:b.close);max=Math.max(max,candles?b.high:b.close);}
            double range=Math.max(max-min,1e-5);p.setTextSize(dp(10));p.setStyle(Paint.Style.FILL);
            float label=Math.max(p.measureText(fmt(max)),p.measureText(fmt(min)))+dp(6),left=dp(4),right=getWidth()-label,top=dp(12),bottom=getHeight()-dp(24),step=(right-left)/n;
            for(int k=0;k<5;k++){float y=top+(bottom-top)*k/4f;p.setColor(LINE);p.setStrokeWidth(1);canvas.drawLine(left,y,right,y,p);p.setColor(MUTED);canvas.drawText(fmt(max-range*k/4),right+dp(4),y+dp(4),p);}
            if(candles)for(int i=0;i<n;i++){Market.Bar b=bars.get(i);float x=left+(i+.5f)*step,o=y(b.open,max,range,top,bottom),c=y(b.close,max,range,top,bottom);p.setColor(b.close>=b.open?GREEN:RED);p.setStrokeWidth(Math.max(1,step*.18f));canvas.drawLine(x,y(b.high,max,range,top,bottom),x,y(b.low,max,range,top,bottom),p);canvas.drawRect(x-step*.34f,Math.min(o,c),x+step*.34f,Math.max(Math.min(o,c)+1,Math.max(o,c)),p);}
            else{line.reset();for(int i=0;i<n;i++){float x=left+(i+.5f)*step,v=y(bars.get(i).close,max,range,top,bottom);if(i==0)line.moveTo(x,v);else line.lineTo(x,v);}p.setStyle(Paint.Style.STROKE);p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeWidth(dp(1.6f));p.setColor(GREEN);canvas.drawPath(line,p);p.setStyle(Paint.Style.FILL);}
            p.setColor(MUTED);float foot=getHeight()-dp(6);String a=bars.get(0).date.toString(),m=bars.get(n/2).date.toString(),z=bars.get(n-1).date.toString();
            canvas.drawText(a,left,foot,p);canvas.drawText(m,(left+right-p.measureText(m))/2,foot,p);canvas.drawText(z,right-p.measureText(z),foot,p);
        }
        private float y(double v,double max,double range,float top,float bottom){return top+(float)((max-v)/range)*(bottom-top);}
    }
}
