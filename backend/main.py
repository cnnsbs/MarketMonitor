import os, json, re, hmac, math, threading, sqlite3, uuid
from datetime import datetime, timezone
from zoneinfo import ZoneInfo
from contextlib import asynccontextmanager, contextmanager
from pathlib import Path
from fastapi import FastAPI, HTTPException, Depends, Header
from pydantic import BaseModel, Field
from strategies import DEFAULTS, NAMES, validate, evaluate, aggregate
from market import fetch, utcnow

DB=Path(os.getenv("DB_PATH","market_monitor.db"))
TOKEN=os.getenv("APP_TOKEN","")
POLL=max(60,int(os.getenv("POLL_SECONDS","300")))
MAX_AGE=max(POLL*2,int(os.getenv("MAX_PRICE_AGE_SECONDS","1200")))
TZ=ZoneInfo(os.getenv("REPORT_TZ","America/Chicago"))
lock=threading.RLock()
stop=threading.Event()
wake=threading.Event()
def ident(): return uuid.uuid4().hex
def iso(): return utcnow().isoformat()
def standard(k,p=None): return {"kind":k,"params":validate(k,p or {}),"enabled":True}
def initial():
    rows=[("GC=F","금 선물",[standard("momentum",{"buy_months":18,"sell_months":18})]),
          ("SI=F","은 선물",[standard("momentum",{"buy_months":8,"sell_months":10})]),
          ("SPY","S&P 500 ETF",[standard("momentum")]),
          ("BTC-USD","비트코인",[standard("donchian")]),
          ("TSLA","테슬라",[standard("donchian",{"buy_days":15,"sell_days":300})]),
          ("KRX-PREMIUM","금 김치 프리미엄",[]),("XAUUSD=X","금 현물 (공급 여부 확인 필요)",[]),("KRW=X","원·달러 환율",[])]
    return {"assets":{s:{"symbol":s,"name":n,"strategies":p,"signals":[],"summary":{"status":"unavailable","counts":{}},"quote":None,"error":"수집 대기","enabled":True,"signal_alert":True} for s,n,p in rows},"alerts":[],"events":[],"devices":[],"reports":{},"last_cycle":None,"settings":{"daily_report":True,"monthly_report":True,"report_hour":8}}
@contextmanager
def connect():
    DB.parent.mkdir(parents=True,exist_ok=True)
    c=sqlite3.connect(DB,timeout=15)
    try:
        c.execute("CREATE TABLE IF NOT EXISTS state (id INTEGER PRIMARY KEY CHECK(id=1), data TEXT NOT NULL)")
        with c: yield c
    finally: c.close()
def load():
    with connect() as c:
        row=c.execute("SELECT data FROM state WHERE id=1").fetchone()
        if row: return json.loads(row[0])
        state=initial(); c.execute("INSERT INTO state VALUES(1,?)",(json.dumps(state,ensure_ascii=False),)); return state
def save(s):
    with connect() as c: c.execute("INSERT OR REPLACE INTO state VALUES(1,?)",(json.dumps(s,ensure_ascii=False,allow_nan=False),))
def auth(authorization:str=Header(default="")):
    if not TOKEN or not hmac.compare_digest(authorization.encode(),("Bearer "+TOKEN).encode()): raise HTTPException(401,"인증 토큰 확인")
def push(tokens,event):
    if not tokens or not os.getenv("GOOGLE_APPLICATION_CREDENTIALS"): return
    try:
        import firebase_admin
        from firebase_admin import messaging
        if not firebase_admin._apps: firebase_admin.initialize_app()
        for token in tokens:
            try:
                messaging.send(messaging.Message(token=token,notification=messaging.Notification(title=event["title"],body=event["body"]),data={"event_id":event["id"]},android=messaging.AndroidConfig(priority="high",notification=messaging.AndroidNotification(channel_id="market_alerts",tag=event["id"]))))
            except messaging.UnregisteredError:
                with lock:
                    st=load(); st["devices"]=[d for d in st["devices"] if d!=token]; save(st)
            except Exception as e: print("FCM:",type(e).__name__,flush=True)
    except Exception as e: print("FCM setup:",type(e).__name__,flush=True)
def event(state,kind,symbol,title,body):
    e={"id":ident(),"kind":kind,"symbol":symbol,"title":title,"body":body,"time":iso(),"read":False}
    state["events"].insert(0,e); state["events"]=state["events"][:1000]; return e
