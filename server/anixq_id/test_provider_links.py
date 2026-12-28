import sqlite3
import tempfile
import unittest
from pathlib import Path

from fastapi.testclient import TestClient
from api import create_app


class ProviderLinkTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.path = Path(self.temp.name) / "test.sqlite"
        self.client = TestClient(create_app(self.path, True))
        self.password = "synthetic provider testing password"
        self.alice = self.register("alice")
        self.bob = self.register("bob")
        response = self.client.post(
            "/v1/login",
            json={"username": "alice", "password": self.password, "device": "TV"},
        )
        self.assertEqual(response.status_code, 200)
        self.tv = response.json()

    def tearDown(self):
        self.client.close()
        self.temp.cleanup()

    def register(self, username):
        response = self.client.post(
            "/v1/register",
            json={"username": username, "password": self.password, "device": "Phone"},
        )
        self.assertEqual(response.status_code, 201)
        return response.json()

    @staticmethod
    def headers(account):
        return {"Authorization": "Bearer " + account["session"]}

    def providers(self, account):
        response = self.client.get("/v1/providers", headers=self.headers(account))
        self.assertEqual(response.status_code, 200)
        return {p["provider"]: p for p in response.json()["providers"]}

    def update(self, account, provider, value):
        return self.client.put(
            "/v1/providers/" + provider, headers=self.headers(account), json=value
        )

    def test_local_connection_and_account_isolation(self):
        before = self.providers(self.alice)
        self.assertEqual(set(before), {"animelib", "shikimori", "yummy"})
        self.assertFalse(before["yummy"]["configured"])
        connected = self.update(self.alice, "yummy", {"connected": True})
        self.assertEqual(connected.status_code, 200)
        self.assertTrue(connected.json()["local_connected"])
        self.assertEqual(connected.json()["verification"], "client_reported")
        self.assertNotEqual(connected.json()["updated_at"], None)
        tv_status = self.providers(self.tv)["yummy"]
        self.assertTrue(tv_status["configured"])
        self.assertTrue(tv_status["reauth_required"])
        self.assertFalse(tv_status["local_connected"])
        self.assertFalse(self.providers(self.bob)["yummy"]["configured"])
        self.assertEqual(
            self.update(self.tv, "yummy", {"connected": True}).status_code, 200
        )
        self.assertEqual(
            self.update(self.alice, "yummy", {"connected": False}).status_code, 200
        )
        self.assertTrue(self.providers(self.alice)["yummy"]["reauth_required"])
        self.assertTrue(self.providers(self.tv)["yummy"]["local_connected"])
        response = self.client.delete(
            "/v1/providers/yummy", headers=self.headers(self.bob)
        )
        self.assertEqual(response.status_code, 200)
        self.assertTrue(self.providers(self.tv)["yummy"]["local_connected"])
        response = self.client.delete(
            "/v1/providers/yummy", headers=self.headers(self.alice)
        )
        self.assertEqual(response.status_code, 200)
        self.assertFalse(self.providers(self.tv)["yummy"]["configured"])
        self.assertFalse(self.providers(self.tv)["yummy"]["local_connected"])

    def test_no_credentials_or_identity_metadata(self):
        secret = "synthetic-test-token-never-persist"
        for extra in ("token", "password", "cookie", "external_id", "display_name"):
            response = self.update(
                self.alice, "shikimori", {"connected": True, extra: secret}
            )
            self.assertEqual(response.status_code, 400)
            self.assertNotIn(secret, response.text)
        for invalid in ("true", 1, {"token": secret}, None):
            response = self.update(self.alice, "shikimori", {"connected": invalid})
            self.assertEqual(response.status_code, 400)
            self.assertNotIn(secret, response.text)
        self.assertFalse(self.providers(self.alice)["shikimori"]["configured"])
        self.assertEqual(self.update(self.alice, "invalid", {"connected": True}).status_code, 404)
        self.assertEqual(self.client.get("/v1/providers").status_code, 401)
        self.assertEqual(self.client.put("/v1/providers/yummy", json={"connected": True}).status_code, 401)
        self.assertEqual(self.client.delete("/v1/providers/yummy").status_code, 401)
        with sqlite3.connect(self.path) as db:
            rows = "\n".join(db.iterdump())
            self.assertNotIn(secret, rows)
            self.assertEqual(db.execute("SELECT COUNT(*) FROM provider_links").fetchone()[0], 0)

    def test_session_revocation_and_account_delete_cascade(self):
        self.assertEqual(self.update(self.alice, "animelib", {"connected": True}).status_code, 200)
        self.assertEqual(self.update(self.tv, "animelib", {"connected": True}).status_code, 200)
        response = self.client.delete(
            "/v1/sessions/" + self.tv["session_id"], headers=self.headers(self.alice)
        )
        self.assertEqual(response.status_code, 200)
        self.assertEqual(self.client.get("/v1/providers", headers=self.headers(self.tv)).status_code, 401)
        with sqlite3.connect(self.path) as db:
            self.assertEqual(
                db.execute("SELECT COUNT(*) FROM provider_device_links WHERE session_id=?", (self.tv["session_id"],)).fetchone()[0], 0
            )
        response = self.client.request(
            "DELETE", "/v1/account", headers=self.headers(self.alice), json={"password": self.password}
        )
        self.assertEqual(response.status_code, 200)
        with sqlite3.connect(self.path) as db:
            self.assertEqual(db.execute("SELECT COUNT(*) FROM provider_links").fetchone()[0], 0)
            self.assertEqual(db.execute("SELECT COUNT(*) FROM provider_device_links").fetchone()[0], 0)

    def test_existing_database_upgrade_is_idempotent(self):
        self.assertEqual(self.update(self.alice, "yummy", {"connected": True}).status_code, 200)
        with TestClient(create_app(self.path, False)) as restarted:
            response = restarted.get("/v1/providers", headers=self.headers(self.alice))
            self.assertEqual(response.status_code, 200)
            yummy = next(p for p in response.json()["providers"] if p["provider"] == "yummy")
            self.assertTrue(yummy["local_connected"])
        with sqlite3.connect(self.path) as db:
            self.assertEqual(db.execute("SELECT COUNT(*) FROM provider_links").fetchone()[0], 1)


if __name__ == "__main__":
    unittest.main()
