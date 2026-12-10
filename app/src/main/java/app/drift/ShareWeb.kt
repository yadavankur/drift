package app.drift

/**
 * The little web player for sharing on Wi-Fi. No inline scripts (the security policy forbids them);
 * song names are only ever set with textContent, never as HTML. Plays in shuffle, like Drift.
 */
object ShareWeb {
    val LOGIN = """<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Drift</title>
<link rel="stylesheet" href="/app.css"></head><body class="login">
<h1 class="logo">drift</h1>
<p>Type the 6-digit code shown on the phone that's sharing.</p>
<form method="post" action="/login">
<input name="code" inputmode="numeric" autocomplete="one-time-code" pattern="[0-9]{6}" maxlength="6" required autofocus>
<button type="submit">Listen</button></form>
</body></html>"""

    val APP = """<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Drift</title>
<link rel="stylesheet" href="/app.css"></head><body>
<header><span class="logo">drift</span><select id="list"><option value="">All songs</option></select></header>
<input id="q" type="search" placeholder="Search" autocomplete="off">
<div id="now"><img id="art" alt=""><div><div id="title">Pick a song</div><div id="sub"></div></div></div>
<audio id="player" controls preload="none"></audio>
<div class="row"><button id="shuffle">Shuffle</button><button id="next">Next</button></div>
<ul id="songs"></ul>
<script src="/app.js"></script></body></html>"""

    val CSS = """
:root{color-scheme:dark}*{box-sizing:border-box}
body{margin:0;padding:16px;background:#0B0D12;color:#ECEFF5;font:16px system-ui,sans-serif;max-width:720px;margin:auto}
.logo{font-weight:800;font-size:28px;background:linear-gradient(90deg,#FF7A45,#FFC069,#6FE3D0);-webkit-background-clip:text;background-clip:text;color:transparent}
header{display:flex;justify-content:space-between;align-items:center;gap:12px}
select,input,button{font:inherit;color:#ECEFF5;background:#161A24;border:0;border-radius:12px;padding:10px 14px}
#q{width:100%;margin:12px 0}
button{background:#FF7A45;color:#0B0D12;font-weight:700;cursor:pointer}
.row{display:flex;gap:8px;margin:8px 0}
#now{display:flex;gap:12px;align-items:center;margin:8px 0}
#art{width:56px;height:56px;border-radius:10px;background:#161A24;object-fit:cover}
#sub,.s{color:#8A93A8;font-size:13px}
audio{width:100%}
ul{list-style:none;padding:0;margin:0}
li{padding:10px 4px;border-bottom:1px solid #161A24;cursor:pointer}
li:hover{background:#161A24}
li.on{color:#FF7A45}
.login{text-align:center;padding-top:15vh}
.login input{font-size:28px;letter-spacing:8px;text-align:center;width:10ch;margin:16px}
"""

    val JS = """
'use strict';
const ${'$'} = id => document.getElementById(id);
let songs = [], lists = [], view = [], byId = new Map(), current = null;
function el(tag, text, cls) { const e = document.createElement(tag); e.textContent = text; if (cls) e.className = cls; return e; }
function render() {
  const q = ${'$'}('q').value.trim().toLowerCase();
  const ul = ${'$'}('songs'); ul.replaceChildren();
  const shown = q ? view.filter(s => (s.t + ' ' + s.s).toLowerCase().includes(q)) : view;
  for (const s of shown.slice(0, 1500)) {
    const li = el('li', s.t); li.appendChild(document.createElement('br')); li.appendChild(el('span', s.s, 's'));
    if (current && current.id === s.id) li.className = 'on';
    li.addEventListener('click', () => play(s));
    ul.appendChild(li);
  }
}
function pickList() {
  const i = ${'$'}('list').value;
  view = i === '' ? songs : lists[+i].ids.map(id => byId.get(id)).filter(Boolean);
  render();
}
function play(s) {
  current = s;
  const p = ${'$'}('player');
  p.src = '/s/' + encodeURIComponent(s.id);
  p.play().catch(() => {});
  ${'$'}('title').textContent = s.t; ${'$'}('sub').textContent = s.s;
  ${'$'}('art').src = '/a/' + encodeURIComponent(s.id);
  render();
}
function shuffleNext() {
  const pool = view.length ? view : songs;
  if (!pool.length) return;
  let s = pool[Math.floor(Math.random() * pool.length)];
  if (pool.length > 1 && current && s.id === current.id) s = pool[(pool.indexOf(s) + 1) % pool.length];
  play(s);
}
${'$'}('q').addEventListener('input', render);
${'$'}('list').addEventListener('change', pickList);
${'$'}('shuffle').addEventListener('click', shuffleNext);
${'$'}('next').addEventListener('click', shuffleNext);
${'$'}('player').addEventListener('ended', shuffleNext);
fetch('/api/library', { credentials: 'same-origin' }).then(r => {
  if (r.status === 401) { location.reload(); throw new Error('signed out'); }
  return r.json();
}).then(d => {
  songs = d.songs; lists = d.lists; songs.forEach(s => byId.set(s.id, s));
  lists.forEach((l, i) => { const o = el('option', l.n); o.value = String(i); ${'$'}('list').appendChild(o); });
  view = songs; render();
}).catch(() => {});
"""
}