def check_alarm(rule,q,now=None):
    if not rule["enabled"] or not q or not q.get("asof"): return False
    now=now or utcnow()
    try: age=(now-datetime.fromisoformat(q["asof"])).total_seconds()
    except (ValueError,TypeError): return False
    allowed=86400 if rule["symbol"]=="KRX-PREMIUM" else MAX_AGE
    if age<-300 or age>allowed or (not q.get("intraday") and rule["symbol"]!="KRX-PREMIUM"): return False
    if rule.get("last_asof")==q["asof"]: return False
    rule["last_asof"]=q["asof"]
    hit=q["price"]>=rule["target"] if rule["direction"]=="above" else q["price"]<=rule["target"]
    if not hit: rule["armed"]=True; return False
    if not rule.get("armed",True): return False
    rule["armed"]=False
    if not rule["repeat"]: rule["enabled"]=False
    return True
KOREAN={"buy":"매수","sell":"매도","neutral":"중립","unavailable":"데이터 부족"}
def cycle():
    with lock: symbols=list(load()["assets"])
    for symbol in symbols:
        if stop.is_set(): return
        with lock:
            a=load()["assets"].get(symbol)
            if not a or not a["enabled"]: continue
        try:
            q,b,m=fetch(symbol)
            with lock:
                st=load(); a=st["assets"].get(symbol)
                if not a or not a["enabled"]: continue
                prev={x["kind"]:x for x in a["signals"]}; new=[]
                if symbol!="KRX-PREMIUM":
                    # Stale bars may be viewed, but suppress signal alerts if last completed day > 7 days old.
                    fresh=not b.empty and (utcnow().date()-b.index[-1].date()).days<=7
                    new=[evaluate(x["kind"],x["params"],b,m) for x in a["strategies"] if x["enabled"]]
                else: fresh=False
                a.update(quote=q,signals=new,summary=aggregate(new),error=None,updated_at=iso())
                ev=[]
                for signal in new:
                    before=prev.get(signal["kind"],{})
                    if before and fresh and a["signal_alert"] and signal["status"]!="unavailable" and before["status"]!=signal["status"]:
                        ev.append(event(st,"signal",symbol,f"{a['name']} · {signal['name']} {KOREAN[signal['status']]}",signal["detail"]+" · "+str(signal["asof"])))
                for rule in st["alerts"]:
                    if rule["symbol"]==symbol and check_alarm(rule,q):
                        ev.append(event(st,"price",symbol,f"{a['name']} 가격 조건 도달",f"{q['price']:,.4f} {q['unit']} · 목표 {rule['target']:,.4f} ({'이상' if rule['direction']=='above' else '이하'})"))
                save(st); tokens=st["devices"][:]
            for item in ev: push(tokens,item)
        except Exception as e:
            with lock:
                st=load()
                if symbol in st["assets"]:
                    msg=str(e)
                    for secret in (TOKEN,os.getenv("TWELVE_DATA_API_KEY","")):
                        if secret: msg=msg.replace(secret,"[redacted]")
                    st["assets"][symbol]["error"]=msg[:240]; save(st)
    with lock:
        st=load(); local=utcnow().astimezone(TZ); ev=[]; st["last_cycle"]=iso()
        # Reports once per local day and once per month after configured hour. Monthly report on first day observed.
        settings=st["settings"]
        if local.hour>=settings["report_hour"]:
            for kind,key,enabled in [("daily",local.strftime("%Y-%m-%d"),settings["daily_report"]),("monthly",local.strftime("%Y-%m"),settings["monthly_report"])]:
                if enabled and st["reports"].get(kind)!=key:
                    lines=[]
                    for a in st["assets"].values():
                        if not a["enabled"]: continue
                        q=a["quote"]; sig=a["signals"]
                        if kind=="monthly": sig=[s for s in sig if s["kind"]=="momentum"]
                        if kind=="monthly" and not sig: continue
                        lines.append(f"{a['name']}: "+("데이터 오류" if a["error"] else (f"{q['price']:,.4f} {q['unit']}" if q else "수집 대기"))+(" · "+", ".join(f"{s['name']} {KOREAN[s['status']]}" for s in sig) if sig and not a["error"] else ""))
                    ev.append(event(st,"report","",("일간" if kind=="daily" else "월간")+" 모니터링 리포트","\n".join(lines) or "대상 없음"))
                    st["reports"][kind]=key
        save(st); tokens=st["devices"][:]
    for item in ev: push(tokens,item)
def loop():
    while not stop.is_set():
        try: cycle()
        except Exception as e: print("Cycle error",type(e).__name__,flush=True)
        wake.wait(POLL); wake.clear()
@asynccontextmanager
async def lifespan(app):
    if len(TOKEN)<20 or TOKEN.startswith("replace-with"): raise RuntimeError("APP_TOKEN을 20자 이상의 임의 값으로 설정하세요")
    with lock: load()
    stop.clear(); t=threading.Thread(target=loop,daemon=True); t.start()
    yield
    stop.set(); wake.set(); t.join(timeout=2)
app=FastAPI(title="Market Monitor",lifespan=lifespan,docs_url=None,redoc_url=None,openapi_url=None,dependencies=[Depends(auth)])
class Asset(BaseModel):
    symbol:str=Field(min_length=1,max_length=32)
    name:str=Field(default="",max_length=80)
