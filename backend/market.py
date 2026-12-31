"""Providers; no credentials shipped. Yahoo is best effort/delayed. Optional premium source."""
import os, re, math, time
from datetime import datetime, timezone
import pandas as pd
from zoneinfo import ZoneInfo

def utcnow(): return datetime.now(timezone.utc)
def finite(v):
    v=float(v)
    if not math.isfinite(v): raise ValueError("non-finite price")
    return v

def change_pct(price,stamp,bars):
    """시세 날짜보다 앞선 마지막 종가 대비 등락률. 주말/장 마감 후 0%로 보이는 문제 방지."""
    tz=bars.index.tz
    day=(stamp.astimezone(tz) if tz else stamp).date()
    before=bars[bars.index.date<day]
    return round((price/float(before.Close.iloc[-1])-1)*100,4) if len(before) else None

def yahoo(symbol):
    import yfinance as yf
    t=yf.Ticker(symbol)
    daily=t.history(period="5y",interval="1d",auto_adjust=False,timeout=15)
    if daily.empty: raise ValueError("일봉 데이터 없음")
    daily=daily[[c for c in ["Open","High","Low","Close","Adj Close"] if c in daily.columns]].dropna(subset=["Open","High","Low","Close"]).sort_index()
    if daily.empty: raise ValueError("유효 일봉 없음")
    # Conservative: exclude today's daily bar in exchange timezone, regardless of market close.
    index_tz=daily.index.tz or ZoneInfo("UTC")
    now=utcnow().astimezone(index_tz)
    bars=daily[daily.index.date<now.date()].copy()
    if bars.empty: raise ValueError("확정 일봉 없음")
    monthly=bars[["Adj Close" if "Adj Close" in bars.columns else "Close"]].rename(columns={"Adj Close":"Close"}).resample("ME").last().dropna()
    monthly=monthly[(monthly.index.year*12+monthly.index.month)<(now.year*12+now.month)]
    quote=None
    try:
        intr=t.history(period="5d",interval="5m",auto_adjust=False,timeout=12).dropna(subset=["Close"])
        if not intr.empty:
            stamp=intr.index[-1].to_pydatetime()
            if stamp.tzinfo is None: stamp=stamp.replace(tzinfo=timezone.utc)
            quote={"price":finite(intr.Close.iloc[-1]),"asof":stamp.astimezone(timezone.utc).isoformat(),"source":"Yahoo Finance · 5분봉 (지연 가능)","intraday":True}
    except Exception: pass
    if quote is None:
        stamp=bars.index[-1].to_pydatetime()
        if stamp.tzinfo is None: stamp=stamp.replace(tzinfo=timezone.utc)
        quote={"price":finite(bars.Close.iloc[-1]),"asof":stamp.astimezone(timezone.utc).isoformat(),"source":"Yahoo Finance · 일봉 종가","intraday":False}
    unit="USD/oz" if symbol in ("GC=F","SI=F","XAUUSD=X","XAGUSD=X") else "KRW/USD" if symbol=="KRW=X" else ""
    try: unit=unit or str(t.history_metadata.get("currency") or "")
    except Exception: pass
    quote["unit"]=unit or "거래 통화"
    quote["change"]=change_pct(quote["price"],stamp,bars) if quote["intraday"] else None
    quote["history"]=[{"date":str(i.date()),"close":finite(r.Close),"open":finite(r.Open),"high":finite(r.High),"low":finite(r.Low)} for i,r in bars.tail(120).iterrows()]
    return quote,bars,monthly

