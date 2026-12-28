"""Bounded, authenticated AnixQ account relay. No durable state or credentials here."""
from __future__ import annotations

import asyncio
import json
import math
import re
import time
from collections import deque
from dataclasses import dataclass, field
from typing import Any

from fastapi import HTTPException, WebSocket, WebSocketDisconnect

ROLES = {"phone", "tv", "desktop", "web"}
MAX_FRAME = 16 * 1024
MAX_PEERS = 48
MAX_ACCOUNT_PEERS = 8
READ_TIMEOUT = 15.0
SEND_TIMEOUT = 3.0
SESSION_ID = re.compile(r"^[0-9a-f]{32}$")
REMOTE_COMMANDS = {
    "play", "toggle", "pause", "resume", "seek", "seekTo", "next", "prev",
    "skip", "volume", "stop", "ping", "search", "speed",
    "previous", "mute", "fullscreen", "volume-up", "volume-down",
    "back", "forward", "quieter", "louder",
}
TITLE_FIELDS = {
    "id", "slugURL", "rusName", "name", "engName", "cover", "coverThumb",
    "rating", "votes", "shikiRate", "shikiId", "typeLabel", "statusId", "statusLabel",
    "year", "age", "anilistId", "malId", "episodeCount", "episodesAired", "nextEpisodeAt",
}
COMMAND_FIELDS = {"cmd", "id", "at", "by", "to", "dir", "value", "q", "title",
                  "episodeId", "teamId", "pos", "kind", "challenge"}
STATE_FIELDS = {"state", "title", "slug", "titleId", "cover", "ep", "epName",
                "episodeId", "team", "pos", "dur", "hasNext", "hasPrev",
                "inOpening", "speed", "at", "device", "kind", "challenge", "reason",
                "id", "playback", "ready", "position", "duration", "playing",
                "volume", "full", "previous", "next", "seek", "status", "episode", "name",
                "active", "paused", "skip"}
PLAYBACK_FIELDS = STATE_FIELDS - {"playback", "kind", "challenge", "reason", "id"}
PHONE_FIELDS = {"kind", "model", "slug", "episode", "pos", "name", "number", "playing",
                "sender", "sent", "target", "id"}


def clean_role(role: Any) -> str:
    if not isinstance(role, str) or role not in ROLES:
        raise HTTPException(400, "invalid_role")
    return role


def scalar(value: Any) -> Any:
    if value is None or type(value) is bool:
        return value
    if isinstance(value, str):
        if len(value) <= 4096 and not any(ord(c) < 32 for c in value):
            return value
    if type(value) in (int, float) and abs(value) <= 10**15:
        if math.isfinite(value):
            return value
    raise ValueError("invalid scalar")


def safe_fields(data: Any, allowed: set[str], nested: dict[str, set[str]] | None = None) -> dict:
    if not isinstance(data, dict) or set(data) - allowed:
        raise ValueError("invalid keys")
    nested = nested or {}
    return {k: safe_fields(v, nested[k]) if k in nested else scalar(v)
            for k, v in data.items()}


def clean_command(data: Any) -> dict:
    c = safe_fields(data, COMMAND_FIELDS, {"title": TITLE_FIELDS})
    cmd = c.get("cmd")
    if not isinstance(cmd, str) or not (cmd in REMOTE_COMMANDS or
        re.fullmatch(r"seek:\d{1,7}", cmd) or re.fullmatch(r"volume:\d{1,3}", cmd)):
        raise ValueError("invalid command")
    if not isinstance(c.get("id"), str) or not re.fullmatch(r"[A-Za-z0-9_-]{1,80}", c["id"]):
        raise ValueError("invalid command id")
    if "at" in c and (type(c["at"]) not in (int,float) or abs(c["at"]-time.time()) > 300):
        raise ValueError("expired command")
    return c


def clean_state(data: Any) -> dict:
    return safe_fields(data, STATE_FIELDS, {"playback": PLAYBACK_FIELDS})


def clean_phone(data: Any) -> dict:
    message = safe_fields(data, PHONE_FIELDS)
    if message.get("kind") not in ("presence", "download"):
        raise ValueError("invalid phone message")
    if not isinstance(message.get("sender"), str) or not 1 <= len(message["sender"]) <= 80:
        raise ValueError("invalid sender")
    if type(message.get("sent")) not in (int,float) or abs(message["sent"] / 1000 - time.time()) > 120:
        raise ValueError("expired phone message")
    if message["kind"] == "download" and (
        not isinstance(message.get("target"), str) or not 1 <= len(message["target"]) <= 80 or
        not isinstance(message.get("id"), str) or not 1 <= len(message["id"]) <= 80
    ):
        raise ValueError("invalid phone target")
    return message


