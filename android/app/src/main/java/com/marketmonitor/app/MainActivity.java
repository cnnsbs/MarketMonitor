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
import androidx.work.*;
import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;
import org.json.*;
import java.net.URLEncoder;
import java.util.*;
import java.util.concurrent.*;
import java.time.*;
import java.time.format.DateTimeFormatter;

public class MainActivity extends Activity {
    static final int BG=0xff0D1524,PANEL=0xff182438,LINE=0xff2A3C52,WHITE=0xffEDF4FA,MUTED=0xff9AADC4,GREEN=0xff56D6B0,RED=0xffFF838B,GOLD=0xffF5C974;
    final ExecutorService io=Executors.newSingleThreadExecutor();
    JSONObject data=new JSONObject(); LinearLayout root,body,nav; TextView headStatus; String page="home",selected="",shown=""; ScrollView scroller; boolean busy=false;
    final Handler handler=new Handler(Looper.getMainLooper());
    final Runnable periodic=new Runnable(){public void run(){if(!Api.base(MainActivity.this).isEmpty())refresh(false);handler.postDelayed(this,60000);}};
    int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    @Override public void onCreate(Bundle saved){super.onCreate(saved);Notifications.channel(this);
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},6);
        if(FirebaseApp.initializeApp(this)!=null)FirebaseMessaging.getInstance().getToken().addOnSuccessListener(t->{Api.prefs(this).edit().putString("fcm_token",t).apply();schedule();});
        schedule();
        if(getIntent().hasExtra("event_id")||getIntent().getBooleanExtra("events",false))page="events";
        if(saved!=null){page=saved.getString("page","home");selected=saved.getString("selected","");}
        if(Api.base(this).isEmpty())page="settings";
        render();refresh(false);
    }
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);page="events";render();refresh(false);}
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putString("page",page.equals("detail")?"home":page);out.putString("selected",selected);}
    @Override public void onBackPressed(){if(!page.equals("home")&&!Api.base(this).isEmpty()){page="home";render();}else super.onBackPressed();}
    @Override protected void onResume(){super.onResume();handler.removeCallbacks(periodic);handler.postDelayed(periodic,60000);}
    @Override protected void onPause(){handler.removeCallbacks(periodic);super.onPause();}
    @Override protected void onDestroy(){handler.removeCallbacks(periodic);io.shutdownNow();super.onDestroy();}
    void schedule(){
        Constraints c=new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
        WorkManager w=WorkManager.getInstance(this);
        w.enqueueUniquePeriodicWork("market_sync",ExistingPeriodicWorkPolicy.KEEP,new PeriodicWorkRequest.Builder(SyncWorker.class,15,TimeUnit.MINUTES).setConstraints(c).build());
        w.enqueueUniqueWork("market_now",ExistingWorkPolicy.KEEP,new OneTimeWorkRequest.Builder(SyncWorker.class).setConstraints(c).build());
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    String path(String s){try{return URLEncoder.encode(s,"UTF-8").replace("+","%20");}catch(Exception e){return s;}}
    String fmt(double v){if(!Double.isFinite(v))return "—";return String.format(Locale.US,Math.abs(v)<1?"%,.4f":"%,.2f",v);}
    String time(String s){try{return Instant.parse(s).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MM/dd HH:mm z"));}catch(Exception e){return s.isEmpty()||s.equals("null")?"미확인":s;}}
    String date(JSONObject x){return x.isNull("asof")?"—":x.optString("asof","—");}
    String label(String v){switch(v){case "buy":return "매수";case "sell":return "매도";case "neutral":return "중립";default:return "미확인";}}
    int signalColor(String s){return s.equals("buy")?GREEN:s.equals("sell")?RED:s.equals("neutral")?GOLD:MUTED;}
    JSONObject obj(JSONObject p,String k){JSONObject v=p.optJSONObject(k);return v==null?new JSONObject():v;}
    JSONArray arr(JSONObject p,String k){JSONArray v=p.optJSONArray(k);return v==null?new JSONArray():v;}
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
        if(busy||Api.base(this).isEmpty())return;
        busy=true;if(headStatus!=null)headStatus.setText("동기화 중");
        io.execute(()->{try{JSONObject result=Api.call(this,"GET","/snapshot",null);runOnUiThread(()->{boolean keep=!toastAfter&&page.equals("settings")&&data.has("assets");data=result;busy=false;if(!keep)render();else if(headStatus!=null)headStatus.setText("연결됨");if(toastAfter)toast("동기화 완료");});}
        catch(Exception e){runOnUiThread(()->{busy=false;if(headStatus!=null)headStatus.setText("연결 실패");if(toastAfter||!data.has("assets"))toast(e.getMessage());});}});
    }
    void mutate(String method,String endpoint,JSONObject payload){
        if(busy){toast("동기화 중입니다. 잠시 후 다시 시도하세요.");if(!page.equals("settings"))render();return;}
        busy=true;if(headStatus!=null)headStatus.setText("저장 중");
        io.execute(()->{try{Api.call(this,method,endpoint,payload);JSONObject result=Api.call(this,"GET","/snapshot",null);runOnUiThread(()->{data=result;busy=false;render();});}
        catch(Exception e){runOnUiThread(()->{busy=false;toast(e.getMessage());render();});}});
    }
    void render(){
        String now=page+"|"+selected;int y=scroller!=null&&now.equals(shown)?scroller.getScrollY():0;shown=now;
        root=col();root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v,insets)->{if(Build.VERSION.SDK_INT>=30){android.graphics.Insets a=insets.getInsets(WindowInsets.Type.systemBars());v.setPadding(a.left,a.top,a.right,a.bottom);}else v.setPadding(0,insets.getSystemWindowInsetTop(),0,insets.getSystemWindowInsetBottom());return insets;});
        setContentView(root);root.requestApplyInsets();
        LinearLayout top=row();top.setPadding(dp(16),dp(9),dp(16),dp(7));
        TextView brand=text("Market Monitor",21,WHITE,true);weight(top,brand);headStatus=text(busy?"동기화 중":data.has("assets")?"연결됨":"미연결",12,busy?GOLD:MUTED,false);top.addView(headStatus);TextView refresh=action("↻",()->refresh(true));top.addView(refresh);add(root,top);
        ScrollView scroll=new ScrollView(this);scroller=scroll;scroll.setFillViewport(true);body=col();body.setPadding(dp(16),dp(12),dp(16),dp(10));scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        switch(page){case "detail":detail();break;case "signals":signals();break;case "alerts":alerts();break;case "events":events();break;case "settings":settings();break;default:home();}
        nav=row();nav.setBackgroundColor(PANEL);String[] ids={"home","signals","alerts","events","settings"};String[] labels={"시세","전략","가격알림","기록","설정"};
        for(int i=0;i<ids.length;i++){String p=ids[i];TextView t=text(labels[i],13,p.equals(page)?GREEN:MUTED,true);t.setGravity(Gravity.CENTER);t.setPadding(0,dp(14),0,dp(14));t.setOnClickListener(v->{page=p;render();});weight(nav,t);}add(root,nav);
        if(y>0)scroll.post(()->scroll.scrollTo(0,y));
    }
    JSONObject assets(){return obj(data,"assets");}
    ArrayList<String> symbols(){ArrayList<String> a=new ArrayList<>();Iterator<String> i=assets().keys();while(i.hasNext())a.add(i.next());return a;}
    void home(){
        LinearLayout r=row();TextView t=text("관심 종목",24,WHITE,true);weight(r,t);r.addView(action("+ 종목 추가",this::addAsset));add(body,r);
        add(body,text("시세 기준 · "+time(data.optString("last_cycle","")),12,MUTED,false));gap(body,12);
        if(symbols().isEmpty())add(body,text("서버를 연결하거나 관심 종목을 추가하세요.",15,MUTED,false));
        for(String s:symbols()){
            JSONObject a=obj(assets(),s),q=obj(a,"quote");LinearLayout c=card(body),h=row();LinearLayout names=col();add(names,text(a.optString("name",s),17,WHITE,true));add(names,text(s,12,MUTED,false));weight(h,names);
            LinearLayout values=col();TextView price=text(fmt(q.optDouble("price",Double.NaN)),22,WHITE,true);price.setGravity(Gravity.END);add(values,price);
            double ch=q.optDouble("change",Double.NaN);TextView change=text(Double.isFinite(ch)?String.format(Locale.US,"%+.2f%%",ch):q.optString("unit",""),13,Double.isFinite(ch)?ch>=0?GREEN:RED:MUTED,false);change.setGravity(Gravity.END);add(values,change);h.addView(values);add(c,h);
            LinearLayout foot=row();String st=status(a);weight(foot,text(label(st),13,signalColor(st),true));foot.addView(text(time(q.optString("asof",""))+"  ›",12,MUTED,false));add(c,foot);
            if(!a.isNull("error"))add(c,text(a.optString("error"),12,GOLD,false));
            c.setOnClickListener(v->{selected=s;page="detail";render();});
        }
        add(body,text("시세는 지연될 수 있으며 전략 의견은 규칙 기반 참고 정보입니다.",12,MUTED,false));
    }
    EditText edit(String hint,String value){EditText e=new EditText(this);e.setHint(hint);e.setText(value);e.setSingleLine(true);e.setTextColor(WHITE);e.setHintTextColor(MUTED);return e;}
    LinearLayout dialogBox(){LinearLayout c=col();c.setPadding(dp(20),dp(6),dp(20),dp(4));return c;}
    void addAsset(){LinearLayout c=dialogBox();EditText s=edit("Yahoo 티커 예: AAPL, 005930.KS",""),n=edit("표시 이름 (선택)","");add(c,s);add(c,n);new AlertDialog.Builder(this).setTitle("관심 종목 추가").setView(c).setNegativeButton("취소",null).setPositiveButton("추가",(d,w)->{if(s.getText().toString().trim().isEmpty()){toast("티커를 입력하세요");return;}mutate("POST","/assets",Api.json("symbol",s.getText().toString().trim(),"name",n.getText().toString().trim()));}).show();}
    void detail(){
        JSONObject a=obj(assets(),selected);if(a.length()==0){page="home";home();return;}
        JSONObject q=obj(a,"quote");add(body,action("‹ 관심 종목",()->{page="home";render();}));gap(body,12);title(body,a.optString("name"),selected+" · "+q.optString("source","수집 대기"));
        LinearLayout c=card(body);add(c,text(fmt(q.optDouble("price",Double.NaN))+" "+q.optString("unit",""),30,WHITE,true));
        add(c,text("시세 기준 "+time(q.optString("asof","")),12,MUTED,false));if(!a.isNull("error"))add(c,text(a.optString("error"),13,GOLD,false));
        JSONArray hist=arr(q,"history");if(hist.length()>1){add(c,text("최근 확정 일봉 · 120개 캔들",13,MUTED,false));c.addView(new PriceChart(hist),new LinearLayout.LayoutParams(-1,dp(220)));}
        if(selected.equals("KRX-PREMIUM")){for(String k:new String[]{"international_krw_g","krx_krw_g","usdkrw"})if(q.has(k))add(c,text((k.equals("international_krw_g")?"국제 금 환산":k.equals("krx_krw_g")?"KRX 금":"USD/KRW")+"  "+fmt(q.optDouble(k)),15,WHITE,false));}
        add(c,action("+ 가격 알림",()->addAlert(selected)));
        if(!selected.equals("KRX-PREMIUM")){
            gap(body,8);add(body,text("개별 전략",19,WHITE,true));
            strategyCards(a,true);add(body,action("+ 전략 설정",()->strategyChooser(a)));
        }
        gap(body,10);Switch sw=new Switch(this);sw.setText("전략 전환 푸시 알림");sw.setTextColor(WHITE);sw.setChecked(a.optBoolean("signal_alert",true));sw.setOnCheckedChangeListener((b,v)->mutate("PUT","/assets/"+path(selected)+"/signal-alert",Api.json("enabled",v)));add(body,sw);
        gap(body,12);add(body,action("관심 종목 삭제",()->new AlertDialog.Builder(this).setTitle("종목 삭제").setMessage("해당 종목의 등록된 가격 알림도 삭제됩니다.").setNegativeButton("취소",null).setPositiveButton("삭제",(d,w)->{String s=selected;page="home";mutate("DELETE","/assets/"+path(s),null);}).show()));
    }
    void signals(){title(body,"전략 의견","유효 전략 과반수 · 동률/과반수 없음은 중립");
        for(String s:symbols()){JSONObject a=obj(assets(),s);if(s.equals("KRX-PREMIUM"))continue;LinearLayout c=card(body),r=row();weight(r,text(a.optString("name",s),18,WHITE,true));r.addView(text(label(status(a)),17,signalColor(status(a)),true));add(c,r);
            JSONObject counts=obj(obj(a,"summary"),"counts");add(c,text("매수 "+counts.optInt("buy")+"  ·  매도 "+counts.optInt("sell")+"  ·  중립 "+counts.optInt("neutral")+"  ·  미확인 "+counts.optInt("unavailable"),12,MUTED,false));
            if(!a.isNull("error"))add(c,text("최근 수집 오류 · 이전 신호일 수 있음",13,GOLD,false));
            JSONArray ss=arr(a,"signals");for(int i=0;i<ss.length();i++){JSONObject x=ss.optJSONObject(i);if(x==null)continue;add(c,text(x.optString("name")+"  "+label(x.optString("status"))+"  ·  "+date(x),14,signalColor(x.optString("status")),false));}
            add(c,action("전략 상세 및 수정",()->{selected=s;page="detail";render();}));}
        add(body,text("실제 거래 주문을 실행하지 않습니다. 전략별 조건 충족을 표시하는 참고용 도구입니다.",12,MUTED,false));
    }
    void strategyCards(JSONObject a,boolean editing){
        JSONArray cfg=arr(a,"strategies"), results=arr(a,"signals");JSONObject by=new JSONObject();for(int i=0;i<results.length();i++){JSONObject x=results.optJSONObject(i);if(x!=null)try{by.put(x.optString("kind"),x);}catch(Exception ignored){}}
        JSONArray catalog=arr(data,"strategy_catalog");
        for(int i=0;i<cfg.length();i++){JSONObject x=cfg.optJSONObject(i);if(x==null)continue;String kind=x.optString("kind");JSONObject result=obj(by,kind);String name=kind;for(int j=0;j<catalog.length();j++){JSONObject z=catalog.optJSONObject(j);if(z!=null&&z.optString("kind").equals(kind))name=z.optString("name");}
            LinearLayout c=card(body),r=row();weight(r,text(name,16,WHITE,true));r.addView(text(x.optBoolean("enabled")?label(result.optString("status")):"꺼짐",14,signalColor(result.optString("status")),true));add(c,r);
            add(c,text(result.optString("detail","다음 데이터 수집 후 계산"),13,MUTED,false));add(c,text("확정 봉 "+date(result),12,MUTED,false));
            JSONObject p=obj(x,"params");Iterator<String> keys=p.keys();StringBuilder sb=new StringBuilder();while(keys.hasNext()){String k=keys.next();sb.append(k).append("=").append(p.optString(k)).append("  ");}add(c,text(sb.toString(),12,MUTED,false));String n=name;add(c,action("설정 변경",()->strategyEdit(kind,n,p,x.optBoolean("enabled"))));}
    }
    void strategyChooser(JSONObject a){
        JSONArray catalog=arr(data,"strategy_catalog");String[] names=new String[catalog.length()];for(int i=0;i<names.length;i++)names[i]=catalog.optJSONObject(i).optString("name");
        new AlertDialog.Builder(this).setTitle("전략 선택").setItems(names,(d,i)->{JSONObject x=catalog.optJSONObject(i);strategyEdit(x.optString("kind"),x.optString("name"),obj(x,"params"),true);}).setNegativeButton("취소",null).show();
    }
    void strategyEdit(String kind,String name,JSONObject params,boolean enabled){
        LinearLayout c=dialogBox();Switch sw=new Switch(this);sw.setText("전략 활성화");sw.setChecked(enabled);add(c,sw);Map<String,EditText> inputs=new LinkedHashMap<>();Iterator<String> it=params.keys();while(it.hasNext()){String k=it.next();add(c,text(k,13,MUTED,true));EditText e=edit(k,params.optString(k));e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);add(c,e);inputs.put(k,e);}
        new AlertDialog.Builder(this).setTitle(name).setView(c).setNegativeButton("취소",null).setPositiveButton("저장",(d,w)->{try{JSONObject p=new JSONObject();for(Map.Entry<String,EditText> e:inputs.entrySet())p.put(e.getKey(),Double.parseDouble(e.getValue().getText().toString()));mutate("PUT","/assets/"+path(selected)+"/strategies",Api.json("kind",kind,"params",p,"enabled",sw.isChecked()));}catch(Exception e){toast("숫자 형식을 확인하세요");}}).show();
    }
    Spinner spinner(LinearLayout c,String[] opts){Spinner s=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,opts);a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);add(c,s);return s;}
    void addAlert(String pre){ArrayList<String> sy=symbols();if(sy.isEmpty()){toast("먼저 종목을 추가하세요");return;}LinearLayout c=dialogBox();String[] opts=sy.toArray(new String[0]);Spinner symbol=spinner(c,opts);if(sy.contains(pre))symbol.setSelection(sy.indexOf(pre));Spinner dir=spinner(c,new String[]{"목표값 이상","목표값 이하"});EditText e=edit("목표값 (종목 시세 단위)","");e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);add(c,e);Switch repeat=new Switch(this);repeat.setText("목표값 재돌파마다 반복");add(c,repeat);
        new AlertDialog.Builder(this).setTitle("가격 알림 추가").setView(c).setNegativeButton("취소",null).setPositiveButton("등록",(d,w)->{try{mutate("POST","/alerts",Api.json("symbol",symbol.getSelectedItem().toString(),"direction",dir.getSelectedItemPosition()==0?"above":"below","target",Double.parseDouble(e.getText().toString()),"repeat",repeat.isChecked()));}catch(Exception x){toast("목표값을 확인하세요");}}).show();}
    void alerts(){LinearLayout r=row();weight(r,text("가격 알림",24,WHITE,true));r.addView(action("+ 알림",()->addAlert("")));add(body,r);gap(body,10);JSONArray list=arr(data,"alerts");if(list.length()==0)add(body,text("등록된 알림이 없습니다.",15,MUTED,false));
        for(int i=0;i<list.length();i++){JSONObject x=list.optJSONObject(i);if(x==null)continue;LinearLayout c=card(body),h=row();weight(h,text(x.optString("symbol"),18,WHITE,true));Switch sw=new Switch(this);sw.setChecked(x.optBoolean("enabled"));h.addView(sw);add(c,h);String id=x.optString("id");sw.setOnCheckedChangeListener((b,v)->mutate("PUT","/alerts/"+id,Api.json("enabled",v)));add(c,text(fmt(x.optDouble("target"))+" "+(x.optString("direction").equals("above")?"이상":"이하"),20,GREEN,true));add(c,text(x.optBoolean("repeat")?"재돌파 반복":"1회",13,MUTED,false));add(c,action("삭제",()->mutate("DELETE","/alerts/"+id,null)));}
        add(body,text("오래된 시세와 일봉 대체 시세는 가격 알림을 발생시키지 않습니다.",12,MUTED,false));}
    void events(){LinearLayout h=row();weight(h,text("알림 기록",24,WHITE,true));h.addView(action("모두 읽음",()->mutate("POST","/events/read",Api.json())));add(body,h);gap(body,10);JSONArray events=arr(data,"events");if(events.length()==0)add(body,text("아직 발생한 알림이 없습니다.",15,MUTED,false));for(int i=0;i<events.length();i++){JSONObject x=events.optJSONObject(i);if(x==null)continue;LinearLayout c=card(body);add(c,text((x.optBoolean("read")?"":"● ")+x.optString("title"),16,x.optBoolean("read")?WHITE:GREEN,true));add(c,text(time(x.optString("time")),12,MUTED,false));add(c,text(x.optString("body"),14,WHITE,false));}}
    void settings(){title(body,"설정","개인 서버 연결 및 보고서 설정");LinearLayout c=card(body);EditText url=edit("https://your-server.example",Api.base(this)),token=edit("서버 APP_TOKEN",Api.prefs(this).getString("token",""));token.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);add(c,text("HTTPS 서버 주소",14,WHITE,true));add(c,url);add(c,text("인증 토큰",14,WHITE,true));add(c,token);add(c,action("저장 및 연결",()->{String u=url.getText().toString().trim(),t=token.getText().toString().trim();if(!u.startsWith("https://")||t.length()<20){toast("HTTPS 주소와 20자 이상 토큰이 필요합니다.");return;}Api.prefs(this).edit().putString("url",u).putString("token",t).remove("seen").remove("sync_initialized").putBoolean("fcm_registered",false).apply();schedule();refresh(true);}));
        LinearLayout reports=card(body);JSONObject cfg=obj(data,"settings");Switch daily=new Switch(this),monthly=new Switch(this);daily.setText("일간 요약 알림");monthly.setText("월간 모멘텀 요약");daily.setTextColor(WHITE);monthly.setTextColor(WHITE);daily.setChecked(cfg.optBoolean("daily_report",true));monthly.setChecked(cfg.optBoolean("monthly_report",true));add(reports,daily);add(reports,monthly);
        EditText hour=edit("보고 시간 0–23",String.valueOf(cfg.optInt("report_hour",8)));hour.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);add(reports,text("보고 시간 · "+data.optString("timezone","서버 시간대"),13,MUTED,false));add(reports,hour);add(reports,action("보고서 설정 저장",()->{if(!data.has("settings")){toast("먼저 서버에 연결하세요");return;}try{mutate("PUT","/settings",Api.json("daily_report",daily.isChecked(),"monthly_report",monthly.isChecked(),"report_hour",Integer.parseInt(hour.getText().toString())));}catch(Exception e){toast("시간을 확인하세요");}}));
        add(body,action("서버 데이터 새로 수집 요청",()->mutate("POST","/refresh",Api.json())));gap(body,12);
        add(body,text("서버 수집 주기: "+data.optInt("poll_seconds",300)+"초 (데이터 수집 시간 별도)\n서버 푸시 설정: "+(data.optBoolean("push_configured")?"사용":"미설정 · WorkManager 로컬 알림 사용")+"\nFCM 기기 등록: "+(Api.prefs(this).getBoolean("fcm_registered",false)?"등록됨":"미등록")+"\n앱 버전 1.1.0",13,MUTED,false));
    }
    class PriceChart extends View{
        JSONArray bars; Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        PriceChart(JSONArray b){super(MainActivity.this);bars=b;}
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);int start=Math.max(0,bars.length()-120);float w=getWidth(),h=getHeight();double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;for(int i=start;i<bars.length();i++){JSONObject q=bars.optJSONObject(i);if(q!=null){min=Math.min(min,q.optDouble("low"));max=Math.max(max,q.optDouble("high"));}}if(!Double.isFinite(min)||!Double.isFinite(max))return;double range=Math.max(max-min,.00001);float left=dp(6),right=w-dp(56),top=dp(12),bottom=h-dp(24),step=(right-left)/Math.max(1,bars.length()-start);p.setTextSize(dp(10));for(int k=0;k<5;k++){float y=top+(bottom-top)*k/4f;p.setColor(LINE);canvas.drawLine(left,y,right,y,p);p.setColor(MUTED);canvas.drawText(fmt(max-range*k/4),right+dp(3),y+dp(4),p);}
            for(int i=start;i<bars.length();i++){JSONObject q=bars.optJSONObject(i);if(q==null)continue;double o=q.optDouble("open"),c=q.optDouble("close"),hi=q.optDouble("high"),lo=q.optDouble("low");float x=left+(i-start+.5f)*step,yo=top+(float)((max-o)/range)*(bottom-top),yc=top+(float)((max-c)/range)*(bottom-top),yh=top+(float)((max-hi)/range)*(bottom-top),yl=top+(float)((max-lo)/range)*(bottom-top);p.setColor(c>=o?GREEN:RED);p.setStrokeWidth(Math.max(1,step*.18f));canvas.drawLine(x,yh,x,yl,p);canvas.drawRect(x-step*.32f,Math.min(yo,yc),x+step*.32f,Math.max(Math.min(yo,yc)+1,Math.max(yo,yc)),p);}
            p.setColor(MUTED);canvas.drawText(bars.optJSONObject(start).optString("date"),left,h-dp(5),p);String last=bars.optJSONObject(bars.length()-1).optString("date");canvas.drawText(last,right-p.measureText(last),h-dp(5),p);}
    }
}