class Strategy(BaseModel):
    kind:str
    params:dict=Field(default_factory=dict)
    enabled:bool=True
class Alert(BaseModel):
    symbol:str
    direction:str
    target:float
    repeat:bool=False
class Flag(BaseModel):
    enabled:bool
class Device(BaseModel):
    token:str=Field(min_length=10,max_length=4096)
class Settings(BaseModel):
    daily_report:bool
    monthly_report:bool
    report_hour:int=Field(ge=0,le=23)
def asset(st,symbol):
    if symbol not in st["assets"]: raise HTTPException(404,"종목 없음")
    return st["assets"][symbol]
@app.get("/snapshot")
def snapshot():
    with lock:
        st=load()
        return {k:v for k,v in st.items() if k not in ("devices","reports")}|{"server_time":iso(),"poll_seconds":POLL,"timezone":str(TZ),"push_configured":bool(os.getenv("GOOGLE_APPLICATION_CREDENTIALS")),"strategy_catalog":[{"kind":k,"name":NAMES[k],"params":v} for k,v in DEFAULTS.items()]}
@app.post("/assets")
def add(x:Asset):
    symbol=x.symbol.strip().upper()
    if not re.fullmatch(r"[A-Z0-9.^=_-]{1,32}",symbol): raise HTTPException(400,"Yahoo Finance 티커 형식 오류")
    with lock:
        st=load()
        if symbol in st["assets"]: raise HTTPException(409,"이미 등록된 종목")
        if len(st["assets"])>=50: raise HTTPException(400,"최대 50개")
        st["assets"][symbol]={"symbol":symbol,"name":x.name.strip() or symbol,"strategies":[standard("sma"),standard("rsi"),standard("macd")],"signals":[],"summary":{"status":"unavailable","counts":{}},"quote":None,"error":"수집 대기","enabled":True,"signal_alert":True}; save(st)
    wake.set(); return {"ok":True}
@app.delete("/assets/{symbol}")
def remove(symbol:str):
    with lock:
        st=load(); asset(st,symbol); del st["assets"][symbol]; st["alerts"]=[a for a in st["alerts"] if a["symbol"]!=symbol]; save(st)
    return {"ok":True}
@app.put("/assets/{symbol}/signal-alert")
def signal_flag(symbol:str,x:Flag):
    with lock: st=load(); asset(st,symbol)["signal_alert"]=x.enabled; save(st)
    return {"ok":True}
@app.put("/assets/{symbol}/strategies")
def strategies(symbol:str,x:Strategy):
    try: p=validate(x.kind,x.params)
    except ValueError as e: raise HTTPException(400,str(e))
    with lock:
        st=load(); a=asset(st,symbol)
        if symbol=="KRX-PREMIUM": raise HTTPException(400,"프리미엄은 가격 알림만 지원")
        a["strategies"]=[v for v in a["strategies"] if v["kind"]!=x.kind]+[{"kind":x.kind,"params":p,"enabled":x.enabled}]
        a["signals"]=[v for v in a["signals"] if v["kind"]!=x.kind]; a["summary"]=aggregate(a["signals"]); save(st)
    wake.set(); return {"ok":True}
@app.post("/alerts")
def add_alert(x:Alert):
    if x.direction not in ("above","below") or not math.isfinite(x.target) or (x.symbol!="KRX-PREMIUM" and x.target<=0): raise HTTPException(400,"가격 조건 오류")
    with lock:
        st=load(); asset(st,x.symbol)
        st["alerts"].append(x.model_dump()|{"id":ident(),"enabled":True,"armed":True,"last_asof":None}); save(st)
    wake.set(); return {"ok":True}
@app.delete("/alerts/{id}")
def del_alert(id:str):
    with lock: st=load(); st["alerts"]=[a for a in st["alerts"] if a["id"]!=id]; save(st)
    return {"ok":True}
@app.put("/alerts/{id}")
def enable_alert(id:str,x:Flag):
    with lock:
        st=load(); a=next((a for a in st["alerts"] if a["id"]==id),None)
        if a is None: raise HTTPException(404,"알림 없음")
        a.update(enabled=x.enabled,armed=True,last_asof=None); save(st)
    wake.set(); return {"ok":True}
@app.post("/devices")
def register(x:Device):
    with lock:
        st=load()
        if x.token not in st["devices"]: st["devices"].append(x.token); save(st)
    return {"ok":True}
@app.post("/events/read")
def read_events():
    with lock:
        st=load()
        for e in st["events"]: e["read"]=True
        save(st)
    return {"ok":True}
@app.put("/settings")
def configure(x:Settings):
    with lock: st=load(); st["settings"]=x.model_dump(); save(st)
    return {"ok":True}
@app.post("/refresh")
def refresh():
    wake.set(); return {"ok":True}
