import tempfile
import unittest
from pathlib import Path
from fastapi.testclient import TestClient
from api import create_app
class AccountsTest(unittest.TestCase):
    def test_full_flow(self):
        with tempfile.TemporaryDirectory() as directory:
            c=TestClient(create_app(Path(directory)/"test.sqlite",True))
            self.assertEqual(c.get("/v1/health").status_code,200)
            def register(name):
                r=c.post("/v1/register",json={"username":name,"password":"correct horse battery staple","device":"test"}); self.assertEqual(r.status_code,201); return r.json()
            def headers(account): return {"Authorization":"Bearer "+account["session"]}
            a=register("alice"); b=register("bob")
            self.assertEqual(c.get("/v1/library").status_code,401)
            doc={"v":1,"watched":{"1":{"eps":["1"]}},"remote":{"key":"don't copy"},"token":"don't copy"}
            self.assertEqual(c.put("/v1/library",headers=headers(a),json={"revision":0,"document":doc}).status_code,200)
            self.assertEqual(c.put("/v1/library",headers=headers(a),json={"revision":0,"document":doc}).status_code,409)
            saved=c.get("/v1/library",headers=headers(a)).json(); self.assertNotIn("remote",saved["document"]); self.assertNotIn("token",saved["document"])
            self.assertEqual(c.get("/v1/library",headers=headers(b)).json()["revision"],0)
            self.assertEqual(c.delete("/v1/sessions/"+a["session_id"],headers=headers(b)).status_code,200)
            self.assertEqual(c.get("/v1/me",headers=headers(a)).status_code,200)
            r=c.post("/v1/recover",json={"username":"alice","recovery_code":a["recovery_code"],"password":"a very new password 123","device":"recovered"})
            self.assertEqual(r.status_code,200); self.assertEqual(c.get("/v1/me",headers=headers(a)).status_code,401)
            self.assertEqual(c.post("/v1/logout",headers=headers(r.json())).status_code,200)
            self.assertEqual(c.get("/v1/me",headers=headers(r.json())).status_code,401)
    def test_closed_registration(self):
        with tempfile.TemporaryDirectory() as directory:
            c=TestClient(create_app(Path(directory)/"test.sqlite"))
            self.assertEqual(c.post("/v1/register",json={}).status_code,503)
if __name__=="__main__": unittest.main()
