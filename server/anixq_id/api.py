"""AnixQ ID staging API. Serve only behind a trusted TLS reverse proxy."""
import base64
import hashlib
import hmac
import json
import os
import re
import secrets
import sqlite3
import threading
import time
from collections import defaultdict, deque
from contextlib import contextmanager
from pathlib import Path
from typing import Any

from fastapi import FastAPI, HTTPException, Request, WebSocket
from fastapi.middleware.cors import CORSMiddleware
from live import LiveHub, clean_role
from pairing import PAIR_SCHEMA, install_pairing
from rooms import RoomHub
from fastapi.responses import JSONResponse
from starlette.concurrency import run_in_threadpool

MAX_BODY = 2 * 1024 * 1024
SESSION_TTL = 30 * 86400
NAME = re.compile(r"^[a-z0-9_.-]{3,40}$")
TOKEN = re.compile(r"^[A-Za-z0-9_-]{43}$")
PROVIDERS = {"shikimori", "yummy", "animelib"}
SYNC_MAPS = {"titles", "progress", "watched", "bookmarks", "hidden", "prefs"}
FORBIDDEN = {"token", "refresh", "password", "cookie", "cookies", "csrf", "authorization", "secret", "key"}
SCHEMA = """
CREATE TABLE IF NOT EXISTS accounts (
 id TEXT PRIMARY KEY, username TEXT NOT NULL UNIQUE, password_hash TEXT NOT NULL,
 recovery_hash TEXT NOT NULL, created INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS sessions (
 id TEXT PRIMARY KEY, account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
 digest TEXT UNIQUE NOT NULL, device TEXT NOT NULL, expires INTEGER NOT NULL, created INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS sessions_account ON sessions(account_id);
CREATE TABLE IF NOT EXISTS libraries (
 account_id TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
 revision INTEGER NOT NULL, document TEXT NOT NULL
);
"""
def digest(value: str) -> str:
    return hashlib.sha256(value.encode()).hexdigest()

def random_token() -> str:
    return secrets.token_urlsafe(32)

def password_hash(password: str, salt: bytes | None = None) -> str:
    salt = salt or secrets.token_bytes(16)
    value = hashlib.scrypt(password.encode(), salt=salt, n=32768, r=8, p=3,
                           maxmem=64*1024*1024, dklen=32)
    return salt.hex() + ":" + value.hex()

def password_valid(password: str, encoded: str) -> bool:
    salt, _ = encoded.split(":", 1)
    return hmac.compare_digest(password_hash(password, bytes.fromhex(salt)), encoded)

def clean_username(data: Any) -> str:
    if not isinstance(data, str) or not NAME.fullmatch(data.lower()):
        raise HTTPException(400, "invalid_username")
    return data.lower()

def clean_password(data: Any, new: bool = False) -> str:
    if not isinstance(data, str) or len(data.encode()) > 512 or (new and len(data) < 12):
        raise HTTPException(400, "invalid_password")
    return data

def clean_device(data: Any) -> str:
    if not isinstance(data, str) or not (1 <= len(data) <= 80) or any(ord(c) < 32 for c in data):
        raise HTTPException(400, "invalid_device")
    return data

def scrub_sync(data: Any, depth: int = 0) -> Any:
    if depth > 15:
        raise HTTPException(400, "invalid_sync_document")
    if isinstance(data, dict):
        if len(data) > 20000:
            raise HTTPException(400, "invalid_sync_document")
        return {k: scrub_sync(v, depth+1) for k, v in data.items()
                if isinstance(k,str) and k.lower() not in FORBIDDEN}
    if isinstance(data,list):
        if len(data)>20000:
            raise HTTPException(400,"invalid_sync_document")
        return [scrub_sync(v,depth+1) for v in data]
    if isinstance(data,str) and len(data)>16384:
        raise HTTPException(400,"invalid_sync_document")
    return data

