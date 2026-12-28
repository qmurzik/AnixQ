import secrets
import tempfile
import time
import unittest
from contextlib import ExitStack
from pathlib import Path
from unittest.mock import patch
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect
from api import create_app


class RoomTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.stack=ExitStack()
        self.stack.callback(self.temp.cleanup)
        self.c=self.stack.enter_context(TestClient(create_app(Path(self.temp.name)/"test.sqlite",True)))
        self.a=self.register("alice")
        self.b=self.register("bob")
        self.code=secrets.token_hex(16)
        self.other_code=secrets.token_hex(16)

    def tearDown(self):
        self.stack.close()

    def register(self,name):
        r=self.c.post("/v1/register",json={"username":name,"device":name,"password":"synthetic room test 1234"})
        self.assertEqual(r.status_code,201,r.text)
        return r.json()

    def headers(self,account):
        return {"Authorization":"Bearer "+account["session"]}

    def handshake(self,stack,room,member,mode,account=None,origin=None,expect_ready=True):
        ws=stack.enter_context(self.c.websocket_connect("/v1/rooms/live",headers={"origin":origin} if origin else {}))
        msg={"type":"hello","room":room,"member":member,"name":member,"mode":mode}
        if account: msg["session"]=account["session"]
        ws.send_json(msg)
        first=ws.receive_json()
        if expect_ready:
            self.assertEqual({k:first[k] for k in ("type","host","room")},{"type":"ready","host":mode=="create","room":room})
        return ws,first

    def ping(self,ws):
        ws.send_json({"type":"ping"})
        self.assertEqual(ws.receive_json(),{"type":"pong"})

    def state(self):
        return {"type":"state","from":"spoofed","name":"spam","sentAt":-1,
                "slug":"yummy:1","titleName":"Synthetic Show","episodeId":-4,"episodeNumber":"1",
                "teamId":-6,"playing":True,"position":15.5,"rate":1.0,"team":"Synthetic Dubbing",
                "catalogSource":"yummy","playbackSource":"yummy","balancer":"Test source","dubbing":"Test",
                "stream":"https://example.invalid/paid?token=secret","kodik":"https://example.invalid/private"}

    def test_invite_isolation_guest_cross_account_join_and_media_authority(self):
        with ExitStack() as stack:
            host,_=self.handshake(stack,self.code,"alice-host","create",self.a)
            outside,_=self.handshake(stack,self.other_code,"bob-host","create",self.b)
            # No discovery: unrelated room never sees host's state.
            host.send_json(self.state()); self.ping(outside)
            guest,_=self.handshake(stack,self.code,"web-guest","join",origin="https://qmurzik.github.io")
            joined=host.receive_json()
            self.assertEqual(joined["type"],"join")
            self.assertEqual(joined["from"],"web-guest")
            state=guest.receive_json()
            self.assertEqual(state["type"],"state")
            self.assertEqual(state["from"],"alice-host")
            self.assertEqual(state["name"],"alice-host")
            self.assertGreater(state["sentAt"],0)
            self.assertNotIn("stream",state);self.assertNotIn("kodik",state)
            # A different signed-in account can join explicitly using the invite.
            other,_=self.handshake(stack,self.code,"bob-peer","join",self.b)
            self.assertEqual(host.receive_json()["from"],"bob-peer")
            self.assertEqual(guest.receive_json()["from"],"bob-peer")
            self.assertEqual(other.receive_json()["position"],15.5)
            # Guest playback cannot override the room.
            fake=self.state();fake["position"]=90
            other.send_json(fake)
            self.assertEqual(other.receive_json(),{"type":"error","error":"host_only"})
            self.assertEqual(other.receive_json()["position"],15.5)
            self.ping(host);self.ping(guest);self.ping(outside)
            guest.send_json({"type":"chat","from":"spoofed","name":"fake","text":"hello"})
            self.assertEqual(host.receive_json()["from"],"web-guest")
            self.assertEqual(other.receive_json()["text"],"hello")
            self.ping(outside)
            guest.send_json({"type":"join"})
            self.assertEqual(host.receive_json()["type"],"join")
            self.assertEqual(other.receive_json()["type"],"join")
            self.assertEqual(guest.receive_json()["position"],15.5)
            # Unknown credentials cannot be forwarded.
            host.send_json({"type":"chat","text":"hi","password":"secret"})
            self.assertEqual(host.receive_json()["error"],"invalid_message")
            self.ping(guest);self.ping(other);self.ping(outside)

    def test_invalid_or_expired_invites_and_host_auth(self):
        with ExitStack() as stack:
            _,bad=self.handshake(stack,self.code,"guest-one","create",expect_ready=False)
            self.assertEqual(bad["error"],"login_required")
            _,bad=self.handshake(stack,"a"*10,"guest-one","join",expect_ready=False)
            self.assertEqual(bad["error"],"room_expired")
            _,bad=self.handshake(stack,self.code,"guest-one","join",expect_ready=False)
            self.assertEqual(bad["error"],"room_expired")
            host,_=self.handshake(stack,self.code,"alice-host","create",self.a)
            _,bad=self.handshake(stack,self.code,"bob-host","create",self.b,expect_ready=False)
            self.assertEqual(bad["error"],"invite_in_use")
            guest,_=self.handshake(stack,self.code,"guest-one","join")
            host.receive_json()
            _,bad=self.handshake(stack,self.code,"guest-one","join",expect_ready=False)
            self.assertEqual(bad["error"],"member_in_use")
            with self.assertRaises(WebSocketDisconnect):
                with self.c.websocket_connect("/v1/rooms/live",headers={"origin":"https://untrusted.test"}):
                    pass
            host.send_json({"type":"leave"})
            with self.assertRaises(WebSocketDisconnect) as error:
                guest.receive_json()
            self.assertEqual(error.exception.code,4004)
            _,bad=self.handshake(stack,self.code,"guest-two","join",expect_ready=False)
            self.assertEqual(bad["error"],"room_expired")
            # Closed capability cannot be reused as a new room.
            _,bad=self.handshake(stack,self.code,"bob-host","create",self.b,expect_ready=False)
            self.assertEqual(bad["error"],"room_expired")

    def test_poll_completion_owner_and_revoked_host(self):
        with ExitStack() as stack:
            host,_=self.handshake(stack,self.code,"alice-host","create",self.a)
            guest,_=self.handshake(stack,self.code,"bob-guest","join",self.b)
            host.receive_json()
            poll={"type":"poll","pollId":"poll1","question":"Next?","options":["A","B"]}
            guest.send_json(poll)
            self.assertEqual(host.receive_json()["type"],"poll")
            host.send_json(poll|{"option":0})
            self.assertEqual(host.receive_json()["error"],"invalid_message")
            host.send_json({"type":"vote","pollId":"poll1","option":1})
            self.assertEqual(guest.receive_json()["option"],1)
            guest.send_json(poll|{"option":1})
            self.assertEqual(host.receive_json()["option"],1)
            # Revocation cuts invite room access and sockets.
            self.assertEqual(self.c.post("/v1/logout",headers=self.headers(self.a)).status_code,200)
            with self.assertRaises(WebSocketDisconnect) as error:
                guest.receive_json()
            self.assertEqual(error.exception.code,4004)
            _,bad=self.handshake(stack,self.code,"guest-two","join",expect_ready=False)
            self.assertEqual(bad["error"],"room_expired")

    def test_host_reconnect_and_expiry(self):
        with ExitStack() as guest_stack:
            with ExitStack() as host_stack:
                host,_=self.handshake(host_stack,self.code,"alice-host","create",self.a)
                guest,_=self.handshake(guest_stack,self.code,"guest-one","join")
                host.receive_json()
                host.send_json(self.state())
                self.assertEqual(guest.receive_json()["type"],"state")
            self.assertEqual(guest.receive_json()["type"],"leave")
            with ExitStack() as waiting_stack:
                waiting,ready=self.handshake(waiting_stack,self.code,"waiting-guest","join")
                self.assertFalse(ready["host_online"])
                self.assertIsInstance(ready["server_time"],(int,float))
                self.ping(waiting)
                self.assertEqual(guest.receive_json()["type"],"join")
            self.assertEqual(guest.receive_json()["type"],"leave")
            # Same authenticated creator and member ID may resume.
            with ExitStack() as host_stack:
                host,_=self.handshake(host_stack,self.code,"alice-host","create",self.a)
                self.assertEqual(guest.receive_json()["type"],"join")
                guest.send_json({"type":"join"})
                self.assertEqual(host.receive_json()["type"],"join")
                self.assertEqual(guest.receive_json()["position"],15.5)
        with patch("rooms.ROOM_TTL",0.05):
            with ExitStack() as stack:
                new,_=self.handshake(stack,self.other_code,"bob-host","create",self.b)
                time.sleep(0.08)
                _,bad=self.handshake(stack,self.other_code,"guest-two","join",expect_ready=False)
                self.assertEqual(bad["error"],"room_expired")
                with self.assertRaises(WebSocketDisconnect):
                    new.receive_json()


if __name__=="__main__":
    unittest.main()
