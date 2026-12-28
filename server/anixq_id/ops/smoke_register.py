"""Production HTTPS test: register and remove one synthetic account."""
import secrets, sqlite3
from smoke_tls import req, DB
name = "smoke-register-" + secrets.token_hex(8)
password = secrets.token_urlsafe(24)
device = "Synthetic phone · 2112123AG"
account = None
try:
    data = {"username": name, "password": password, "device": device}
    rejected = req("POST", "/v1/register", dict(data,password="too-short"), expect=400)
    assert rejected["detail"] == "invalid_password"
    print("Short password correctly rejected")
    account = req("POST", "/v1/register", data, expect=201)
    print("HTTPS public registration OK")
    result = req("GET", "/v1/library", token=account["session"])
    assert result["revision"] == 0
    req("PUT", "/v1/library", {"revision":0,"document":{"v":1,"progress":{"123":{"position":15,"at":1}}}}, account["session"])
    login = req("POST", "/v1/login", data)
    assert login["account_id"] == account["account_id"]
    print("Login and migration of synthetic data OK")
finally:
    with sqlite3.connect(DB) as conn:
        conn.execute("PRAGMA foreign_keys=ON")
        if account:
            conn.execute("DELETE FROM accounts WHERE id=? AND username=?", (account["account_id"],name))
        else:
            conn.execute("DELETE FROM accounts WHERE username=?", (name,))
    print("Synthetic account removed")
