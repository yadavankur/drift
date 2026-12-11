package app.drift

/**
 * The little web player for sharing on Wi-Fi. No inline scripts (the security policy forbids them);
 * song names are only ever set with textContent, never as HTML.
 *
 * #71: "Who's listening?" (the phone's listeners and Guest, no passwords), the listener's skin
 * colours and fonts (/skin.css), and a smart shuffle with their weights. Everything happens in the
 * browser: search, lists, shuffle and the queue. The phone is only ever asked for things (the
 * song list, a song, a cover, the weights); nothing the page does changes anything on the phone.
 */
object ShareWeb {
    val LOGIN = """<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Drift</title>
<link rel="stylesheet" href="/app.css"><link rel="stylesheet" href="/skin.css"></head><body class="login">
<h1 class="logo">drift</h1>
<p>Type the 6-digit code shown on the phone that's sharing.</p>
<form method="post" action="/login">
<input name="code" inputmode="numeric" autocomplete="one-time-code" pattern="[0-9]{6}" maxlength="6" required autofocus>
<button type="submit">Listen</button></form>
</body></html>"""

    val APP = """<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Drift</title>
<link rel="stylesheet" href="/app.css"><link id="skin" rel="stylesheet" href="/skin.css"></head><body>
<header><span class="brand"><span class="logo">drift</span><span id="emblem"></span></span>
<button id="me" class="me" hidden></button></header>
<div id="hello" hidden></div>
<div class="row"><select id="list"><option value="">All songs</option></select></div>
<input id="q" type="search" placeholder="Search" autocomplete="off">
<div id="now"><img id="art" alt=""><div><div id="title">Pick a song</div><div id="sub"></div></div></div>
<audio id="player" controls preload="none"></audio>
<div class="row"><button id="shuffle">Shuffle</button><button id="next">Next</button></div>
<div id="peek" hidden><div class="s">Up next</div><ol id="upnext"></ol></div>
<ul id="songs"></ul>
<div id="who" hidden><div class="card"><h2>Who's listening?</h2><div id="people"></div>
<p class="s">Just for the shuffle. Playing here never changes anything on the phone.</p></div></div>
<script src="/app.js"></script></body></html>"""

    val CSS = """
:root{color-scheme:dark;--ink:#0B0D12;--deep:#161A24;--coral:#FF7A45;--amber:#FFC069;--foam:#6FE3D0;--mist:#8A93A8;--hi:#ECEFF5;--title:system-ui,sans-serif;--text:system-ui,sans-serif}
*{box-sizing:border-box}
body{margin:0;padding:16px;background:var(--ink);color:var(--hi);font:16px var(--text);max-width:720px;margin:auto}
.logo{font:800 28px var(--title);background:linear-gradient(90deg,var(--coral),var(--amber),var(--foam));-webkit-background-clip:text;background-clip:text;color:transparent}
.brand{display:flex;align-items:center;gap:8px}
#emblem{font-size:24px}
header{display:flex;justify-content:space-between;align-items:center;gap:12px}
select,input,button{font:inherit;color:var(--hi);background:var(--deep);border:0;border-radius:12px;padding:10px 14px}
select{width:100%}
#q{width:100%;margin:12px 0}
button{background:var(--coral);color:var(--ink);font-weight:700;cursor:pointer}
.row{display:flex;gap:8px;margin:8px 0}
#hello{font:700 18px var(--title);margin:12px 0 4px}
#now{display:flex;gap:12px;align-items:center;margin:8px 0}
#title{font-family:var(--title)}
#art{width:56px;height:56px;border-radius:10px;background:var(--deep);object-fit:cover}
#sub,.s{color:var(--mist);font-size:13px}
audio{width:100%}
ul,ol{list-style:none;padding:0;margin:0}
#peek{margin:4px 0 12px}
#upnext li{padding:4px 0;border:0;cursor:default;font-size:14px}
li{padding:10px 4px;border-bottom:1px solid var(--deep);cursor:pointer}
li:hover{background:var(--deep)}
li.on{color:var(--coral)}
.me,.person{display:inline-flex;align-items:center;gap:8px;background:var(--deep);color:var(--hi);font-weight:600}
.dot{display:inline-flex;align-items:center;justify-content:center;width:30px;height:30px;border-radius:50%;background:var(--c);color:#0B0D12;font-weight:800;font-size:15px}
.dot.emoji{background:transparent;border:2px solid var(--c);font-size:17px}
#who{position:fixed;inset:0;background:rgba(0,0,0,.6);display:flex;align-items:center;justify-content:center;padding:16px}
#who[hidden],#hello[hidden],#peek[hidden],.me[hidden]{display:none}
.card{background:var(--ink);border-radius:20px;padding:20px;max-width:420px;width:100%}
.card h2{margin:0 0 12px;font-family:var(--title)}
#people{display:flex;flex-direction:column;gap:8px}
.person{width:100%;justify-content:flex-start;padding:12px}
.login{text-align:center;padding-top:15vh}
.login input{font-size:28px;letter-spacing:8px;text-align:center;width:10ch;margin:16px}
"""