def clean_sync(data: Any) -> dict:
    if not isinstance(data,dict) or data.get("v") != 1:
        raise HTTPException(400,"unsupported_sync_version")
    out = {"v":1}
    for name in SYNC_MAPS:
        value = data.get(name,{})
        if not isinstance(value,dict):
            raise HTTPException(400,"invalid_sync_document")
        out[name] = scrub_sync(value)
    # Explicitly omit legacy remote keys, authorization state and device identifiers.
    return out

class Store:
    def __init__(self,path: Path):
        self.path = path
        path.parent.mkdir(parents=True,exist_ok=True)
        with self.db() as db:
            db.executescript(SCHEMA + PAIR_SCHEMA)

    @contextmanager
    def db(self):
        connection=sqlite3.connect(self.path, timeout=5)
        connection.row_factory=sqlite3.Row
        connection.execute("PRAGMA foreign_keys=ON")
        try:
            with connection:
                yield connection
        finally:
            connection.close()

class Limits:
    def __init__(self):
        self.lock=threading.Lock()
        self.events: dict[str,deque] = defaultdict(deque)
    def take(self,key:str,maximum:int,window:int):
        now=time.monotonic()
        with self.lock:
            if len(self.events)>10000:
                self.events={k:v for k,v in self.events.items() if v and now-v[-1]<3600}
                if len(self.events)>10000:
                    raise HTTPException(429,"rate_limited")
            queue=self.events.setdefault(key,deque())
            while queue and now-queue[0]>=window:
                queue.popleft()
            if len(queue)>=maximum:
                raise HTTPException(429,"rate_limited",headers={"Retry-After":str(window)})
            queue.append(now)

