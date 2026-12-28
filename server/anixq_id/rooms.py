"""Opt-in watch rooms: authenticated owner, invite-based guests, no shared source credentials."""
from __future__ import annotations

import asyncio
import re
import secrets
import time
from dataclasses import dataclass, field
from typing import Any

from fastapi import HTTPException, WebSocket, WebSocketDisconnect

from live import decode_frame, scalar, SEND_TIMEOUT

INVITE = re.compile(r"^[a-f0-9]{32}$")
MEMBER = re.compile(r"^[A-Za-z0-9_-]{6,96}$")
ROOM_TTL = 6 * 3600
HOST_RECONNECT = 120
MAX_ROOMS = 32
MAX_ROOM_MEMBERS = 12
MAX_ROOM_PEERS = 24
MAX_CLOSED = 2048
POLL_TTL = 180
ORIGIN = "https://qmurzik.github.io"
STATE_FIELDS = {"slug", "titleName", "episodeId", "episodeNumber", "teamId",
                "playing", "position", "rate", "team", "catalogSource",
                "playbackSource", "balancer", "dubbing"}
IDENTIFIER_FIELDS = {"slug", "catalogSource", "playbackSource", "balancer"}
# Old clients included stream/kodik; deliberately drop them instead of relaying
# private media URLs, signed access grants, or a host's provider credentials.
OLD_STREAM_FIELDS = {"stream", "kodik"}
ENVELOPE = {"type", "from", "name", "sentAt", "web"}


def clean_string(value: Any, maximum: int, allow_empty=False):
    if not isinstance(value,str) or len(value)>maximum or (not allow_empty and not value.strip()):
        raise ValueError("invalid string")
    scalar(value)
    return value


def media_state(data):
    result = {}
    for k in STATE_FIELDS.intersection(data):
        v = data[k]
        if v is None:
            continue
        if k in IDENTIFIER_FIELDS:
            v = clean_string(v,256,allow_empty=k!="slug")
            # Catalog and source identifiers, not URLs or query strings.
            if not all(c.isalnum() or c in "_-.: " for c in v):
                raise ValueError("invalid identifier")
        elif k in ("episodeId","teamId"):
            if type(v) is not int or abs(v)>2_147_483_647:
                raise ValueError("invalid numeric id")
        elif k=="playing":
            if type(v) is not bool:
                raise ValueError("invalid playing")
        elif k=="rate":
            if type(v) not in (int,float) or not 0.05<=v<=5:
                raise ValueError("invalid playback rate")
        elif k=="position":
            if type(v) not in (int,float) or not 0<=v<=172800:
                raise ValueError("invalid playback position")
        else:
            v = clean_string(v,500,allow_empty=True)
        result[k] = v
    if not all(k in result for k in ("slug","episodeId","teamId","playing","position")):
        raise ValueError("incomplete playback state")
    return result


@dataclass(eq=False)
class RoomPeer:
    ws: WebSocket
    member: str
    name: str
    role: str
    sid: str | None
    account: str | None
    web: bool
    join_id: str = field(default_factory=lambda: secrets.token_hex(16))
    queue: asyncio.Queue = field(default_factory=lambda: asyncio.Queue(maxsize=24))
    active: bool = True


@dataclass
class Poll:
    owner: str             # server-generated unique connection ID, not claimed member ID
    count: int
    until: float
    closed: bool = False


@dataclass(eq=False)
class Room:
    key: str
    owner_account: str
    owner_session: str
    owner_member: str
    expires: float
    members: dict[str,RoomPeer] = field(default_factory=dict)
    state: dict | None = None
    host_gone: float | None = None
    polls: dict[str,Poll] = field(default_factory=dict)