def premium():
    # Original user-provided source. Enable only if access is permitted; selectors may change.
    if os.getenv("ENABLE_KRX_PREMIUM","0")!="1": raise ValueError("KRX 수집 미설정: ENABLE_KRX_PREMIUM=1 및 Chrome 필요")
    from selenium import webdriver
    from selenium.webdriver.chrome.options import Options
    from selenium.webdriver.common.by import By
    from selenium.webdriver.support.ui import WebDriverWait
    opts=Options(); opts.add_argument("--headless"); opts.add_argument("--disable-dev-shm-usage")
    if os.getenv("CHROME_NO_SANDBOX")=="1": opts.add_argument("--no-sandbox")
    driver=webdriver.Chrome(options=opts)
    try:
        driver.set_page_load_timeout(25)
        driver.get("https://korea-gold-premium.vercel.app/")
        def parse(d):
            body=d.find_element(By.TAG_NAME,"body").text
            m=re.search(r"김치 프리미엄.*?([+-]\d+(?:\.\d+)?)%",body,re.S)
            return (body,m) if m else False
        body,m=WebDriverWait(driver,20).until(parse)
        q={"price":finite(m.group(1)),"source":"korea-gold-premium.vercel.app","unit":"%","intraday":False,"asof":None,"fetched_at":utcnow().isoformat(),"history":[],"change":None}
        stamp=re.search(r"마지막 업데이트:\s*(\d{4}-\d{2}-\d{2})\s+(\d{2}:\d{2}(?::\d{2})?)",body)
        if stamp and os.getenv("KRX_SOURCE_TZ"):
            q["asof"]=datetime.fromisoformat("T".join(stamp.groups())).replace(tzinfo=ZoneInfo(os.environ["KRX_SOURCE_TZ"])).astimezone(timezone.utc).isoformat()
        for key,pattern in {"international_krw_g":r"국제 금 가격[^\d]*₩([\d,]+)\s*per gram","krx_krw_g":r"KRX 금 가격[^\d]*₩([\d,]+)\s*per gram","usdkrw":r"1 USD = ₩([\d,.]+)"}.items():
            match=re.search(pattern,body,re.S)
            if match: q[key]=finite(match.group(1).replace(",",""))
        return q,pd.DataFrame(),pd.DataFrame()
    finally: driver.quit()

def spot(symbol):
    # Explicit optional provider; keys stay server-side. Data entitlement and API quotas apply.
    import json
    from urllib.request import urlopen
    from urllib.parse import urlencode
    key=os.environ["TWELVE_DATA_API_KEY"]
    ticker={"XAUUSD=X":"XAU/USD","XAGUSD=X":"XAG/USD"}[symbol]
    def series(interval,size):
        url="https://api.twelvedata.com/time_series?"+urlencode({"symbol":ticker,"interval":interval,"outputsize":size,"timezone":"UTC","apikey":key})
        with urlopen(url,timeout=15) as r: payload=json.load(r)
        if "values" not in payload: raise ValueError("Twelve Data: 시세 권한/한도/종목 확인")
        df=pd.DataFrame(payload["values"])
        df.index=pd.to_datetime(df["datetime"],utc=True)
        df=df.rename(columns=str.capitalize).sort_index()
        return df[["Open","High","Low","Close"]].astype(float).dropna()
    daily=series("1day",1500)
    now=utcnow()
    bars=daily[daily.index.date<now.date()]
    if bars.empty: raise ValueError("확정 일봉 없음")
    monthly=bars[["Close"]].resample("ME").last().dropna()
    monthly=monthly[(monthly.index.year*12+monthly.index.month)<(now.year*12+now.month)]
    intr=series("5min",3)
    if intr.empty: raise ValueError("금속 현물 시세 없음")
    v=finite(intr.Close.iloc[-1])
    q={"price":v,"asof":intr.index[-1].isoformat(),"source":"Twelve Data · 5분봉 (지연 가능)","intraday":True,"unit":"USD/oz","change":change_pct(v,intr.index[-1],bars),
       "history":[{"date":str(i.date()),"close":finite(r.Close),"open":finite(r.Open),"high":finite(r.High),"low":finite(r.Low)} for i,r in bars.tail(120).iterrows()]}
    return q,bars,monthly

def fetch(symbol):
    if symbol=="KRX-PREMIUM": return premium()
    if symbol in ("XAUUSD=X","XAGUSD=X") and os.getenv("TWELVE_DATA_API_KEY"): return spot(symbol)
    return yahoo(symbol)