    val JS = """
'use strict';
const ${'$'} = id => document.getElementById(id);
let songs = [], lists = [], who = [], view = [], byId = new Map(), current = null;
let me = null, weights = null, queue = [], pos = -1, day = '';
function el(tag, text, cls) { const e = document.createElement(tag); e.textContent = text; if (cls) e.className = cls; return e; }
function shown(s) { return (me && me.r && s.r) ? s.r : s.t; }
function save(k, v) { try { localStorage.setItem(k, v); } catch (e) {} }
function load(k) { try { return localStorage.getItem(k); } catch (e) { return null; } }
function dot(p) {
  const d = el('span', p.e || (p.n.trim()[0] || '?').toUpperCase(), p.e ? 'dot emoji' : 'dot');
  d.style.setProperty('--c', p.c);
  return d;
}
function render() {
  const q = ${'$'}('q').value.trim().toLowerCase();
  const ul = ${'$'}('songs'); ul.replaceChildren();
  // Search the normal title, even on pirate day ("card" finds "Carrrd").
  const hits = q ? view.filter(s => (s.t + ' ' + s.s).toLowerCase().includes(q)) : view;
  for (const s of hits.slice(0, 1500)) {
    const li = el('li', shown(s)); li.appendChild(document.createElement('br')); li.appendChild(el('span', s.s, 's'));
    if (current && current.id === s.id) li.className = 'on';
    li.addEventListener('click', () => { play(s); queue = []; pos = -1; peek(); });
    ul.appendChild(li);
  }
}
function pickList() {
  const i = ${'$'}('list').value;
  view = i === '' ? songs : lists[+i].ids.map(id => byId.get(id)).filter(Boolean);
  queue = []; pos = -1; peek();
  render();
}
function play(s) {
  current = s;
  const p = ${'$'}('player');
  p.src = '/s/' + encodeURIComponent(s.id);
  p.play().catch(() => {});
  ${'$'}('title').textContent = shown(s); ${'$'}('sub').textContent = s.s;
  ${'$'}('art').src = '/a/' + encodeURIComponent(s.id);
  if ('mediaSession' in navigator) {
    try {
      navigator.mediaSession.metadata = new MediaMetadata({ title: shown(s), artist: s.s,
        artwork: [{ src: '/a/' + encodeURIComponent(s.id), type: 'image/png' }] });
    } catch (e) {}
  }
  render();
}
// A shuffled order of what's on show: weighted like Drift for a listener, plain for Guest.
function order(pool) {
  const keyed = pool.map(s => {
    const w = (weights && weights[s.id]) || 1;
    return [Math.log(Math.random() || 1e-12) / w, s];
  });
  keyed.sort((a, b) => b[0] - a[0]);
  return keyed.map(k => k[1]);
}
function shuffle() {
  const pool = view.length ? view : songs;
  if (!pool.length) return;
  queue = order(pool);
  if (queue.length > 1 && current && queue[0].id === current.id) queue.push(queue.shift());
  pos = 0; play(queue[0]); peek();
}
function next() {
  if (pos < 0 || pos + 1 >= queue.length) return shuffle();
  pos++; play(queue[pos]); peek();
}
function peek() {
  const ol = ${'$'}('upnext'); ol.replaceChildren();
  const soon = pos >= 0 ? queue.slice(pos + 1, pos + 4) : [];
  soon.forEach(s => ol.appendChild(el('li', shown(s) + ' · ' + s.s)));
  ${'$'}('peek').hidden = soon.length === 0;
}
function choose(p) {
  me = p; save('drift.who', String(p.i));
  ${'$'}('who').hidden = true;
  ${'$'}('skin').href = '/skin.css?p=' + p.i;
  ${'$'}('emblem').textContent = p.m || '';
  const b = ${'$'}('me'); b.replaceChildren(dot(p), el('span', p.n)); b.hidden = who.length < 2;
  const hi = ${'$'}('hello'); hi.textContent = 'Welcome, ' + p.n + ' ' + (day || p.e || '👋'); hi.hidden = false;
  weights = null; queue = []; pos = -1; peek();
  fetch('/api/weights?p=' + p.i, { credentials: 'same-origin' }).then(r => r.ok ? r.json() : null)
    .then(d => { if (d && me === p) weights = d.w; }).catch(() => {});
  if (current) { ${'$'}('title').textContent = shown(current); }
  render();
}
function ask() {
  const box = ${'$'}('people'); box.replaceChildren();
  who.forEach(p => {
    const b = el('button', '', 'person'); b.append(dot(p), el('span', p.n));
    b.addEventListener('click', () => choose(p));
    box.appendChild(b);
  });
  ${'$'}('who').hidden = false;
}
${'$'}('q').addEventListener('input', render);
${'$'}('list').addEventListener('change', pickList);
${'$'}('shuffle').addEventListener('click', shuffle);
${'$'}('next').addEventListener('click', next);
${'$'}('me').addEventListener('click', ask);
${'$'}('player').addEventListener('ended', next);
if ('mediaSession' in navigator) {
  try {
    navigator.mediaSession.setActionHandler('nexttrack', next);
    navigator.mediaSession.setActionHandler('play', () => ${'$'}('player').play().catch(() => {}));
    navigator.mediaSession.setActionHandler('pause', () => ${'$'}('player').pause());
  } catch (e) {}
}
fetch('/api/library', { credentials: 'same-origin' }).then(r => {
  if (r.status === 401) { location.reload(); throw new Error('signed out'); }
  return r.json();
}).then(d => {
  songs = d.songs; lists = d.lists; who = d.who || []; day = d.day || '';
  songs.forEach(s => byId.set(s.id, s));
  lists.forEach((l, i) => { const o = el('option', l.n); o.value = String(i); ${'$'}('list').appendChild(o); });
  view = songs; render();
  const saved = who.find(p => String(p.i) === load('drift.who'));
  if (saved) choose(saved); else if (who.length === 1) choose(who[0]); else if (who.length) ask();
}).catch(() => {});
"""
}
