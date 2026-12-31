import os, sys, tempfile, unittest
from datetime import datetime, timezone, timedelta
from pathlib import Path
import pandas as pd
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
os.environ["APP_TOKEN"]="test-token-at-least-twenty-characters"
import main
from strategies import evaluate, aggregate, validate

def bars(values,freq="D"):
    return pd.DataFrame({"Close":values,"High":[x+0.5 for x in values],"Low":[x-0.5 for x in values]},index=pd.date_range("2020-01-01",periods=len(values),freq=freq))
class Core(unittest.TestCase):
    def test_momentum(self):
        m=bars(list(range(100,125)),"MS")
        self.assertEqual(evaluate("momentum",{"buy_months":18,"sell_months":18},m,m)["status"],"buy")
        m.iloc[-1,m.columns.get_loc("Close")]=50
        self.assertEqual(evaluate("momentum",{},m,m)["status"],"sell")
    def test_donchian_excludes_current(self):
        b=bars([100]*65+[102])
        r=evaluate("donchian",{},b,b)
        self.assertEqual(r["status"],"buy")
        self.assertIn("100.5000",r["detail"])
    def test_rsi(self):
        up=bars(list(range(100,150)))
        down=bars(list(range(150,100,-1)))
        self.assertEqual(evaluate("rsi",{},up,up)["status"],"sell")
        self.assertEqual(evaluate("rsi",{},down,down)["status"],"buy")
        flat=bars([100]*50)
        self.assertEqual(evaluate("rsi",{},flat,flat)["status"],"neutral")
    def test_sma_macd(self):
        b=bars(list(range(100,200)))
        self.assertEqual(evaluate("sma",{},b,b)["status"],"buy")
        self.assertEqual(evaluate("macd",{},b,b)["status"],"buy")
    def test_bollinger(self):
        b=bars([100]*40+[130])
        self.assertEqual(evaluate("bollinger",{},b,b)["status"],"sell")
    def test_majority_and_missing(self):
        self.assertEqual(aggregate([{"status":"buy"},{"status":"neutral"},{"status":"sell"}])["status"],"neutral")
        self.assertEqual(aggregate([{"status":"buy"},{"status":"unavailable"}])["status"],"buy")
        self.assertEqual(aggregate([])["status"],"unavailable")
        self.assertEqual(evaluate("sma",{},bars([100]*5),bars([100]*5))["status"],"unavailable")
    def test_validation(self):
        with self.assertRaises(ValueError):validate("sma",{"fast":50,"slow":20})
        with self.assertRaises(ValueError):validate("rsi",{"period":float("nan")})
    def test_alert_repeat_and_staleness(self):
        now=datetime(2026,1,1,tzinfo=timezone.utc)
        a={"enabled":True,"symbol":"SPY","target":100,"direction":"above","repeat":True,"armed":True}
        def q(p,i=0):return {"price":p,"intraday":True,"asof":(now+timedelta(seconds=i)).isoformat()}
        self.assertTrue(main.check_alarm(a,q(101),now))
        self.assertFalse(main.check_alarm(a,q(102),now))
        self.assertFalse(main.check_alarm(a,q(98,1),now))
        self.assertTrue(main.check_alarm(a,q(102,2),now))
        self.assertFalse(main.check_alarm(a,q(102,-99999),now))
        self.assertFalse(main.check_alarm(a,{"price":101,"intraday":False,"asof":now.isoformat()},now))
    def test_one_shot(self):
        now=datetime.now(timezone.utc); a={"enabled":True,"symbol":"SPY","target":100,"direction":"below","repeat":False,"armed":True}
        self.assertTrue(main.check_alarm(a,{"price":99,"intraday":True,"asof":now.isoformat()},now))
        self.assertFalse(a["enabled"])
    def test_api(self):
        from fastapi.testclient import TestClient
        with tempfile.TemporaryDirectory() as td:
            main.DB=Path(td)/"test.db"
            c=TestClient(main.app); headers={"Authorization":"Bearer "+main.TOKEN}
            self.assertEqual(c.get("/snapshot").status_code,401)
            self.assertEqual(c.get("/snapshot",headers=headers).status_code,200)
            self.assertEqual(c.post("/assets",json={"symbol":"AAPL","name":"Apple"},headers=headers).status_code,200)
            self.assertEqual(c.put("/assets/AAPL/strategies",json={"kind":"sma","params":{"fast":5,"slow":20}},headers=headers).status_code,200)
            self.assertEqual(c.post("/alerts",json={"symbol":"AAPL","direction":"above","target":200},headers=headers).status_code,200)
            self.assertEqual(c.delete("/assets/AAPL",headers=headers).status_code,200)
            self.assertEqual(len(c.get("/snapshot",headers=headers).json()["alerts"]),0)
    def run_cycle(self,statuses):
        from unittest.mock import patch
        idx=pd.date_range(end=datetime.now(timezone.utc)-timedelta(days=1),periods=60)
        b=pd.DataFrame({"Close":100.0,"High":101.0,"Low":99.0},index=idx)
        q={"price":100.0,"asof":datetime.now(timezone.utc).isoformat(),"unit":"USD","intraday":True}
        with tempfile.TemporaryDirectory() as td:
            main.DB=Path(td)/"test.db"; st=main.initial(); st["assets"]={"SPY":st["assets"]["SPY"]}
            st["settings"].update(daily_report=False,monthly_report=False); main.save(st); main.stop.clear()
            for s in statuses:
                r={"kind":"momentum","name":"m","params":{},"status":s,"detail":"","asof":"2026-01-01"}
                with patch.object(main,"fetch",return_value=(q,b,b)),patch.object(main,"evaluate",return_value=r): main.cycle()
            out=main.load(); self.assertIsNone(out["assets"]["SPY"]["error"]); return out["events"]
    def test_signal_alert_only_on_transition(self):
        self.assertEqual(len(self.run_cycle(["buy","buy"])),0)
        self.assertEqual(len(self.run_cycle(["buy","sell"])),1)
    def test_change_uses_previous_day(self):
        from market import change_pct
        b=pd.DataFrame({"Close":[100.0,110.0]},index=pd.to_datetime(["2026-01-01","2026-01-02"],utc=True))
        self.assertEqual(change_pct(110.0,datetime(2026,1,2,20,tzinfo=timezone.utc),b),10.0)
        self.assertEqual(change_pct(121.0,datetime(2026,1,3,tzinfo=timezone.utc),b),10.0)
    def test_non_ascii_token_is_401(self):
        with self.assertRaises(main.HTTPException) as e: main.auth("Bearer 토큰")
        self.assertEqual(e.exception.status_code,401)
if __name__=="__main__":unittest.main()
