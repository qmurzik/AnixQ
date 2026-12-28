import tempfile
import sqlite3
import time
import unittest
from pathlib import Path
from contextlib import ExitStack
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

from api import create_app


class LiveTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.stack = ExitStack()
        self.stack.callback(self.temp.cleanup)
        self.path = Path(self.temp.name) / "test.sqlite"
        self.c = self.stack.enter_context(TestClient(create_app(self.path,True)))
        self.a = self.register("alice", "Alice phone")
        self.b = self.register("bob","Bob TV")
        self.tv = self.login("alice","Alice TV")
        self.desktop = self.login("alice","Alice desktop")

    def tearDown(self):
        self.stack.close()

    def register(self,name,device):
        r=self.c.post("/v1/register",json={"username":name,"password":"correct horse battery staple","device":device})
        self.assertEqual(r.status_code,201,r.text)
        return r.json()

    def login(self,name,device):
        r=self.c.post("/v1/login",json={"username":name,"password":"correct horse battery staple","device":device})
        self.assertEqual(r.status_code,200,r.text)
        return r.json()

    def header(self, account):
        return {"Authorization":"Bearer "+account["session"]}

    def connect(self,stack,account,role,origin=None):
        ws=stack.enter_context(self.c.websocket_connect("/v1/live",headers={"origin":origin} if origin else {}))
        ws.send_json({"type":"auth","session":account["session"],"device":"display","role":role})
        ready=ws.receive_json()
        self.assertEqual(ready["type"],"ready")
        self.assertEqual(ready["account_id"],account["account_id"])
        self.assertEqual(ready["session_id"],account["session_id"])
        self.assertEqual(ws.receive_json()["type"],"devices")
        return ws

    def read_devices(self,ws):
        frame=ws.receive_json()
        self.assertEqual(frame["type"],"devices",frame)
        return frame["devices"]

    def ping(self,ws):
        ws.send_json({"type":"ping"})
        self.assertEqual(ws.receive_json(),{"type":"pong"})

    def test_account_isolation_cas_and_replay(self):
        with ExitStack() as stack:
            phone=self.connect(stack,self.a,"phone")
            foreign=self.connect(stack,self.b,"tv")
            tv=self.connect(stack,self.tv,"tv")
            devices=self.read_devices(phone)
            self.assertEqual({d["session_id"] for d in devices},{self.a["session_id"],self.tv["session_id"]})
            # Other account sees no join notification and cannot receive targeted commands.
            self.ping(foreign)
            cmd={"cmd":"toggle","id":"unique-1","at":time.time()}
            phone.send_json({"type":"remote-command","target":self.b["session_id"],"command":cmd})
            self.assertEqual(phone.receive_json()["error"],"device_unavailable")
            self.ping(foreign)
            cmd["id"]="unique-2"
            phone.send_json({"type":"remote-command","target":self.tv["session_id"],"command":cmd})
            frame=tv.receive_json()
            self.assertEqual(frame,{"type":"remote-command","from":self.a["session_id"],"command":cmd})
            # Replayed id is discarded, not delivered.
            phone.send_json({"type":"remote-command","target":self.tv["session_id"],"command":cmd})
            self.ping(tv)
            state={"state":"playing","title":"Example","pos":2.5,"dur":100}
            tv.send_json({"type":"remote-state","state":state})
            self.assertEqual(phone.receive_json(),{"type":"remote-state","from":self.tv["session_id"],"state":state})
            phone.send_json({"type":"devices"})
            self.assertIn({"session_id":self.tv["session_id"],"device":"Alice TV","role":"tv","state":state},
                          self.read_devices(phone))
            self.ping(foreign)
            # No credential relay, even under an otherwise allowed message type.
            tv.send_json({"type":"remote-state","state":{"state":"idle","token":"not forwarded"}})
            self.assertEqual(tv.receive_json()["error"],"invalid_message")
            self.ping(phone)
            # Durable write publishes revision only to peers in same account.
            r=self.c.put("/v1/library",headers=self.header(self.a),json={"revision":0,"document":{"v":1,"progress":{"42":{"pos":9}}}})
            self.assertEqual(r.status_code,200)
            self.assertEqual(tv.receive_json(),{"type":"library","revision":1})
            self.assertEqual(self.c.put("/v1/library",headers=self.header(self.tv),json={"revision":0,"document":{"v":1}}).status_code,409)
            self.ping(phone);self.ping(tv);self.ping(foreign)
            self.assertEqual(self.c.get("/v1/library",headers=self.header(self.tv)).json()["revision"],1)
            self.assertEqual(self.c.get("/v1/library",headers=self.header(self.b)).json()["revision"],0)

    def test_revocation_and_expiry(self):
        with ExitStack() as stack:
            phone=self.connect(stack,self.a,"phone")
            tv=self.connect(stack,self.tv,"tv")
            self.read_devices(phone)
            self.assertEqual(self.c.delete("/v1/sessions/"+self.tv["session_id"],headers=self.header(self.a)).status_code,200)
            self.assertEqual(len(self.read_devices(phone)),1)
            with self.assertRaises(WebSocketDisconnect) as error:
                tv.receive_json()
            self.assertEqual(error.exception.code,4001)
            self.assertEqual(self.c.get("/v1/me",headers=self.header(self.tv)).status_code,401)

    def test_expired_pair_and_sessions(self):
        pair=self.c.post("/v1/pair/init",json={"device":"Expiring TV","role":"tv"}).json()
        with sqlite3.connect(self.path) as db:
            db.execute("UPDATE pairing SET expires=0")
        self.assertEqual(self.c.post("/v1/pair/inspect",json={"user_code":pair["user_code"]},headers=self.header(self.a)).status_code,410)
        self.assertEqual(self.c.post("/v1/pair/poll",json={"device_code":pair["device_code"]}).status_code,410)
        with ExitStack() as stack:
            tv=self.connect(stack,self.tv,"tv")
            with sqlite3.connect(self.path) as db:
                db.execute("UPDATE sessions SET expires=0 WHERE id=?",(self.tv["session_id"],))
            tv.send_json({"type":"devices"})
            with self.assertRaises(WebSocketDisconnect) as error:
                tv.receive_json()
            self.assertEqual(error.exception.code,4001)
        with self.assertRaises(WebSocketDisconnect):
            with self.c.websocket_connect("/v1/live") as ws:
                ws.send_json({"type":"auth","session":"X"*43,"device":"Bad","role":"web"})
                ws.receive_json()

    def test_pairing_once_confirm_then_redeem(self):
        r=self.c.post("/v1/pair/init",json={"device":"New TV","role":"tv"})
        self.assertEqual(r.status_code,201,r.text)
        pair=r.json()
        poll={"device_code":pair["device_code"]}; code={"user_code":pair["user_code"]}
        self.assertEqual(self.c.post("/v1/pair/poll",json=poll).json(),{"status":"pending"})
        self.assertEqual(self.c.post("/v1/pair/confirm",json=code).status_code,401)
        self.assertEqual(self.c.post("/v1/pair/inspect",json=code,headers=self.header(self.a)).json()["device"],"New TV")
        self.assertEqual(self.c.post("/v1/pair/confirm",json=code,headers=self.header(self.a)).status_code,200)
        self.assertEqual(self.c.post("/v1/pair/confirm",json=code,headers=self.header(self.b)).status_code,409)
        approved=self.c.post("/v1/pair/poll",json=poll)
        self.assertEqual(approved.status_code,200,approved.text)
        self.assertEqual(approved.json()["status"],"approved")
        self.assertEqual(approved.json()["account_id"],self.a["account_id"])
        self.assertEqual(self.c.post("/v1/pair/poll",json=poll).status_code,410)
        self.assertEqual(self.c.post("/v1/pair/confirm",json=code,headers=self.header(self.a)).status_code,410)
        self.assertEqual(self.c.get("/v1/me",headers=self.header(approved.json())).status_code,200)

    def test_pair_revoked_approver_and_bounded_origins(self):
        pair=self.c.post("/v1/pair/init",json={"device":"Web remote","role":"web"}).json()
        code={"user_code":pair["user_code"]}
        self.assertEqual(self.c.post("/v1/pair/confirm",json=code,headers=self.header(self.desktop)).status_code,200)
        self.c.post("/v1/logout",headers=self.header(self.desktop))
        self.assertEqual(self.c.post("/v1/pair/poll",json={"device_code":pair["device_code"]}).status_code,410)
        with self.assertRaises(WebSocketDisconnect):
            with self.c.websocket_connect("/v1/live",headers={"origin":"https://untrusted.test"}):
                pass
        with self.assertRaises(WebSocketDisconnect):
            with self.c.websocket_connect("/v1/live?token=bad"):
                pass
        with ExitStack() as stack:
            web=self.connect(stack,self.a,"web","https://qmurzik.github.io")
            self.ping(web)
        response=self.c.options("/v1/pair/init",headers={"Origin":"https://qmurzik.github.io",
            "Access-Control-Request-Method":"POST","Access-Control-Request-Headers":"Authorization,Content-Type"})
        self.assertEqual(response.status_code,200)
        self.assertEqual(response.headers.get("Access-Control-Allow-Origin"),"https://qmurzik.github.io")
        self.assertNotEqual(self.c.get("/v1/health",headers={"origin":"https://untrusted.test"}).headers.get("Access-Control-Allow-Origin"),"*")

    def test_phone_and_desktop_existing_messages(self):
        with ExitStack() as stack:
            phone=self.connect(stack,self.a,"phone")
            phone2=self.connect(stack,self.tv,"phone")
            self.read_devices(phone)
            desktop=self.connect(stack,self.desktop,"desktop")
            self.read_devices(phone);self.read_devices(phone2)
            document={"kind":"presence","model":"Phone","sender":"and-xyz","sent":int(time.time()*1000),"episode":123,"slug":"abc","pos":31.5,"playing":True}
            phone.send_json({"type":"phone","message":document})
            self.assertEqual(phone2.receive_json()["message"],document)
            self.assertEqual(desktop.receive_json()["message"],document)
            cmd={"cmd":"seek:13","id":"9a17","kind":"command"}
            phone.send_json({"type":"remote-command","target":self.desktop["session_id"],"command":cmd})
            self.assertEqual(desktop.receive_json()["command"],cmd)
            state={"kind":"state","playback":{"active":True,"ready":True,"title":"Title","episode":"1","paused":False,"position":12,
                                             "duration":60,"volume":1,"seek":True,"previous":False,"next":True,"skip":True,"full":False}}
            desktop.send_json({"type":"remote-state","state":state})
            self.assertEqual(phone.receive_json()["state"],state)
            self.assertEqual(phone2.receive_json()["state"],state)

if __name__ == "__main__":
    unittest.main()
