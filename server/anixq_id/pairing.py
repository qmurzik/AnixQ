"""Explicit, one-time account enrollment with independent short user and secret device codes."""
from __future__ import annotations
import re
import secrets
import sqlite3
import time
from fastapi import HTTPException, Request

PAIR_TTL = 300
PAIR_INTERVAL = 3
MAX_PENDING = 256
USER_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
USER_CODE = re.compile(r"^[A-HJ-NP-Z2-9]{8}$")
PAIR_SCHEMA = """
CREATE TABLE IF NOT EXISTS pairing (
 device_digest TEXT PRIMARY KEY,
 user_digest TEXT NOT NULL UNIQUE,
 device TEXT NOT NULL,
 role TEXT NOT NULL,
 expires INTEGER NOT NULL,
 approved_by TEXT REFERENCES sessions(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS pairing_expiry ON pairing(expires);
"""


def install_pairing(app, store, limiter, body, clean_device, clean_role, digest,
                    token_pattern, random_token, authorize, new_session):
    def parse_user_code(value):
        if not isinstance(value,str):
            raise HTTPException(400,"invalid_user_code")
        code = value.upper().replace("-","").replace(" ","")
        if not USER_CODE.fullmatch(code):
            raise HTTPException(400,"invalid_user_code")
        return code

    def lookup(db, data):
        code = parse_user_code(data.get("user_code"))
        row = db.execute("SELECT * FROM pairing WHERE user_digest=? AND expires>?",
                         (digest(code),int(time.time()))).fetchone()
        if not row:
            raise HTTPException(410,"pairing_expired")
        if row["approved_by"] is not None:
            raise HTTPException(409,"already_confirmed")
        return row

    def clean_expired(db):
        db.execute("DELETE FROM pairing WHERE expires<=?",(int(time.time()),))

    def ip(req):
        return req.client.host if req.client else "unknown"

    @app.post("/v1/pair/init",status_code=201)
    async def pair_init(req:Request):
        limiter.take("pair-init-ip:"+ip(req), 60,60)
        data = await body(req)
        device = clean_device(data.get("device"))
        role = clean_role(data.get("role","tv"))
        secret = random_token()
        with store.db() as db:
            db.execute("BEGIN IMMEDIATE")
            clean_expired(db)
            if db.execute("SELECT count(*) FROM pairing").fetchone()[0] >= MAX_PENDING:
                raise HTTPException(503,"pairing_busy")
            for _ in range(4):
                code = "".join(secrets.choice(USER_CODE_ALPHABET) for _ in range(8))
                try:
                    db.execute("INSERT INTO pairing VALUES(?,?,?,?,?,NULL)",
                               (digest(secret),digest(code),device,role,int(time.time())+PAIR_TTL))
                    break
                except sqlite3.IntegrityError:
                    continue
            else:
                raise HTTPException(503,"pairing_busy")
        return {"device_code":secret,"user_code":code[:4]+"-"+code[4:],
                "expires_in":PAIR_TTL,"interval":PAIR_INTERVAL}

    @app.post("/v1/pair/inspect")
    async def pair_inspect(req:Request):
        data = await body(req)
        with store.db() as db:
            account = authorize(req,db)
            limiter.take("pair-inspect:"+account["account_id"],20,60)
            row = lookup(db,data)
        return {"device":row["device"],"role":row["role"],
                "expires_in":max(0,row["expires"]-int(time.time()))}

    @app.post("/v1/pair/confirm")
    async def pair_confirm(req:Request):
        data = await body(req)
        with store.db() as db:
            db.execute("BEGIN IMMEDIATE")
            account = authorize(req,db)
            limiter.take("pair-confirm:"+account["account_id"],10,60)
            row = lookup(db,data)
            updated = db.execute("UPDATE pairing SET approved_by=? WHERE device_digest=? AND approved_by IS NULL",
                                 (account["id"],row["device_digest"])).rowcount
            if updated != 1:
                raise HTTPException(409,"already_confirmed")
        return {"ok":True}

    @app.post("/v1/pair/poll")
    async def pair_poll(req:Request):
        limiter.take("pair-poll-ip:"+ip(req), 1800,60)
        data = await body(req)
        secret = data.get("device_code")
        if not isinstance(secret,str) or not token_pattern.fullmatch(secret):
            raise HTTPException(400,"invalid_device_code")
        hashed = digest(secret)
        limiter.take("pair-poll:"+hashed, 30,60)
        with store.db() as db:
            db.execute("BEGIN IMMEDIATE")
            clean_expired(db)
            row = db.execute("SELECT * FROM pairing WHERE device_digest=?", (hashed,)).fetchone()
            if not row:
                raise HTTPException(410,"pairing_expired")
            if row["approved_by"] is None:
                return {"status":"pending"}
            approver = db.execute(
                "SELECT s.account_id, a.username FROM sessions s JOIN accounts a ON a.id=s.account_id WHERE s.id=? AND s.expires>?",
                (row["approved_by"],int(time.time()))).fetchone()
            if not approver:
                raise HTTPException(410,"pairing_expired")
            result = new_session(db,approver["account_id"],row["device"])
            db.execute("DELETE FROM pairing WHERE device_digest=?",(hashed,))
        return result | {"status":"approved","username":approver["username"]}
