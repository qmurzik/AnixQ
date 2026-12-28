(function () {
  'use strict';
  var id = (location.hash || '').slice(1).toLowerCase();
  var $ = function (x) { return document.getElementById(x); };
  function validInvite(value) {return /^[0-9a-f]{32}$/.test(value);}
  function endpoint() {
    var u=new URL(document.querySelector('meta[name="anixq-id-api"]').content);
    if(u.protocol!=='https:'||u.username||u.password||u.pathname!=='/'||u.search||u.hash)throw new Error('Сервер не настроен');
    return u.origin.replace(/^https:/,'wss:')+'/v1/rooms/live';
  }
  if (!validInvite(id)) {
    $('introText').textContent = id ? 'Старая ссылка на комнату больше не действует. Попросите создать новое приглашение в AnixQ.' : 'Ссылка на комнату неполная — попросите прислать её ещё раз.';
    $('watchWeb').hidden = true; $('name').hidden = true; $('openApp').hidden=true;
    return;
  }
  $('openApp').href = 'anixq://room/' + id;
  try { $('name').value = localStorage.getItem('anixq.name') || ''; } catch (e) {}

  var me = 'web-' + Array.from(crypto.getRandomValues(new Uint8Array(16)), x=>x.toString(16).padStart(2,'0')).join('');
  var myName = 'Гость', ws = null, connected = false, retryTimer=null, retries=0, terminal=false;
  var participants = Object.create(null);
  var current = null; // authoritative metadata + playback state
  var mode = null, video = null;
  var applying = false, needsSync = true, lastSent = 0, loadEpoch=0;
  var hostOnline = false, hostMember = null, lastState = 0, pingTimer = null, serverOffset = 0;
  var waitingForHost = true, firstState = true, lastStateStamp = -1, started = false;

  function suspendPlayback(status, detail) {
    needsSync = true;
    waitingForHost = true;
    pause();
    $('sync').textContent = status;
    if (!video && detail) { $('wait').hidden = false; $('wait').textContent = detail; }
  }
  function terminate(message) {
    terminal = true; connected = false; ++loadEpoch;
    clearTimeout(retryTimer); clearInterval(pingTimer);
    suspendPlayback('Комната завершена', message);
    clearStage();
    $('wait').hidden = false; $('wait').textContent = message;
    setConn(false, 'Комната недоступна');
    $('resync').disabled = true;
    $('chatInput').disabled = true;
    $('chatForm').querySelector?.('button')?.setAttribute('disabled','');
    Array.from($('emojis').children).forEach(b => b.disabled = true);
    if (poll) { poll.closed = true; renderPoll(); }
    if (ws && ws.readyState < WebSocket.CLOSING) ws.close();
  }

  function toast(t) { var el = $('toast'); el.textContent = t; el.classList.add('show'); clearTimeout(toast.t); toast.t = setTimeout(function () { el.classList.remove('show'); }, 2500); }

  function reconnect() {
    if(terminal||retryTimer)return;
    retryTimer=setTimeout(function(){retryTimer=null;connect()},Math.min(15000,500*2**Math.min(retries++,5)));
  }
  function connect() {
    if(terminal)return;
    if(navigator.onLine===false){setConn(false,'Нет интернета');reconnect();return;}
    clearTimeout(retryTimer);retryTimer=null;
    var old=ws;ws=null;if(old&&old.readyState<WebSocket.CLOSING)old.close();
    connected=false;clearInterval(pingTimer);suspendPlayback('Подключение…');setConn(false,'Подключаемся…');
    var socket;
    try{socket=new WebSocket(endpoint());}catch{reconnect();return;}
    ws=socket;
    var timer=setTimeout(()=>{if(ws===socket&&!connected)socket.close()},8000);
    socket.onopen=function(){if(ws===socket)socket.send(JSON.stringify({type:'hello',room:id,member:me,name:myName,mode:'join'}));};
    socket.onmessage=function(event){
      if(ws!==socket||typeof event.data!=='string'||event.data.length>65536)return;
      try{
        var data=JSON.parse(event.data);
        if(!connected){
          if(data.type==='ready'&&data.room===id&&data.host===false){
            connected=true;retries=0;clearTimeout(timer);setConn(true,'AnixQ · в сети');participants=Object.create(null);renderPeople();
            hostOnline=data.host_online!==false;
            waitingForHost=!hostOnline || !lastState || Date.now()-lastState>30000; firstState=true; lastState=0; lastStateStamp=-1;
            if (Number.isFinite(data.server_time)) serverOffset=data.server_time-Date.now()/1000;
            pingTimer=setInterval(function(){if(ws===socket&&connected)publish({type:'ping'});},20000);
            send('join');
          } else if(data.type==='error'){
            if(['member_in_use','rooms_busy','room_full','rate_limited'].includes(data.error)){
              setConn(false,'Повторяем подключение…'); reconnect(); socket.close();
            } else terminate('Комната недоступна. Попросите ведущего создать новую ссылку.');
          }
          return;
        }
        if(data.type==='error'){toast('Сервер не принял действие.');return;}
        if(data.type==='closed'){terminate('Ведущий завершил комнату.');return;}
        onMessage(data);
      }catch{}
    };
    socket.onerror=function(){if(socket.readyState<WebSocket.CLOSING)socket.close()};
    socket.onclose=function(event){
        clearTimeout(timer);if(ws!==socket)return;ws=null;connected=false;clearInterval(pingTimer);
        if(terminal)return;
        suspendPlayback('Связь потеряна', 'Связь потеряна. Подключаемся снова…');
        // The server sends error then closes with 1008, including retryable join errors.
        if(retryTimer)return;
        if([4001,4004,4404,1008].includes(event.code)){terminate('Комната завершена или ссылка истекла. Попросите ведущего создать новое приглашение.');return;}
        setConn(false,'Переподключаемся…');reconnect();
    };
  }

  function publish(obj) {
    if(!connected||ws?.readyState!==WebSocket.OPEN)return false;
    // Browser guests do not send playback commands, stream links or authorization data.
    if(!['join','leave','chat','react','vote','ping'].includes(obj.type))return false;
    try{ws.send(JSON.stringify(obj));return true;}catch{return false;}
  }

  function setConn(on, text) { $('dot').classList.toggle('on', on); $('connText').textContent = text; }

  // ---------- room protocol ----------
  function send(type) {
    var m = {type:type};
    if(publish(m))lastSent=Date.now();
  }
  // A browser guest follows the host. A local playback gesture is not broadcast.
  function localChange(kind) {
    if(applying||!current||needsSync)return;
    if(kind==='seek'&&Math.abs(currentTime()-target(current))>3)apply(current);
  }

  // ---------- chat, reactions, polls ----------
  var EMOJIS = ['😂', '😱', '😭', '🔥', '❤️', '👏', '🤯', '💀'];
  var poll = null;
  EMOJIS.forEach(function (e) {
    var b = document.createElement('button'); b.textContent = e;
    b.onclick = function () { if(sendExtra('react', { emoji: e }))flyEmoji(e); };
    $('emojis').appendChild(b);
  });
  $('chatForm').addEventListener('submit', function (ev) {
    ev.preventDefault();
    var t = $('chatInput').value.trim(); if (!t) return;
    if(sendExtra('chat', { text: t.slice(0, 300) })){ $('chatInput').value = ''; addChat(myName, t); }else toast('Нет связи с комнатой');
  });
  function sendExtra(type, extra) {
    var m = { type: type };
    for (var k in extra) m[k] = extra[k];
    return publish(m);
  }
  function addChat(name, text) {
    var row = document.createElement('div');
    var b = document.createElement('b'); b.textContent = name + ': ';
    row.appendChild(b); row.appendChild(document.createTextNode(text));
    var list = $('chatList'); list.appendChild(row);
    while (list.children.length > 60) list.removeChild(list.firstChild);
    list.scrollTop = list.scrollHeight;
  }
  function flyEmoji(e) {
    var el = document.createElement('div'); el.className = 'fly'; el.textContent = e;
    el.style.left = (55 + Math.random() * 35) + '%';
    $('stage').appendChild(el);
    setTimeout(function () { el.remove(); }, 3000);
  }
  function renderPoll() {
    var box = $('poll');
    if (!poll) { box.hidden = true; return; }
    box.hidden = false; box.innerHTML = '';
    var h = document.createElement('h3'); h.textContent = '🗳 ' + poll.question; box.appendChild(h);
    poll.options.forEach(function (o, i) {
      var n = 0; for (var k in poll.votes) if (poll.votes[k] === i) n++;
      var b = document.createElement('button');
      b.innerHTML = '<span></span><b></b>'; b.firstChild.textContent = o; b.lastChild.textContent = n;
      if (poll.closed && poll.winner === i) b.className = 'win';
      b.disabled = poll.closed;
      b.onclick = function () { if(sendExtra('vote', { pollId: poll.id, option: i })){poll.votes[me] = i; renderPoll();} };
      box.appendChild(b);
    });
  }

  function onMessage(m) {
    if (!m || typeof m.from!=='string' || m.from===me) return;
    if (m.type === 'leave') {
      delete participants[m.from]; renderPeople();
      if(m.from===hostMember){hostOnline=false;suspendPlayback('Ведущий не в сети', 'Ждём возвращения ведущего…');}
      return;
    }
    participants[m.from] = { name: m.name || 'Друг', seen: Date.now() };
    renderPeople();
    if (m.type === 'chat' && m.text) { addChat(m.name || 'Друг', m.text); return; }
    if (m.type === 'react' && m.emoji) { flyEmoji(String(m.emoji).slice(0, 4)); return; }
    if (m.type === 'poll' && m.pollId) {
      if (poll && poll.id === m.pollId && m.option != null) { poll.closed = true; poll.winner = m.option; renderPoll(); var pid = poll.id; setTimeout(function () { if (poll && poll.id === pid) { poll = null; renderPoll(); } }, 8000); }
      else if (!poll || poll.id !== m.pollId) { poll = { id: m.pollId, question: m.question, options: m.options || [], votes: Object.create(null), closed: false }; renderPoll(); toast('Голосование: ' + m.question); }
      return;
    }
    if (m.type === 'vote' && poll && poll.id === m.pollId) { poll.votes[m.from] = m.option; renderPoll(); return; }
    if (m.type === 'join') {if(m.from===hostMember)hostOnline=true;return;}
    if (m.type !== 'state' || !Number.isInteger(m.episodeId)) return;
    hostMember=m.from;
    var freshState = firstState || (Number.isFinite(m.sentAt) && m.sentAt > lastStateStamp);
    if(freshState)lastState=Date.now();
    // A retained state during host reconnect grace is useful metadata,
    // but never permission to resume playing while the host is offline.
    if (!firstState && Number.isFinite(m.sentAt) && m.sentAt > lastStateStamp) hostOnline=true;
    firstState=false;
    if(Number.isFinite(m.sentAt))lastStateStamp=Math.max(lastStateStamp,m.sentAt);
    waitingForHost=!hostOnline || !lastState || Date.now()-lastState>30000;
    needsSync = waitingForHost;
    var changed=!current||['slug','episodeId','teamId','catalogSource','playbackSource','balancer','dubbing'].some(k=>current[k]!==m[k]);
    current = m;
    $('title').textContent = m.titleName || 'Аниме';
    $('sub').textContent = 'Серия ' + (m.episodeNumber || '?') + (m.team ? ' · ' + m.team : '');
    document.title = (m.titleName || 'Смотрим вместе') + ' — AnixQ';
    if (changed) { load(m); }
    if(!needsSync)apply(m);else suspendPlayback('Ведущий не в сети','Ждём возвращения ведущего…');
  }

  function target(m) {
    var t = m.position || 0;
    if (m.playing) t += Math.min(30,Math.max(0, Date.now()/1000 + serverOffset - m.sentAt || 0)) * (m.rate || 1);
    return t;
  }

  function apply(m) {
    if(!connected||needsSync||waitingForHost||terminal||!video)return;
    applying = true;
    if (Number.isFinite(m.rate) && m.rate > 0 && m.rate <= 5) video.playbackRate=m.rate;
    clearTimeout(apply.t);
    apply.t = setTimeout(function () { applying = false; }, 900);
    var t = target(m);
    if (Math.abs(currentTime() - t) > 2) seek(t);
    if (m.playing && !isPlaying()) play();
    if (!m.playing && isPlaying()) pause();
    $('sync').textContent = 'Синхронизировано ' + new Date().toLocaleTimeString('ru-RU', { hour: '2-digit', minute: '2-digit', second: '2-digit' });
  }

  // ---------- players ----------
  function clearStage() {
    mode=null;
    if (hls) { try { hls.destroy(); } catch (e) {} hls = null; }
    if (video) { video.pause(); video.removeAttribute('src'); video.load(); video.remove(); video = null; }
    $('wait').hidden = true;
  }

  // ---------- AniLibria: their own stream, so the browser plays a real <video> (exact sync, no ads) ----------
  var LIBRIA = 'https://anilibria.top/api/v1';
  function isLibria(team) { return /ani\s*libria|анилибри/i.test(team || ''); }
  function norm(s) { return (s || '').toLowerCase().replace(/ё/g, 'е').replace(/[^a-zа-я0-9]+/g, ''); }
  function getJson(u) { return fetch(u).then(function (r) { if (!r.ok) throw new Error(r.status); return r.json(); }); }
  function libriaRelease(m) {
    // The AnimeLib slug ("123--jujutsu-kaisen") is usually AniLibria's alias; otherwise search by the Russian name.
    var alias = (m.slug || '').replace(/^\d+--/, '').replace(/-anime$/, '');
    var want = norm(m.titleName);
    var byAlias = alias ? getJson(LIBRIA + '/anime/releases/' + encodeURIComponent(alias)).then(function (r) {
      // Same alias but another season / film: trust the name over the alias.
      if (want && r.name && norm(r.name.main) !== want && norm(r.name.english) !== want) throw new Error('other');
      return r;
    }) : Promise.reject();
    return byAlias.catch(function () {
      return getJson(LIBRIA + '/app/search/releases?query=' + encodeURIComponent(m.titleName || alias)).then(function (list) {
        if (!list || !list.length) throw new Error('not found');
        var hit = list.filter(function (r) { return r.name && (norm(r.name.main) === want || norm(r.name.english) === want); })[0];
        if (!hit) throw new Error('no exact match');  // a wrong release would be worse than Kodik
        return getJson(LIBRIA + '/anime/releases/' + hit.id);
      });
    });
  }
  function libriaStream(m) {
    return libriaRelease(m).then(function (r) {
      var n = parseFloat(m.episodeNumber);
      var ep = (r.episodes || []).filter(function (e) { return Number(e.ordinal) === n; })[0];
      var url = ep && (ep.hls_1080 || ep.hls_720 || ep.hls_480);
      if (!url) throw new Error('no episode');
      var media=new URL(url);
      if(media.protocol!=='https:'||media.username||media.password)throw new Error('invalid media');
      return media.href;
    });
  }
  var hlsLib = null, hls = null;
  function loadHlsJs() {
    if (window.Hls) return Promise.resolve(window.Hls);
    if (hlsLib) return hlsLib;
    hlsLib = new Promise(function (ok, fail) {
      var s = document.createElement('script');
      s.src = './vendor/hls-1.5.17.min.js';
      s.onload = function () { ok(window.Hls); }; s.onerror = fail;
      document.head.appendChild(s);
    });
    return hlsLib;
  }

  function makeVideo(onFail) {
    mode = 'video';
    video = document.createElement('video');
    video.controls = true; video.playsInline = true; video.preload = 'auto';
    video.setAttribute('referrerpolicy', 'no-referrer');
    video.addEventListener('error', onFail, { once: true });
    video.addEventListener('play', function () { localChange('play'); });
    video.addEventListener('pause', function () { localChange('pause'); });
    video.addEventListener('seeked', function () { localChange('seek'); });
    video.addEventListener('loadedmetadata', function () { if (current) apply(current); });
    $('stage').appendChild(video);
    $('kodikNote').hidden = true;
    return video;
  }

  function loadLibria(m) {
    $('wait').hidden = false; $('wait').textContent = 'Открываем плеер AniLibria…';
    var episode = m.episodeId, generation=++loadEpoch;
    libriaStream(m).then(function (url) {
      if (!current || current.episodeId !== episode || generation!==loadEpoch) return;
      $('wait').hidden = true;
      var failed = false;
      var fail = function () { if (failed) return; failed = true; if(generation===loadEpoch) fallback(); };
      var v = makeVideo(fail);
      if (v.canPlayType('application/vnd.apple.mpegurl')) { v.src = url; }
      else return loadHlsJs().then(function (Hls) {
        if(generation!==loadEpoch)return;
        if (!Hls || !Hls.isSupported()) throw new Error('hls');
        hls = new Hls({ maxBufferLength: 60 });
        hls.on(Hls.Events.ERROR, function (_, d) { if (d && d.fatal) fail(); });
        hls.loadSource(url); hls.attachMedia(v);
      });
    }).then(function () {
      if (video) toast('Плеер AniLibria готов');
    }).catch(function () {
      if (current && current.episodeId === episode && generation===loadEpoch) fallback();
    });
  }

  function fallback() {
    clearStage();$('wait').hidden=false;
    $('wait').textContent='Источник недоступен в браузере. Откройте эту комнату в приложении AnixQ.';
    $('kodikNote').hidden=false;
  }
  function load(m) {
    ++loadEpoch;clearStage();
    // Pult server sends media metadata only. Never execute a URL received in a room message.
    if(isLibria(m.team)){loadLibria(m);return;}
    fallback();
  }
  function currentTime(){return video?.currentTime||0;}
  function isPlaying(){return !!(video&&!video.paused&&!video.ended);}
  function seek(t){if(video){try{video.currentTime=t;}catch{}}}
  function play(){if(video){var p=video.play();if(p?.catch)p.catch(()=>toast('Нажмите ▶, чтобы начать'));}}
  function pause(){video?.pause();}

  function renderPeople() {
    var names = [];
    for (var k in participants) { names.push(participants[k].name); }
    $('people').textContent = names.length ? 'Вместе с вами: ' + names.slice(0, 4).join(', ') + (names.length > 4 ? ' и ещё ' + (names.length - 4) : '') : 'В комнате: только вы';
  }

  // ---------- start ----------
  $('watchWeb').addEventListener('click', function () {
    if(started)return; started=true;
    myName = ($('name').value || '').trim() || 'Гость из браузера';
    try { localStorage.setItem('anixq.name', $('name').value.trim()); } catch (e) {}
    $('intro').hidden = true; $('room').hidden = false; $('conn').hidden = false;
    connect();
    setInterval(function () {
      renderPeople();
      if (!connected) return;
      // The app keeps the beat; the browser only asks when it has nothing to follow yet.
      if(lastState&&Date.now()-lastState>30000)suspendPlayback('Ждём состояние ведущего','Ждём состояние ведущего…');
      if (Date.now() - lastSent > 15000) send('join');
    }, 10000);
  });
  $('resync').addEventListener('click', function () { if(!connected||terminal){toast('Нет связи с комнатой');return;} needsSync = true; send('join'); toast('Запросили позицию у ведущего'); });
  window.addEventListener('pagehide', function () { send('leave'); connected=false;terminal=true;clearTimeout(retryTimer);clearInterval(pingTimer);if(ws)ws.close();pause(); });
  window.addEventListener('pageshow', function (ev) { if(ev.persisted&&started){terminal=false;connect();} });
})();
