// Embedded local web dashboard served at http://<device-ip>/ (works offline, no external assets).
#pragma once
#include <Arduino.h>

const char DASHBOARD_HTML[] PROGMEM = R"HTML(<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>BuildX Smart Guard — Local</title>
<style>
:root{--bg:#081321;--panel:#142334;--text:#EEF2F7;--muted:#8B9AB0;--ok:#35D6A6;--warn:#FFB547;--danger:#EF4444;--crit:#DC2626}
*{box-sizing:border-box}body{margin:0;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:var(--bg);color:var(--text)}
header{display:flex;justify-content:space-between;align-items:center;padding:16px 20px;border-bottom:1px solid var(--panel)}
h1{font-size:16px;margin:0;letter-spacing:.3px}small{color:var(--muted)}
main{max-width:720px;margin:0 auto;padding:16px}
.banner{border-radius:14px;padding:18px 20px;font-weight:700;font-size:22px;letter-spacing:.5px;color:#081321;background:var(--muted)}
.banner small{display:block;font-weight:500;font-size:13px;color:inherit;opacity:.8;margin-top:4px}
.grid{display:grid;grid-template-columns:repeat(2,1fr);gap:12px;margin-top:12px}
.tile{background:var(--panel);border-radius:14px;padding:14px 16px}
.tile .k{color:var(--muted);font-size:12px;text-transform:uppercase;letter-spacing:.8px}
.tile .v{font-size:30px;font-weight:650;margin-top:6px;font-variant-numeric:tabular-nums}
.row{display:flex;gap:12px;margin-top:12px;align-items:center;flex-wrap:wrap}
button{background:var(--panel);color:var(--text);border:1px solid #2a3d55;border-radius:10px;padding:12px 16px;font-size:15px;min-height:44px;cursor:pointer}
button:disabled{opacity:.45;cursor:not-allowed}
.note{color:var(--muted);font-size:12px;line-height:1.5;margin-top:18px}
@keyframes f{50%{opacity:.55}}.crit{animation:f .8s infinite}
</style></head><body>
<header><h1>BuildX Smart Guard <small>local</small></h1><small id="net">—</small></header>
<main>
<div id="banner" class="banner">CONNECTING…<small>Waiting for device data</small></div>
<div class="grid">
<div class="tile"><div class="k">Smoke (raw ADC)</div><div class="v" id="smoke">—</div></div>
<div class="tile"><div class="k">Water</div><div class="v" id="water">—</div></div>
<div class="tile"><div class="k">Temperature</div><div class="v" id="temp">—</div></div>
<div class="tile"><div class="k">Humidity</div><div class="v" id="hum">—</div></div>
</div>
<div class="row"><button id="mute" disabled>Mute warning (30 s)</button><small id="upd">—</small></div>
<p class="note">Smoke values are raw ADC readings, not ppm. Educational prototype — not a certified fire alarm or gas detector.
Danger and critical alarms cannot be muted.</p>
</main>
<script>
const $=id=>document.getElementById(id);let last=0,data=null;
const col={NORMAL:'var(--ok)',WARMUP:'var(--warn)',WARNING:'var(--warn)',SENSOR_ERROR:'var(--warn)',DANGER:'var(--danger)',CRITICAL:'var(--crit)'};
function render(){const age=(Date.now()-last)/1000;const b=$('banner');
 if(!data||age>4){b.className='banner';b.style.background='var(--muted)';b.innerHTML='DATA STALE<small>No update for '+Math.round(age)+' s — readings may be outdated</small>';$('mute').disabled=true;return}
 const d=data;b.className='banner'+(d.state==='CRITICAL'?' crit':'');b.style.background=col[d.state]||'var(--muted)';
 b.style.color=(d.state==='DANGER'||d.state==='CRITICAL')?'#fff':'#081321';
 let sub=d.state==='WARMUP'?'Sensor stabilising: '+d.warmupRemaining+' s':d.muted?'Warning buzzer muted':'Live';
 b.innerHTML=(d.state==='SENSOR_ERROR'?'SENSOR ERROR':d.state)+'<small>'+sub+'</small>';
 $('smoke').textContent=d.smoke.raw;$('water').textContent=d.water.pct+'%';
 $('temp').textContent=d.climate.valid?d.climate.temperature.toFixed(1)+'°C':'—';
 $('hum').textContent=d.climate.valid?Math.round(d.climate.humidity)+'%':'—';
 $('net').textContent=(d.net.wifi?'Wi-Fi '+d.net.rssi+' dBm':'Wi-Fi off')+' · '+(d.net.cloud?'cloud online':'cloud offline');
 $('upd').textContent='Updated '+Math.round(age)+' s ago · seq '+d.seq;
 const m=$('mute');m.textContent=d.muted?'Unmute':'Mute warning';m.disabled=!(d.muted||d.severity===1)}
async function poll(){try{const r=await fetch('/api',{cache:'no-store'});data=await r.json();last=Date.now()}catch(e){}render()}
$('mute').onclick=async()=>{try{await fetch('/mute',{method:'POST'})}catch(e){}poll()};
setInterval(poll,1000);setInterval(render,500);poll();
</script></body></html>)HTML";
