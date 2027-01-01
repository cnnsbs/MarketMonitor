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
    JSONObject data=new JSONObject(); LinearLayout root,body,nav; TextView headStatus; String page="home",selected="",shown=""; ScrollView scroller; boolean busy=false;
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
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putString("page",page.equals("detail")?"home":page);out.putString("selected",selected);}
    @Override public void onBackPressed(){if(!page.equals("home")){page="home";render();}else super.onBackPressed();}
    @Override protected void onResume(){super.onResume();String before=data.optString("last_cycle");reload();if(!busy&&!before.equals(data.optString("last_cycle"))&&!page.equals("settings"))render();}
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
    void reload(){try{data=store.load();}catch(Exception ignored){}}
    /** 마지막 확인이 30분 넘게 지났으면 앱을 열 때 새로 수집합니다. */
    boolean stale(){try{return Duration.between(Instant.parse(data.optString("last_cycle")),Instant.now()).toMinutes()>=30;}catch(Exception e){return true;}}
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
        switch(page){case "detail":detail();break;case "signals":signals();break;case "alerts":alerts();break;case "events":events();break;case "settings":settings();break;default:home();}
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
        JSONArray hist=arr(q,"history");if(hist.length()>1){add(c,text(selected.equals(Market.PREMIUM)?"마감 프리미엄 추이 (%) · 앱이 확인한 날만 기록":"최근 확정 일봉 · 120개 캔들",13,MUTED,false));c.addView(new PriceChart(hist),new LinearLayout.LayoutParams(-1,dp(220)));}
        if(selected.equals(Market.PREMIUM)&&q.has("krx_krw_g")){
            add(c,text("KRX 금  "+fmt(q.optDouble("krx_krw_g"))+" 원/g",15,WHITE,false));add(c,text("국제 금 환산  "+fmt(q.optDouble("international_krw_g"))+" 원/g",15,WHITE,false));
            add(c,text("국제 금  "+fmt(q.optDouble("gold_usd"))+" USD/oz",15,WHITE,false));add(c,text("환율  "+fmt(q.optDouble("usdkrw"))+" 원/달러",15,WHITE,false));
            add(c,text("KRX 마감(한국시간 15:30) 시점의 국제 금값과 환율로 계산합니다.",12,MUTED,false));
        }
        add(c,action("+ 가격 알림",()->addAlert(selected)));
        if(!selected.equals(Market.PREMIUM)){
            gap(body,8);add(body,text("개별 전략",19,WHITE,true));
            strategyCards(a,true);add(body,action("+ 전략 설정",()->strategyChooser(a)));
        }
        gap(body,10);if(!selected.equals(Market.PREMIUM)){String target=selected;Switch sw=new Switch(this);sw.setText("전략 전환 알림");sw.setTextColor(WHITE);sw.setChecked(a.optBoolean("signal_alert",true));sw.setOnCheckedChangeListener((b,v)->change(s->target(s,target).put("signal_alert",v),null));add(body,sw);}
        gap(body,12);add(body,action("관심 종목 삭제",()->new AlertDialog.Builder(this).setTitle("종목 삭제").setMessage("해당 종목의 등록된 가격 알림도 삭제됩니다.").setNegativeButton("취소",null).setPositiveButton("삭제",(d,w)->{String s=selected;page="home";change(x->{x.put("assets",Store.without(x.getJSONArray("assets"),"symbol",s));x.put("alerts",Store.without(x.getJSONArray("alerts"),"symbol",s));},null);}).show()));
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
        for(int i=0;i<cfg.length();i++){JSONObject x=cfg.optJSONObject(i);if(x==null)continue;String kind=x.optString("kind");JSONObject result=obj(by,kind);String name=Strategies.name(kind);
            LinearLayout c=card(body),r=row();weight(r,text(name,16,WHITE,true));r.addView(text(x.optBoolean("enabled")?label(result.optString("status","")):"꺼짐",14,signalColor(result.optString("status")),true));add(c,r);
            add(c,text(result.optString("detail","다음 데이터 수집 후 계산"),13,MUTED,false));add(c,text("확정 봉 "+date(result),12,MUTED,false));
            JSONObject p=obj(x,"params");Iterator<String> keys=p.keys();StringBuilder sb=new StringBuilder();while(keys.hasNext()){String k=keys.next();sb.append(param(k)).append(" ").append(p.optString(k)).append("   ");}add(c,text(sb.toString(),12,MUTED,false));String n=name;add(c,action("설정 변경",()->strategyEdit(kind,n,p,x.optBoolean("enabled"))));}
    }
    void strategyChooser(JSONObject a){
        String[] names=new String[Strategies.KINDS.length];for(int i=0;i<names.length;i++)names[i]=Strategies.name(Strategies.KINDS[i]);
        new AlertDialog.Builder(this).setTitle("전략 선택").setItems(names,(d,i)->{String kind=Strategies.KINDS[i];JSONObject params=null;JSONArray cfg=arr(a,"strategies");
            for(int j=0;j<cfg.length();j++)if(cfg.optJSONObject(j).optString("kind").equals(kind))params=obj(cfg.optJSONObject(j),"params");
            try{strategyEdit(kind,names[i],params==null?Strategies.params(Strategies.defaults(kind)):params,true);}catch(JSONException e){toast("전략을 열 수 없습니다");}}).setNegativeButton("취소",null).show();
    }
    String param(String k){switch(k){case "buy_months":return "매수 기간(개월)";case "sell_months":return "매도 기간(개월)";case "buy_days":return "매수 기간(일)";case "sell_days":return "매도 기간(일)";case "fast":return "단기";case "slow":return "장기";case "period":return "기간";case "oversold":return "과매도";case "overbought":return "과매수";case "signal":return "시그널";case "std":return "표준편차 배수";default:return k;}}
    void strategyEdit(String kind,String name,JSONObject params,boolean enabled){
        LinearLayout c=dialogBox();Switch sw=new Switch(this);sw.setText("전략 활성화");sw.setChecked(enabled);add(c,sw);Map<String,EditText> inputs=new LinkedHashMap<>();Iterator<String> it=params.keys();while(it.hasNext()){String k=it.next();add(c,text(param(k),13,MUTED,true));EditText e=edit(k,params.optString(k));e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);add(c,e);inputs.put(k,e);}
        new AlertDialog.Builder(this).setTitle(name).setView(c).setNegativeButton("취소",null).setPositiveButton("저장",(d,w)->{try{JSONObject p=new JSONObject();for(Map.Entry<String,EditText> e:inputs.entrySet())p.put(e.getKey(),Double.parseDouble(e.getValue().getText().toString()));String symbol=selected;JSONObject config=Strategies.config(kind,p,sw.isChecked());
            change(s->{JSONObject x=target(s,symbol);JSONArray list=new JSONArray(),old=x.getJSONArray("strategies");boolean found=false;for(int i=0;i<old.length();i++){JSONObject y=old.getJSONObject(i);if(y.getString("kind").equals(kind)){list.put(config);found=true;}else list.put(y);}if(!found)list.put(config);
                x.put("strategies",list).put("signals",Store.without(x.getJSONArray("signals"),"kind",kind)).put("summary",Strategies.aggregate(x.getJSONArray("signals")));},symbol);
            }catch(NumberFormatException e){toast("숫자 형식을 확인하세요");}catch(Exception e){toast(e.getMessage());}}).show();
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
        add(body,text("시세는 지연되거나 틀릴 수 있으며 투자 판단의 참고용입니다.\n출처: Yahoo Finance, KRX 금시장(korea-gold-premium), gold-api.com\n앱 버전 2.0.0",12,MUTED,false));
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
    class PriceChart extends View{
        JSONArray bars; Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        PriceChart(JSONArray b){super(MainActivity.this);bars=b;}
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);int start=Math.max(0,bars.length()-120);float w=getWidth(),h=getHeight();double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;for(int i=start;i<bars.length();i++){JSONObject q=bars.optJSONObject(i);if(q!=null){min=Math.min(min,q.optDouble("low"));max=Math.max(max,q.optDouble("high"));}}if(!Double.isFinite(min)||!Double.isFinite(max))return;double range=Math.max(max-min,.00001);float left=dp(6),right=w-dp(56),top=dp(12),bottom=h-dp(24),step=(right-left)/Math.max(1,bars.length()-start);p.setTextSize(dp(10));for(int k=0;k<5;k++){float y=top+(bottom-top)*k/4f;p.setColor(LINE);canvas.drawLine(left,y,right,y,p);p.setColor(MUTED);canvas.drawText(fmt(max-range*k/4),right+dp(3),y+dp(4),p);}
            for(int i=start;i<bars.length();i++){JSONObject q=bars.optJSONObject(i);if(q==null)continue;double o=q.optDouble("open"),c=q.optDouble("close"),hi=q.optDouble("high"),lo=q.optDouble("low");float x=left+(i-start+.5f)*step,yo=top+(float)((max-o)/range)*(bottom-top),yc=top+(float)((max-c)/range)*(bottom-top),yh=top+(float)((max-hi)/range)*(bottom-top),yl=top+(float)((max-lo)/range)*(bottom-top);p.setColor(c>=o?GREEN:RED);p.setStrokeWidth(Math.max(1,step*.18f));canvas.drawLine(x,yh,x,yl,p);canvas.drawRect(x-step*.32f,Math.min(yo,yc),x+step*.32f,Math.max(Math.min(yo,yc)+1,Math.max(yo,yc)),p);}
            p.setColor(MUTED);canvas.drawText(bars.optJSONObject(start).optString("date"),left,h-dp(5),p);String last=bars.optJSONObject(bars.length()-1).optString("date");canvas.drawText(last,right-p.measureText(last),h-dp(5),p);}
    }
}