def decode_frame(text: str, max_bytes: int=MAX_FRAME) -> dict:
    if len(text.encode("utf-8")) > max_bytes:
        raise ValueError("frame too large")
    result = json.loads(text, parse_constant=lambda _: (_ for _ in ()).throw(ValueError()))
    if not isinstance(result, dict):
        raise ValueError("invalid frame")
    return result


@dataclass(eq=False)
class Peer:
    ws: WebSocket
    account: str
    sid: str
    device: str
    role: str
    queue: asyncio.Queue = field(default_factory=lambda: asyncio.Queue(maxsize=32))
    state: dict | None = None
    recent_ids: deque = field(default_factory=lambda: deque(maxlen=256))
    active: bool = True

    def description(self):
        return {"session_id": self.sid, "device": self.device, "role": self.role,
                **({"state":self.state} if self.state is not None else {})}


class LiveHub:
    """Single event-loop hub, used by the single-worker deployment."""
    def __init__(self, store):
        self.store = store
        self.peers: dict[str, Peer] = {}

    def valid(self, peer):
        with self.store.db() as db:
            result = db.execute("SELECT 1 FROM sessions WHERE id=? AND account_id=? AND expires>?",
                                (peer.sid, peer.account, int(time.time()))).fetchone()
        return result is not None

    def account_peers(self, account):
        with self.store.db() as db:
            active = {r["id"] for r in db.execute(
                "SELECT id FROM sessions WHERE account_id=? AND expires>?", (account,int(time.time())))}
        for peer in list(self.peers.values()):
            if peer.account == account:
                if peer.sid not in active:
                    self.retire(peer, 4001)
                elif peer.active:
                    yield peer

    def retire(self, peer, code=1000):
        if not peer.active:
            return
        peer.active = False
        if self.peers.get(peer.sid) is peer:
            self.peers.pop(peer.sid, None)
        # Replace queued traffic with close; a revoked connection cannot consume
        # previously queued state, even if its read loop is blocked.
        while not peer.queue.empty():
            peer.queue.get_nowait()
        peer.queue.put_nowait(code)

    def enqueue(self, peer, message):
        if not peer.active:
            return
        try:
            peer.queue.put_nowait(message)
        except asyncio.QueueFull:
            self.retire(peer, 1013)

    def devices(self, account):
        return {"type":"devices","devices":[p.description() for p in self.account_peers(account)]}

    def announce_devices(self, account):
        msg = self.devices(account)
        for peer in list(self.account_peers(account)):
            self.enqueue(peer, msg)

    def prune(self, account):
        # Called immediately after account/session changes.
        peers = list(self.account_peers(account))
        if peers:
            self.announce_devices(account)

    def attach(self, peer):
        if len(self.peers) >= MAX_PEERS and peer.sid not in self.peers:
            raise ValueError("relay full")
        if sum(p.account == peer.account for p in self.peers.values()) >= MAX_ACCOUNT_PEERS             and peer.sid not in self.peers:
            raise ValueError("relay full")
        old = self.peers.get(peer.sid)
        if old:
            self.retire(old,4009)
        self.peers[peer.sid] = peer

    def detach(self, peer):
        if self.peers.get(peer.sid) is peer:
            self.retire(peer)
            self.announce_devices(peer.account)

    def library_changed(self, account, source, revision):
        for peer in list(self.account_peers(account)):
            if peer.sid != source:
                self.enqueue(peer, {"type":"library","revision":revision})

    def receive(self, peer, message):
        kind = message.get("type")
        if kind == "devices" and set(message) == {"type"}:
            self.enqueue(peer, self.devices(peer.account))
            return
        if kind == "ping" and set(message) == {"type"}:
            self.enqueue(peer, {"type":"pong"})
            return
        if kind == "remote-command" and set(message) == {"type","target","command"}:
            target = message["target"]
            if not isinstance(target,str) or not SESSION_ID.fullmatch(target) or target == peer.sid:
                raise ValueError("invalid target")
            c = clean_command(message["command"])
            if c["id"] in peer.recent_ids:
                return
            peer.recent_ids.append(c["id"])
            other = next((p for p in self.account_peers(peer.account)
                          if p.sid == target and p.role in ("tv","desktop")),None)
            if not other:
                self.enqueue(peer, {"type":"error","error":"device_unavailable"})
                return
            self.enqueue(other, {"type":"remote-command","from":peer.sid,"command":c})
            return
        if kind == "remote-state" and set(message) == {"type","state"}:
            if peer.role not in ("tv","desktop"):
                raise ValueError("invalid state publisher")
            state = clean_state(message["state"])
            peer.state = state if state.get("kind") != "ack" else peer.state
            for other in list(self.account_peers(peer.account)):
                if other is not peer:
                    self.enqueue(other, {"type":"remote-state","from":peer.sid,"state":state})
            return
        if kind == "phone" and set(message) == {"type","message"}:
            if peer.role not in ("phone","desktop"):
                raise ValueError("invalid phone sender")
            data = clean_phone(message["message"])
            for other in list(self.account_peers(peer.account)):
                if other is not peer and other.role in ("phone","desktop"):
                    self.enqueue(other, {"type":"phone","from":peer.sid,"message":data})
            return
        raise ValueError("unknown message")

    async def sender(self, peer):
        try:
            while True:
                message = await peer.queue.get()
                if isinstance(message,int):
                    await asyncio.wait_for(peer.ws.close(message), SEND_TIMEOUT)
                    return
                if not peer.active or not self.valid(peer):
                    await asyncio.wait_for(peer.ws.close(4001), SEND_TIMEOUT)
                    return
                await asyncio.wait_for(peer.ws.send_json(message), SEND_TIMEOUT)
        except (TimeoutError, RuntimeError, WebSocketDisconnect):
            return

    async def websocket(self, ws, authorize_token, clean_device, limiter):
        # Browser WebSockets authenticate via first private frame, not URL/query.
        # Query parameters are deliberately rejected to avoid bearer tokens in logs.
        if ws.query_params or ws.headers.get("origin") not in (None, "https://qmurzik.github.io"):
            await ws.close(1008)
            return
        try:
            ip = ws.client.host if ws.client else "unknown"
            limiter.take("live-open:"+ip, 100, 60)
        except HTTPException:
            await ws.close(1013)
            return
        await ws.accept()
        peer = None
        writer = None
        try:
            frame = await asyncio.wait_for(ws.receive_text(), 8)
            auth = decode_frame(frame, 1024)
            if set(auth) != {"type","session","device","role"} or auth["type"] != "auth":
                raise ValueError("bad auth")
            # Validate caller display for protocol compatibility; always use the
            # server-side session's registered device label, not an arbitrary claimed name.
            clean_device(auth["device"])
            role = clean_role(auth["role"])
            with self.store.db() as db:
                row = authorize_token(auth["session"],db)
                revision = db.execute("SELECT revision FROM libraries WHERE account_id=?",
                                      (row["account_id"],)).fetchone()["revision"]
            peer = Peer(ws,row["account_id"],row["id"],row["device"],role)
            self.attach(peer)
            await asyncio.wait_for(ws.send_json({"type":"ready","session_id":peer.sid,
                                               "account_id":peer.account,"revision":revision}), SEND_TIMEOUT)
            writer = asyncio.create_task(self.sender(peer))
            self.announce_devices(peer.account)
            while peer.active and not writer.done():
                if not self.valid(peer):
                    self.retire(peer,4001)
                    break
                try:
                    # The side loop makes idle sockets observe session expiry too.
                    frame = await asyncio.wait_for(ws.receive_text(), READ_TIMEOUT)
                except TimeoutError:
                    continue
                limiter.take("live-session:"+peer.sid, 300, 60)
                if not peer.active or not self.valid(peer):
                    self.retire(peer,4001)
                    break
                try:
                    self.receive(peer, decode_frame(frame))
                except (ValueError,TypeError,OverflowError,RecursionError):
                    self.enqueue(peer,{"type":"error","error":"invalid_message"})
        except (HTTPException, TimeoutError, ValueError, TypeError, OverflowError, RecursionError, KeyError):
            if peer and writer:
                self.retire(peer,1008)
            else:
                try:
                    await ws.close(1008)
                except (RuntimeError, WebSocketDisconnect):
                    pass
        except (RuntimeError, WebSocketDisconnect):
            pass
        finally:
            if peer:
                self.detach(peer)
            if writer:
                try:
                    await asyncio.wait_for(writer,SEND_TIMEOUT)
                except TimeoutError:
                    writer.cancel()
