"""Staging-only TLS+WebSocket smoke against live gateway. Creates/deletes only synthetic accounts."""
import json, secrets, sqlite3, ssl, sys, time
from pathlib import Path
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from websockets.sync.client import connect
sys.path.insert(0,"/opt/anixq-id")
from api import password_hash, digest

ORIGIN="https://31.77.157.42:8443"
WS=ORIGIN.replace("https:","wss:")
DB=Path("/var/lib/anixq-id/accounts.sqlite3")
ctx=ssl.create_default_context()
def req(method,path,data=None,token=None,expect=200):
    headers={"Accept":"application/json"}
    if data is not None: headers["Content-Type"]="application/json"
    if token: headers["Authorization"]="Bearer "+token
    try:
        with urlopen(Request(ORIGIN+path,json.dumps(data).encode() if data is not None else None,
                             headers,method=method),context=ctx,timeout=10) as r:
            assert r.status == expect, (path,r.status,expect)
            return json.loads(r.read())
    except HTTPError as e:
        assert e.code == expect,(path,e.code,expect)
        return json.loads(e.read())
def seed():
    account=secrets.token_hex(16)
    username="smoke-"+secrets.token_hex(8)
    password=secrets.token_urlsafe(24)
    with sqlite3.connect(DB) as conn:
        conn.execute("PRAGMA foreign_keys=ON")
        conn.execute("INSERT INTO accounts VALUES(?,?,?,?,?)",
            (account,username,password_hash(password),digest(secrets.token_urlsafe(32)),int(time.time())))
        conn.execute("INSERT INTO libraries VALUES(?,0,?)",(account,'{"v":1}'))
    return account,username,password
def login(acc,device):
    return req("POST","/v1/login",{"username":acc[1],"password":acc[2],"device":device})
def send(ws,value): ws.send(json.dumps(value))
def until(ws,kind):
    end=time.monotonic()+8
    while time.monotonic()<end:
        d=json.loads(ws.recv(timeout=max(0.1,end-time.monotonic())))
        if d.get("type")==kind: return d
    raise AssertionError("Missing "+kind)
def attach(ws,s,role):
    send(ws,{"type":"auth","session":s["session"],"device":"synthetic","role":role})
    assert until(ws,"ready")["session_id"]==s["session_id"]
def main():
    accounts=[]
    try:
        h=req("GET","/v1/health");assert h["ok"] and not h["registration_enabled"]
        print("TLS and closed registration OK")
        a=seed();accounts.append(a);b=seed();accounts.append(b)
        p=login(a,"Synthetic phone");t=login(a,"Synthetic TV");q=login(b,"Synthetic outside")
        pt=p["session"];tt=t["session"];qt=q["session"]
        req("GET","/v1/library",expect=401)
        with connect(WS+"/v1/live",ssl=ctx,open_timeout=8) as phone, connect(WS+"/v1/live",ssl=ctx,open_timeout=8) as tv, connect(WS+"/v1/live",ssl=ctx,open_timeout=8) as other:
            attach(phone,p,"phone");attach(tv,t,"tv");attach(other,q,"phone")
            res=req("PUT","/v1/library",{"revision":0,"document":{"v":1,"watched":{"123":{"eps":["1"],"at":1}},"remote":{"key":"never share"}}},pt)
            assert res["revision"]==1 and "remote" not in res["document"]
            assert until(tv,"library")["revision"]==1
            assert req("GET","/v1/library",token=qt)["revision"]==0
            req("PUT","/v1/library",{"revision":0,"document":{"v":1}},pt,409)
            send(phone,{"type":"remote-command","target":t["session_id"],"command":{"cmd":"toggle","id":secrets.token_hex(8),"at":time.time()}})
            assert until(tv,"remote-command")["command"]["cmd"]=="toggle"
            send(other,{"type":"remote-command","target":t["session_id"],"command":{"cmd":"toggle","id":secrets.token_hex(8),"at":time.time()}})
            assert until(other,"error")["error"]=="device_unavailable"
        print("CAS, instant sync, remote command and account isolation OK")
        pair=req("POST","/v1/pair/init",{"device":"Synthetic paired TV","role":"tv"},expect=201)
        code=pair["user_code"];assert req("POST","/v1/pair/inspect",{"user_code":code},pt)["role"]=="tv"
        req("POST","/v1/pair/confirm",{"user_code":code},pt)
        redeemed=req("POST","/v1/pair/poll",{"device_code":pair["device_code"]})
        assert redeemed["account_id"]==a[0] and redeemed["status"]=="approved"
        req("POST","/v1/pair/poll",{"device_code":pair["device_code"]},expect=410)
        print("Explicit pairing and one-use code OK")
        req("PUT","/v1/providers/yummy",{"connected":True},pt)
        states=req("GET","/v1/providers",token=tt)["providers"]
        assert next(x for x in states if x["provider"]=="yummy")["reauth_required"]
        assert not next(x for x in req("GET","/v1/providers",token=qt)["providers"] if x["provider"]=="yummy")["configured"]
        print("Provider metadata/device separation OK")
        room=secrets.token_hex(16)
        with connect(WS+"/v1/rooms/live",ssl=ctx,open_timeout=8) as host, connect(WS+"/v1/rooms/live",ssl=ctx,open_timeout=8) as guest:
            send(host,{"type":"hello","room":room,"member":"smoke-host","name":"Synthetic Host","mode":"create","session":pt})
            assert until(host,"ready")["host"]
            send(guest,{"type":"hello","room":room,"member":"smoke-guest","name":"Synthetic Guest","mode":"join"})
            assert not until(guest,"ready")["host"]
            send(guest,{"type":"chat","text":"synthetic test"})
            assert until(host,"chat")["text"]=="synthetic test"
            send(host,{"type":"leave"})
        print("Private room and guest chat OK")
        req("POST","/v1/logout",{},pt)
        req("GET","/v1/me",token=pt,expect=401)
        print("Session revocation OK")
    finally:
        with sqlite3.connect(DB) as db:
            db.execute("PRAGMA foreign_keys=ON")
            for account,_,_ in accounts: db.execute("DELETE FROM accounts WHERE id=?",(account,))
        print("Synthetic accounts removed")
if __name__=="__main__":main()
