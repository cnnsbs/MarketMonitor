"""Rule-based signals, not forecasts. Input: completed OHLC bars ordered oldest first."""
import math
import pandas as pd

DEFAULTS = {
    "momentum": {"buy_months": 12, "sell_months": 12},
    "donchian": {"buy_days": 50, "sell_days": 65},
    "sma": {"fast": 20, "slow": 50},
    "rsi": {"period": 14, "oversold": 30, "overbought": 70},
    "macd": {"fast": 12, "slow": 26, "signal": 9},
    "bollinger": {"period": 20, "std": 2.0},
}
NAMES = {"momentum":"월간 모멘텀", "donchian":"Donchian 채널", "sma":"이동평균 추세", "rsi":"RSI 역추세", "macd":"MACD 추세", "bollinger":"볼린저밴드 역추세"}

def validate(kind, params):
    if kind not in DEFAULTS: raise ValueError("지원하지 않는 전략")
    if set(params) - set(DEFAULTS[kind]): raise ValueError("알 수 없는 파라미터")
    p = {**DEFAULTS[kind], **params}
    for k, v in p.items():
        if isinstance(v, bool) or not isinstance(v,(int,float)) or not math.isfinite(v): raise ValueError(k)
        if k == "std":
            if not 0.1 <= v <= 5: raise ValueError(k)
        elif int(v)!=v or not 1 <= v <= (36 if k.endswith("months") else 500): raise ValueError(k)
        else: p[k]=int(v)
    if kind in ("sma","macd") and p["fast"] >= p["slow"]: raise ValueError("fast < slow 필요")
    if kind=="rsi" and not 0<p["oversold"]<p["overbought"]<100: raise ValueError("RSI 범위 오류")
    return p

def result(kind, p, status, detail, asof=None):
    return {"kind":kind,"name":NAMES[kind],"params":p,"status":status,"detail":detail,"asof":asof}

def evaluate(kind, raw, bars, monthly):
    p=validate(kind,raw)
    source=monthly if kind=="momentum" else bars
    def out(status, detail):
        return result(kind,p,status,detail,str(source.index[-1].date()) if len(source) else None)
    def no(): return out("unavailable","확정 봉 데이터 부족")
    if len(source)==0: return no()
    c=source["Close"].astype(float)
    last=float(c.iloc[-1])
    if not math.isfinite(last) or last<=0: return no()
    if kind=="momentum":
        b,s=p["buy_months"],p["sell_months"]
        if len(c)<=max(b,s): return no()
        base_b=float(c.iloc[-b-1]); base_s=float(c.iloc[-s-1])
        if base_b<=0 or base_s<=0: return no()
        mb=last/base_b-1; ms=last/base_s-1
        if not all(map(math.isfinite,(mb,ms))): return no()
        return out("sell" if ms<0 else "buy" if mb>0 else "neutral",f"매수 {b}M {mb:+.2%} · 매도 {s}M {ms:+.2%} (매도 우선)")
    if kind=="donchian":
        b,s=p["buy_days"],p["sell_days"]
        if len(c)<=max(b,s): return no()
        hi=float(bars["High"].iloc[-b-1:-1].max()); lo=float(bars["Low"].iloc[-s-1:-1].min())
        return out("buy" if last>hi else "sell" if last<lo else "neutral",f"상단 {hi:,.4f} · 하단 {lo:,.4f} · 종가 {last:,.4f}")
    if kind=="sma":
        if len(c)<p["slow"]: return no()
        a=float(c.tail(p["fast"]).mean()); b=float(c.tail(p["slow"]).mean())
        return out("buy" if a>b else "sell" if a<b else "neutral",f"SMA {p['fast']}: {a:,.4f} · SMA {p['slow']}: {b:,.4f}")
    if kind=="rsi":
        n=p["period"]
        if len(c)<=n: return no()
        d=c.diff().dropna(); g=d.clip(lower=0); l=-d.clip(upper=0)
        ag=float(g.iloc[:n].mean()); al=float(l.iloc[:n].mean())
        for x,y in zip(g.iloc[n:],l.iloc[n:]): ag=(ag*(n-1)+x)/n; al=(al*(n-1)+y)/n
        r=50 if ag==al==0 else 100 if al==0 else 100-100/(1+ag/al)
        return out("buy" if r<=p["oversold"] else "sell" if r>=p["overbought"] else "neutral",f"RSI {r:.2f} · 기준 {p['oversold']}/{p['overbought']}")
    if kind=="macd":
        if len(c)<p["slow"]+p["signal"]: return no()
        mac=c.ewm(span=p["fast"],adjust=False).mean()-c.ewm(span=p["slow"],adjust=False).mean()
        sig=mac.ewm(span=p["signal"],adjust=False).mean()
        a=float(mac.iloc[-1]); b=float(sig.iloc[-1])
        return out("buy" if a>b else "sell" if a<b else "neutral",f"MACD {a:.5f} · Signal {b:.5f}")
    n=p["period"]
    if len(c)<n: return no()
    m=float(c.tail(n).mean()); sd=float(c.tail(n).std(ddof=0))*p["std"]
    return out("buy" if last<m-sd else "sell" if last>m+sd else "neutral",f"하단 {m-sd:,.4f} · 상단 {m+sd:,.4f}")

def aggregate(signals):
    counts={k:sum(s["status"]==k for s in signals) for k in ("buy","sell","neutral","unavailable")}
    b,s,n=(counts[k] for k in ("buy","sell","neutral"))
    total=b+s+n
    status="unavailable" if not total else "buy" if b>total/2 else "sell" if s>total/2 else "neutral"
    return {"status":status,"counts":counts}