class RoomHub:
    def __init__(self,store,digest):
        self.store=store
        self.digest=digest
        self.rooms:dict[str,Room] = {}
        self.closed:dict[str,float] = {}

    def valid_session(self,account,sid):
        if not sid:
            return True
        with self.store.db() as db:
            return db.execute("SELECT 1 FROM sessions WHERE id=? AND account_id=? AND expires>?",
                              (sid,account,int(time.time()))).fetchone() is not None

    def active(self, room):
        now=time.monotonic()
        return self.rooms.get(room.key) is room and room.expires>now and (
            room.host_gone is None or now-room.host_gone<HOST_RECONNECT) and self.valid_session(
                room.owner_account,room.owner_session)

    def retire(self,peer,code=1000):
        if not peer.active:
            return
        peer.active=False
        while not peer.queue.empty():
            peer.queue.get_nowait()
        peer.queue.put_nowait(code)

    def close_room(self,room,code=4004):
        if self.rooms.get(room.key) is not room:
            return
        self.rooms.pop(room.key)
        self.closed[room.key] = max(room.expires,time.monotonic()+HOST_RECONNECT)
        room.state=None; room.polls.clear()
        for p in list(room.members.values()):
            self.retire(p,code)
        room.members.clear()

    def prune(self,account=None):
        now=time.monotonic()
        for key,expiry in list(self.closed.items()):
            if expiry<=now:
                self.closed.pop(key,None)
        for room in list(self.rooms.values()):
            if account is None or room.owner_account==account:
                if not self.active(room):
                    self.close_room(room)
                    continue
            for peer in list(room.members.values()):
                if (account is None or peer.account==account) and not self.valid_session(peer.account,peer.sid):
                    self.detach(room,peer,4001)

    def enqueue(self,room,peer,message):
        if not peer.active:
            return
        if not self.valid_session(peer.account,peer.sid):
            self.detach(room,peer,4001)
            return
        try:
            peer.queue.put_nowait(message)
        except asyncio.QueueFull:
            self.detach(room,peer,1013)

    def forward(self,room,sender,message):
        for peer in list(room.members.values()):
            if peer is not sender and peer.active:
                self.enqueue(room,peer,message)

    def envelope(self,peer,kind,metadata=None):
        return {"type":kind,"from":peer.member,"name":peer.name,"sentAt":time.time(),
                "web":peer.web,**(metadata or {})}

    def detach(self,room,peer,code=1000,send_leave=True):
        if room.members.get(peer.member) is not peer:
            return
        room.members.pop(peer.member)
        self.retire(peer,code)
        if peer.role=="host":
            room.host_gone = time.monotonic()
        if send_leave:
            self.forward(room,peer,self.envelope(peer,"leave"))

    def attach(self,code,mode,peer):
        self.prune()
        key=self.digest(code)
        room=self.rooms.get(key)
        if mode=="create":
            if peer.sid is None:
                raise HTTPException(401,"login_required")
            if room:
                if (room.owner_account,room.owner_session,room.owner_member)!=(peer.account,peer.sid,peer.member):
                    raise HTTPException(409,"invite_in_use")
            elif key in self.closed:
                raise HTTPException(410,"room_expired")
            elif len(self.rooms)>=MAX_ROOMS or len(self.closed)>=MAX_CLOSED:
                raise HTTPException(503,"rooms_busy")
        elif not room:
            raise HTTPException(410,"room_expired")
        elif peer.member==room.owner_member:
            raise HTTPException(409,"member_in_use")
        count=sum(len(r.members) for r in self.rooms.values())
        old=room.members.get(peer.member) if room else None
        if old and mode!="create":
            raise HTTPException(409,"member_in_use")
        if count>=MAX_ROOM_PEERS and not old:
            raise HTTPException(503,"rooms_busy")
        if room and len(room.members)>=MAX_ROOM_MEMBERS and not old:
            raise HTTPException(409,"room_full")
        if room is None:
            room=Room(key,peer.account,peer.sid,peer.member,time.monotonic()+ROOM_TTL)
            self.rooms[key]=room
        if mode=="create":
            peer.role="host"
            if old:
                self.detach(room,old,4009,send_leave=False)
            room.host_gone=None
        room.members[peer.member]=peer
        return room

    def receive(self,room,peer,data):
        kind=data.get("type")
        if kind=="ping" and set(data)=={"type"}:
            self.enqueue(room,peer,{"type":"pong"})
            return
        if kind in ("join","leave") and not (set(data)-ENVELOPE):
            if kind=="join":
                self.forward(room,peer,self.envelope(peer,"join"))
                if room.state and room.host_gone is None and peer.role!="host":
                    self.enqueue(room,peer,room.state)
            elif peer.role=="host":
                self.close_room(room)
            else:
                self.detach(room,peer)
            return
        if kind=="state" and not (set(data)-ENVELOPE-STATE_FIELDS-OLD_STREAM_FIELDS):
            if peer.role!="host":
                self.enqueue(room,peer,{"type":"error","error":"host_only"})
                # Assist explicit guest resync without adopting guest media authority.
                if room.state and room.host_gone is None:
                    self.enqueue(room,peer,room.state)
                return
            state=self.envelope(peer,"state",media_state(data))
            room.state=state
            self.forward(room,peer,state)
            return
        if kind=="chat" and not (set(data)-ENVELOPE-{"text"}):
            text=clean_string(data.get("text"),300)
            self.forward(room,peer,self.envelope(peer,"chat",{"text":text}))
            return
        if kind=="react" and not (set(data)-ENVELOPE-{"emoji"}):
            emoji=clean_string(data.get("emoji"),12)
            self.forward(room,peer,self.envelope(peer,"react",{"emoji":emoji}))
            return
        if kind in ("poll","vote"):
            now=time.monotonic()
            room.polls={k:v for k,v in room.polls.items() if v.until>now}
            poll_id=clean_string(data.get("pollId"),80)
            p=room.polls.get(poll_id)
            if kind=="vote" and not (set(data)-ENVELOPE-{"pollId","option"}):
                option=data.get("option")
                if not p or p.closed or type(option) is not int or not 0<=option<p.count:
                    raise ValueError("invalid vote")
                self.forward(room,peer,self.envelope(peer,"vote",{"pollId":poll_id,"option":option}))
                return
            if kind=="poll" and not (set(data)-ENVELOPE-{"pollId","question","options","option"}):
                question=clean_string(data.get("question"),180)
                options=data.get("options")
                if not isinstance(options,list) or not 2<=len(options)<=6:
                    raise ValueError("invalid poll")
                options=[clean_string(x,100) for x in options]
                result={"pollId":poll_id,"question":question,"options":options}
                if "option" in data and data["option"] is not None:
                    option=data["option"]
                    if (not p or p.owner!=peer.join_id or p.closed or type(option) is not int or
                        not -1<=option<p.count or len(options)!=p.count):
                        raise ValueError("invalid poll completion")
                    p.closed=True
                    result["option"]=option
                else:
                    if p or len(room.polls)>=16:
                        raise ValueError("poll already exists")
                    room.polls[poll_id]=Poll(peer.join_id,len(options),now+POLL_TTL)
                self.forward(room,peer,self.envelope(peer,"poll",result))
                return
        raise ValueError("invalid room message")

    async def sender(self,room,peer):
        try:
            while True:
                data=await peer.queue.get()
                if isinstance(data,int):
                    await asyncio.wait_for(peer.ws.close(data),SEND_TIMEOUT)
                    return
                if not peer.active or not self.active(room) or not self.valid_session(peer.account,peer.sid):
                    await asyncio.wait_for(peer.ws.close(4004),SEND_TIMEOUT)
                    return
                await asyncio.wait_for(peer.ws.send_json(data),SEND_TIMEOUT)
        except (TimeoutError,RuntimeError,WebSocketDisconnect):
            return

    async def websocket(self,ws,authorize_token,limiter):
        if ws.query_params or ws.headers.get("origin") not in (None,ORIGIN):
            await ws.close(1008)
            return
        try:
            ip=ws.client.host if ws.client else "unknown"
            limiter.take("room-open:"+ip,100,60)
        except HTTPException:
            await ws.close(1013)
            return
        await ws.accept()
        peer=None;room=None;writer=None
        try:
            hello=decode_frame(await asyncio.wait_for(ws.receive_text(),8),2048)
            if not {"type","room","member","name","mode"}<=set(hello) or set(hello)-{
                "type","room","member","name","mode","session"} or hello["type"]!="hello":
                raise HTTPException(400,"invalid_message")
            invite=hello["room"];member=hello["member"];mode=hello["mode"]
            if not isinstance(invite,str) or not INVITE.fullmatch(invite) or                not isinstance(member,str) or not MEMBER.fullmatch(member) or mode not in ("create","join"):
                raise HTTPException(410,"room_expired")
            name=clean_string(hello["name"],80)
            account=None;sid=None
            token=hello.get("session")
            if token is not None:
                with self.store.db() as db:
                    row=authorize_token(token,db)
                    account=row["account_id"];sid=row["id"]
            peer=RoomPeer(ws,member,name,"guest",sid,account,ws.headers.get("origin")==ORIGIN)
            if mode=="create":
                if not account: raise HTTPException(401,"login_required")
                limiter.take("room-create:"+account,10,60)
            room=self.attach(invite,mode,peer)
            try:
                await asyncio.wait_for(ws.send_json({"type":"ready","host":peer.role=="host","room":invite,"host_online":room.host_gone is None,"server_time":time.time()}),SEND_TIMEOUT)
            finally:
                # The secret invite is never retained in room state or logged.
                invite=None;hello=None;token=None
            writer=asyncio.create_task(self.sender(room,peer))
            self.forward(room,peer,self.envelope(peer,"join"))
            if peer.role!="host" and room.state and room.host_gone is None:
                self.enqueue(room,peer,room.state)
            while peer.active and not writer.done():
                if not self.active(room):
                    self.close_room(room)
                    break
                if not self.valid_session(peer.account,peer.sid):
                    self.detach(room,peer,4001)
                    break
                try:
                    frame=await asyncio.wait_for(ws.receive_text(),10)
                except TimeoutError:
                    continue
                limiter.take("room-connection:"+peer.join_id,180,60)
                if not peer.active or not self.active(room):
                    self.close_room(room)
                    break
                if not self.valid_session(peer.account,peer.sid):
                    self.detach(room,peer,4001)
                    break
                try:
                    self.receive(room,peer,decode_frame(frame,8192))
                except (ValueError,TypeError,OverflowError,RecursionError):
                    self.enqueue(room,peer,{"type":"error","error":"invalid_message"})
        except HTTPException as exc:
            if peer and room and writer:
                self.detach(room,peer,1008)
            else:
                try:
                    await asyncio.wait_for(ws.send_json({"type":"error","error":exc.detail}),SEND_TIMEOUT)
                    await ws.close(1008)
                except (RuntimeError,WebSocketDisconnect,TimeoutError):
                    pass
        except (TimeoutError,ValueError,TypeError,OverflowError,RecursionError,KeyError):
            if peer and room and writer:
                self.detach(room,peer,1008)
            else:
                try:
                    await ws.close(1008)
                except (RuntimeError,WebSocketDisconnect):
                    pass
        except (RuntimeError,WebSocketDisconnect):
            pass
        finally:
            if peer and room:
                self.detach(room,peer)
            if writer:
                try:
                    await asyncio.wait_for(writer,SEND_TIMEOUT)
                except TimeoutError:
                    writer.cancel()