def create_app(path: Path, register_enabled: bool=False):
    store=Store(path)
    limiter=Limits()
    kdf=threading.BoundedSemaphore(2)
    dummy=password_hash(secrets.token_urlsafe(32))
    app=FastAPI(title="AnixQ ID staging",docs_url=None,redoc_url=None,openapi_url=None)
    hub=LiveHub(store)
    rooms=RoomHub(store,digest)
    app.add_middleware(CORSMiddleware,allow_origins=["https://qmurzik.github.io"],
                       allow_methods=["GET","POST","PUT","DELETE","OPTIONS"],
                       allow_headers=["authorization","content-type"])

    @app.middleware("http")
    async def private_headers(request,call_next):
        response=await call_next(request)
        response.headers["Cache-Control"]="no-store"
        response.headers["X-Content-Type-Options"]="nosniff"
        return response

    async def body(req:Request)->dict:
        if req.headers.get("content-type","").split(";")[0]!="application/json":
            raise HTTPException(415,"json_required")
        chunks=bytearray()
        async for chunk in req.stream():
            chunks.extend(chunk)
            if len(chunks)>MAX_BODY:
                raise HTTPException(413,"too_large")
        try:
            data=json.loads(chunks,parse_constant=lambda x: (_ for _ in ()).throw(ValueError()))
            if not isinstance(data,dict):
                raise ValueError()
            return data
        except (ValueError,UnicodeError,RecursionError):
            raise HTTPException(400,"invalid_json")

    def rate(req:Request,name:str):
        ip=req.client.host if req.client else "unknown"
        limiter.take("auth-ip:"+ip,20,600)
        limiter.take("auth-name:"+name,10,600)

    async def expensive(fn,*args):
        if not kdf.acquire(blocking=False):
            raise HTTPException(503,"busy",headers={"Retry-After":"3"})
        try:
            return await run_in_threadpool(fn,*args)
        finally:
            kdf.release()

    def new_session(db, account, device):
        db.execute("DELETE FROM sessions WHERE expires<=?",(int(time.time()),))
        token=random_token(); sid=secrets.token_hex(16); now=int(time.time())
        db.execute("INSERT INTO sessions VALUES(?,?,?,?,?,?)",
                   (sid,account,digest(token),device,now+SESSION_TTL,now))
        return {"session":token,"session_id":sid,"expires":now+SESSION_TTL,"account_id":account}

    def authorize_token(token,db):
        if not isinstance(token,str) or not TOKEN.fullmatch(token):
            raise HTTPException(401,"unauthorized")
        row=db.execute("SELECT s.*, a.username FROM sessions s JOIN accounts a ON a.id=s.account_id WHERE digest=? AND expires>?",
                       (digest(token),int(time.time()))).fetchone()
        if not row:
            raise HTTPException(401,"unauthorized")
        return row

    def authorize(req:Request,db):
        auth=req.headers.get("authorization","")
        if not auth.startswith("Bearer "):
            raise HTTPException(401,"unauthorized")
        return authorize_token(auth.removeprefix("Bearer "),db)

    install_pairing(app,store,limiter,body,clean_device,clean_role,digest,
                    TOKEN,random_token,authorize,new_session)

    @app.websocket("/v1/live")
    async def live(ws: WebSocket):
        await hub.websocket(ws,authorize_token,clean_device,limiter)

    @app.websocket("/v1/rooms/live")
    async def room_live(ws: WebSocket):
        await rooms.websocket(ws,authorize_token,limiter)

    @app.get("/v1/health")
    def health():
        with store.db() as db:
            db.execute("SELECT 1").fetchone()
        return {"ok":True,"api":1,"registration_enabled":register_enabled}

    @app.post("/v1/register",status_code=201)
    async def register(req:Request):
        if not register_enabled:
            raise HTTPException(503,"registration_disabled")
        data=await body(req); name=clean_username(data.get("username")); rate(req,name)
        password=clean_password(data.get("password"),True); device=clean_device(data.get("device"))
        encoded=await expensive(password_hash,password)
        account=secrets.token_hex(16); recovery=random_token()
        try:
            with store.db() as db:
                db.execute("INSERT INTO accounts VALUES(?,?,?,?,?)",
                           (account,name,encoded,digest(recovery),int(time.time())))
                db.execute("INSERT INTO libraries VALUES(?,0,?)",(account,'{"v":1}'))
                result=new_session(db,account,device)
        except sqlite3.IntegrityError:
            raise HTTPException(409,"username_unavailable")
        return result | {"username":name,"recovery_code":recovery}

    @app.post("/v1/login")
    async def login(req:Request):
        data=await body(req); name=clean_username(data.get("username")); rate(req,name)
        password=clean_password(data.get("password")); device=clean_device(data.get("device"))
        with store.db() as db:
            row=db.execute("SELECT id,password_hash FROM accounts WHERE username=?",(name,)).fetchone()
        valid=await expensive(password_valid,password,row["password_hash"] if row else dummy)
        if not row or not valid:
            raise HTTPException(401,"invalid_credentials")
        with store.db() as db:
            current=db.execute("SELECT password_hash FROM accounts WHERE id=?",(row["id"],)).fetchone()
            if not current or current["password_hash"]!=row["password_hash"]:
                raise HTTPException(401,"invalid_credentials")
            return new_session(db,row["id"],device) | {"username":name}

    @app.post("/v1/recover")
    async def recover(req:Request):
        data=await body(req); name=clean_username(data.get("username")); rate(req,name)
        code=data.get("recovery_code")
        if not isinstance(code,str) or not TOKEN.fullmatch(code):
            raise HTTPException(401,"invalid_credentials")
        password=clean_password(data.get("password"),True); device=clean_device(data.get("device"))
        encoded=await expensive(password_hash,password); replacement=random_token()
        with store.db() as db:
            db.execute("BEGIN IMMEDIATE")
            row=db.execute("SELECT id,recovery_hash FROM accounts WHERE username=?",(name,)).fetchone()
            if not row or not hmac.compare_digest(digest(code),row["recovery_hash"]):
                raise HTTPException(401,"invalid_credentials")
            db.execute("UPDATE accounts SET password_hash=?,recovery_hash=? WHERE id=?",(encoded,digest(replacement),row["id"]))
            db.execute("DELETE FROM sessions WHERE account_id=?",(row["id"],))
            result=new_session(db,row["id"],device) | {"username":name,"recovery_code":replacement}
        hub.prune(row["id"])
        rooms.prune(row["id"])
        return result

    @app.get("/v1/me")
    def me(req:Request):
        with store.db() as db:
            row=authorize(req,db)
            return {"account_id":row["account_id"],"username":row["username"],"session_id":row["id"]}

    @app.get("/v1/sessions")
    def sessions(req:Request):
        with store.db() as db:
            row=authorize(req,db)
            return {"sessions":[dict(x) for x in db.execute(
                "SELECT id,device,created,expires FROM sessions WHERE account_id=? AND expires>?",
                (row["account_id"],int(time.time())))]}

    @app.delete("/v1/sessions/{sid}")
    async def revoke(req:Request,sid:str):
        with store.db() as db:
            row=authorize(req,db)
            db.execute("DELETE FROM sessions WHERE account_id=? AND id=?",(row["account_id"],sid))
        hub.prune(row["account_id"])
        rooms.prune(row["account_id"])
        return {"ok":True}

    @app.post("/v1/logout")
    async def logout(req:Request):
        with store.db() as db:
            row=authorize(req,db)
            db.execute("DELETE FROM sessions WHERE id=?",(row["id"],))
        hub.prune(row["account_id"])
        rooms.prune(row["account_id"])
        return {"ok":True}

    @app.get("/v1/library")
    def library(req:Request):
        with store.db() as db:
            row=authorize(req,db)
            lib=db.execute("SELECT revision,document FROM libraries WHERE account_id=?",(row["account_id"],)).fetchone()
            return {"revision":lib["revision"],"document":json.loads(lib["document"])}

    @app.put("/v1/library")
    async def save_library(req:Request):
        data=await body(req); revision=data.get("revision")
        if type(revision) is not int or revision<0:
            raise HTTPException(400,"invalid_revision")
        document=clean_sync(data.get("document"))
        encoded=json.dumps(document,ensure_ascii=False,separators=(",",":"),allow_nan=False)
        if len(encoded.encode())>MAX_BODY:
            raise HTTPException(413,"too_large")
        with store.db() as db:
            db.execute("BEGIN IMMEDIATE")
            row=authorize(req,db)
            changed=db.execute("UPDATE libraries SET document=?, revision=revision+1 WHERE account_id=? AND revision=?",
                               (encoded,row["account_id"],revision)).rowcount
            if not changed:
                raise HTTPException(409,"revision_conflict")
        hub.library_changed(row["account_id"],row["id"],revision+1)
        return {"revision":revision+1,"document":document}

    @app.delete("/v1/account")
    async def delete_account(req:Request):
        data=await body(req); password=clean_password(data.get("password"))
        with store.db() as db:
            row=authorize(req,db); account=row["account_id"]; rate(req,row["username"])
            encoded=db.execute("SELECT password_hash FROM accounts WHERE id=?",(account,)).fetchone()[0]
        if not await expensive(password_valid,password,encoded):
            raise HTTPException(401,"invalid_credentials")
        with store.db() as db:
            row=authorize(req,db)
            db.execute("DELETE FROM accounts WHERE id=? AND password_hash=?",(account,encoded))
        hub.prune(account)
        rooms.prune(account)
        return {"ok":True}
    from provider_links import install_provider_links
    install_provider_links(app,store,limiter,body,authorize)
    return app

def factory():
    return create_app(Path(os.environ.get("ANIXQ_DB","/var/lib/anixq-id/accounts.sqlite3")),
                      os.environ.get("ANIXQ_REGISTER")=="1")
