"use strict";

/* Local forecast card: meteogram of temperature, rain, wind and pressure.
   Uses helpers from app.js ($, el, escapeHtml, fmtValue, compass). */

const FC_RANGES = [{ h: 24, label: "24 h" }, { h: 48, label: "48 h" }, { h: 120, label: "5 Tage" }, { h: 240, label: "10 Tage" }];
// hours of measured history in front of "now", per view
const FC_BACK = { 24: 5, 48: 8, 120: 12, 240: 24 };
const FC_POSITION = { VALLEY: "Senke / Tal", FLAT: "eben", SLOPE: "Hang", RIDGE: "Kuppe / Rücken" };
const FC_CACHE_MS = 10 * 60 * 1000;
const FC_COLORS = { temp: "#ff8a5c", rain: "#4ea1ff", wind: "#3fb9a6", gust: "#3fb9a6", pressure: "#b392f0" };
const fcCache = new Map();      // deviceId -> { at, data }
const fcRange = new Map();      // deviceId -> hours shown

const FC_ICON = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M17.5 19a4.5 4.5 0 1 0-1.4-8.78A6 6 0 0 0 4.3 12.6 3.5 3.5 0 0 0 6.5 19Z"/></svg>';

/** Forecast card at the end of each located device's section, plus the summary in its header. */
async function renderForecastCards(devices) {
  for (const sec of document.querySelectorAll(".device-section")) {
    const d = devices.find(x => String(x.id) === sec.dataset.device);
    if (!d?.hasLocation) sec.querySelector(".forecast-card")?.remove();
  }
  await Promise.all(devices.filter(d => d.hasLocation).map(async d => {
    const sec = document.querySelector(`.device-section[data-device="${d.id}"]`);
    if (!sec) return;
    let card = sec.querySelector(".forecast-card");
    if (!card) {
      card = el("section", "forecast-card");
      card.dataset.device = d.id;
      card.innerHTML = `<div class="fc-head"><span class="sensor-icon">${FC_ICON}</span>
        <div><h3>Lokale Vorhersage</h3><p class="fc-sub">lädt…</p></div></div>`;
      sec.querySelector(".fc-slot").appendChild(card);
    }
    const summary = () => sec.querySelector(".fc-summary");
    try {
      let hit = fcCache.get(d.id);
      if (!hit || Date.now() - hit.at > FC_CACHE_MS) {
        hit = { at: Date.now(), data: await api(`/api/devices/${d.id}/forecast`) };
        fcCache.set(d.id, hit);
      }
      // redraw only for new data, so a refresh keeps the chosen tab and hover
      const key = hit.at + "|" + d.name;
      if (card.dataset.key !== key) {
        drawForecastCard(card, d, hit.data);
        card.dataset.key = key;
      }
      if (summary()) summary().innerHTML = fcSummaryHtml(hit.data);
    } catch (err) {
      if (err.isAuth) return;
      card.querySelector(".fc-sub").textContent = "Vorhersage nicht verfügbar: " + err.message;
      if (summary()) summary().textContent = "Vorhersage nicht verfügbar";
    }
  }));
}

/** Two-day overview for the device header; tapping it scrolls to the meteogram. */
function fcSummaryHtml(f) {
  const today = new Date().toDateString();
  const tomorrow = new Date(Date.now() + 86400000).toDateString();
  const days = fcDayStats(f.hours.filter(h => h.time >= Date.now() - 3600000)).slice(0, 2);
  const parts = days.map(d => {
    const key = new Date(d.t).toDateString();
    const name = key === today ? "Heute" : key === tomorrow ? "Morgen"
      : new Date(d.t).toLocaleDateString(LOCALE, { weekday: "short" });
    return `<span class="fc-sum-day"><b>${escapeHtml(name)}</b> ${fcInt(d.max)}° / ${fcInt(d.min)}°`
      + ` · ${d.rain >= 0.1 ? fmtValue(d.rain, 1) + " mm" : "trocken"} · Böen ${fcInt(d.gust)} m/s</span>`;
  });
  return `${FC_ICON}${parts.join("")}<span class="fc-sum-link">Vorhersage ↓</span>`;
}

function drawForecastCard(card, device, f) {
  const hours = fcRange.get(device.id) || 24;
  const dev = f.device || {};
  const now = f.hours.find(h => h.time >= Date.now() - 1800000) || f.hours[0];
  const nowT = now?.local?.TEMPERATURE;
  card.innerHTML = `
    <div class="fc-head">
      <span class="sensor-icon">${FC_ICON}</span>
      <div class="fc-title">
        <h3>Lokale Vorhersage</h3>
        <p class="fc-sub">${escapeHtml(fcTerrain(dev))}</p>
      </div>
      <div class="fc-now">${nowT != null ? fmtValue(nowT, 1) + "<span class=\"unit\">°C</span>" : ""}</div>
    </div>
    <div class="range-tabs fc-tabs">${FC_RANGES.map(r =>
      `<button data-h="${r.h}" class="${r.h === hours ? "active" : ""}">${r.label}</button>`).join("")}</div>
    <div class="fc-days"></div>
    <div class="fc-chart"></div>
    <div class="fc-legend">
      <span><i class="lg-temp"></i>Temperatur lokal</span>
      <span><i class="dash"></i>DWD ohne Korrektur</span>
      <span><i class="lg-rain"></i>Regen</span>
      <span><i class="lg-wind"></i>Wind / Böen</span>
      <span><i class="lg-pres"></i>Luftdruck</span>
    </div>
    <details class="fc-details"><summary>${escapeHtml(fcQuality(f))}</summary>${fcStationTable(f)}</details>
    <p class="fc-source">Quelle: ${escapeHtml(f.attribution || "Deutscher Wetterdienst")}</p>`;

  card.querySelectorAll(".fc-tabs button").forEach(b => b.addEventListener("click", () => {
    fcRange.set(device.id, Number(b.dataset.h));
    drawForecastCard(card, device, f);
  }));
  const shown = fcWindow(f, hours);
  card.querySelector(".fc-days").innerHTML = fcDays(shown);
  fcPaint(card);
  fcMeteogram(card.querySelector(".fc-chart"), shown, dev);
}

/** Measured hours from FC_BACK before now, then the forecast for the chosen length. */
function fcWindow(f, hours) {
  const now = Date.now(), from = now - (FC_BACK[hours] || 0) * 3600000;
  const past = (f.measured || []).filter(m => m.time >= from && m.time <= now)
    .map(m => ({ time: m.time, local: m.values, measured: true }));
  const after = past.length ? past[past.length - 1].time : now - 3600000;
  return past.concat(f.hours.filter(h => h.time > after).slice(0, hours));
}

// whole numbers for axis labels: no "-0", no thousands separator (1012 hPa)
function fcInt(v) {
  return String(Math.round(v) || 0);
}

function fcSigned(v, digits) {
  return (v > 0 ? "+" : "") + fmtValue(v, digits);
}

function fcTerrain(dev) {
  const parts = [];
  if (dev.elevation != null) parts.push(`${fmtValue(dev.elevation, 0)} m ü. NN`);
  if (dev.position) parts.push(FC_POSITION[dev.position] || dev.position);
  if (dev.slope != null && dev.slope >= 1) {
    parts.push(`Neigung ${fmtValue(dev.slope, 0)}°${dev.aspect != null ? " nach " + compass(dev.aspect) : ""}`);
  }
  return parts.join(" · ");
}

function fcQuality(f) {
  const names = f.stations.map(s => s.station.name
    + (s.station.distance != null ? ` (${fmtValue(s.station.distance / 1000, 0)} km)` : "")).join(", ");
  const how = f.measuredHours >= 24
    ? `korrigiert mit ${f.measuredHours} h eigener Messwerte`
    : "nur auf die Gerätehöhe umgerechnet (noch zu wenig eigene Messwerte)";
  return `DWD-Stationen ${names} · ${how}`;
}

function fcScore(sc, unit) {
  if (!sc || sc.rmseCorrected == null) return "–";
  const corr = sc.kind === "factor" ? `×${fmtValue(sc.correction, 2)}` : `${fcSigned(sc.correction, 1)} ${unit}`;
  return `${corr} <span class="muted">±${fmtValue(sc.rmseRaw, 1)} → ±${fmtValue(sc.rmseCorrected, 1)}</span>`;
}

function fcStationTable(f) {
  let html = `<table class="fc-table"><thead><tr><th>Station</th><th>Temperatur</th><th>Wind</th><th>Anteil</th></tr></thead><tbody>`;
  for (const s of f.stations) {
    const st = s.station, sc = s.scores || {};
    const w = sc.TEMPERATURE ? Math.round(sc.TEMPERATURE.weight * 100) : 0;
    html += `<tr><td>${escapeHtml(st.name)} <span class="muted">${st.distance != null ? fmtValue(st.distance / 1000, 1) + " km · " : ""}${fmtValue(st.height, 0)} m</span></td>
      <td>${fcScore(sc.TEMPERATURE, "K")}</td><td>${fcScore(sc.WIND, "m/s")}</td><td>${w} %</td></tr>`;
  }
  return html + `</tbody></table><p class="hint">Korrektur gegenüber dem Gerät, Fehler vorher → nachher (RMSE).</p>`;
}

/* ------------------------------------------------------------ day strip */

function fcDayStats(hours) {
  const days = new Map();
  for (const h of hours) {
    const key = new Date(h.time - 1).toDateString();   // an hour ending at 0:00 belongs to the day before
    if (!days.has(key)) days.set(key, { t: h.time - 1, temps: [], rain: 0, gust: 0 });
    const d = days.get(key), L = h.local || {};
    if (L.TEMPERATURE != null) d.temps.push(L.TEMPERATURE);
    d.rain += L.RAIN || 0;
    d.gust = Math.max(d.gust, L.WIND_GUST || 0);
  }
  return [...days.values()].filter(d => d.temps.length)
    .map(d => ({ ...d, max: Math.max(...d.temps), min: Math.min(...d.temps) }));
}

function fcDays(hours) {
  return fcDayStats(hours).map(d => {
    const date = new Date(d.t);
    return `<div class="fc-day">
      <b>${escapeHtml(date.toLocaleDateString(LOCALE, { weekday: "short" }))}</b>
      <span class="muted">${escapeHtml(date.toLocaleDateString(LOCALE, { day: "numeric", month: "numeric" }))}</span>
      <span class="fc-minmax"><span data-c="${fcTempColor(d.max)}">${fcInt(d.max)}°</span>
        <span data-c="${fcTempColor(d.min)}">${fcInt(d.min)}°</span></span>
      <span class="fc-rain">${d.rain >= 0.1 ? fmtValue(d.rain, 1) + " mm" : "trocken"}</span>
      <span class="muted">Böen ${fcInt(d.gust)} m/s</span>
    </div>`;
  }).join("");
}

// The CSP forbids style attributes in markup; colours are set through the DOM instead
function fcPaint(root) {
  root.querySelectorAll("[data-c]").forEach(e => { e.style.color = e.dataset.c; });
}

// cold blue -> mild green -> warm orange -> hot red
function fcTempColor(t) {
  const stops = [[-10, [110, 160, 255]], [0, [120, 200, 255]], [10, [120, 210, 160]], [20, [255, 180, 90]], [30, [255, 90, 80]]];
  if (t <= stops[0][0]) return `rgb(${stops[0][1]})`;
  for (let i = 1; i < stops.length; i++) {
    if (t <= stops[i][0]) {
      const [a, ca] = stops[i - 1], [b, cb] = stops[i], k = (t - a) / (b - a);
      return `rgb(${ca.map((c, j) => Math.round(c + (cb[j] - c) * k)).join(",")})`;
    }
  }
  return `rgb(${stops[stops.length - 1][1]})`;
}

/* ------------------------------------------------------------ sun */

// Solar elevation in degrees (NOAA-style approximation, good to ~1°)
function fcSunElevation(t, lat, lon) {
  const rad = Math.PI / 180, n = (t - 946728000000) / 86400000;
  const L = (280.46 + 0.9856474 * n) % 360, g = ((357.528 + 0.9856003 * n) % 360) * rad;
  const lambda = (L + 1.915 * Math.sin(g) + 0.020 * Math.sin(2 * g)) * rad;
  const eps = (23.439 - 0.0000004 * n) * rad;
  const dec = Math.asin(Math.sin(eps) * Math.sin(lambda));
  const ra = Math.atan2(Math.cos(eps) * Math.sin(lambda), Math.cos(lambda)) / rad;
  const gmst = ((18.697374558 + 24.06570982441908 * n) % 24) * 15;
  const ha = (gmst + lon - ra) * rad;
  return Math.asin(Math.sin(lat * rad) * Math.sin(dec) + Math.cos(lat * rad) * Math.cos(dec) * Math.cos(ha)) / rad;
}

/* ------------------------------------------------------------ meteogram */

function fcNiceStep(span, target) {
  const raw = span / target, p = Math.pow(10, Math.floor(Math.log10(raw)));
  return [1, 2, 5, 10].map(m => m * p).find(s => s >= raw) || 10 * p;
}

function fcMeteogram(box, hours, dev) {
  if (hours.length < 2) { box.innerHTML = '<div class="chart-empty">Keine Vorhersagedaten</div>'; return; }
  const W = Math.max(300, Math.min(1400, box.clientWidth || 600));
  const narrow = W < 520;
  const L = 38, R = 10;
  const P = {                                  // panel tops and heights
    temp: { y: 22, h: narrow ? 120 : 150 },
    rain: { h: 56 },
    wind: { h: 70 },
    arrows: { h: 20 },
    pres: { h: 46 },
  };
  P.rain.y = P.temp.y + P.temp.h + 14;
  P.wind.y = P.rain.y + P.rain.h + 14;
  P.arrows.y = P.wind.y + P.wind.h + 2;
  P.pres.y = P.arrows.y + P.arrows.h + 12;
  const H = P.pres.y + P.pres.h + 20;

  const t0 = hours[0].time, t1 = hours[hours.length - 1].time;
  const x = t => L + (t - t0) / (t1 - t0) * (W - L - R);
  const val = (h, k, src = "local") => h[src] ? h[src][k] : undefined;
  const series = (k, src) => hours.filter(h => val(h, k, src) != null);
  const path = (pts, y) => pts.map((p, i) => (i ? "L" : "M") + x(p.t).toFixed(1) + " " + y(p.v).toFixed(1)).join(" ");
  const pts = (k, src = "local") => series(k, src).map(h => ({ t: h.time, v: val(h, k, src) }));
  let s = "";

  // night shading and day boundaries over the whole height
  if (dev.latApprox != null && dev.lonApprox != null) {
    const step = 600000;
    let start = null;
    for (let t = t0; t <= t1 + step; t += step) {
      const night = t <= t1 && fcSunElevation(t, dev.latApprox, dev.lonApprox) < -0.833;
      if (night && start === null) start = t;
      if (!night && start !== null) {
        s += `<rect x="${x(start).toFixed(1)}" y="${P.temp.y}" width="${(x(Math.min(t, t1)) - x(start)).toFixed(1)}" height="${H - 20 - P.temp.y}" fill="var(--fc-night)"/>`;
        start = null;
      }
    }
  }
  const hourMs = 3600000;
  const lastMeasured = hours.filter(h => h.measured).pop();
  if (lastMeasured) {
    const nx = x(Math.min(Math.max(Date.now(), t0), t1)).toFixed(1);
    s += `<rect x="${L}" y="${P.temp.y}" width="${(nx - L).toFixed(1)}" height="${H - 20 - P.temp.y}" fill="var(--fc-past)"/>`;
    s += `<line x1="${nx}" y1="${P.temp.y - 4}" x2="${nx}" y2="${H - 18}" stroke="var(--accent)" stroke-width="1.5"/>`;
    const ly = P.temp.y + P.temp.h - 5;
    s += `<text x="${(+nx + 4).toFixed(1)}" y="${ly}" font-size="11" font-weight="600" fill="var(--accent)">jetzt</text>`;
    s += `<text x="${(+nx - 4).toFixed(1)}" y="${ly}" text-anchor="end" font-size="11" fill="var(--text-muted)">gemessen</text>`;
  }
  const spanH = (t1 - t0) / hourMs;
  // 24 h view: a label and a faint line for every hour
  const hourly = spanH <= 30;
  const tickEvery = hourly ? 1 : spanH > 130 ? 24 : spanH > 60 ? 12 : 6;
  for (let t = Math.ceil(t0 / hourMs) * hourMs; t <= t1; t += hourMs) {
    const d = new Date(t);
    if (hourly && d.getHours() !== 0) {
      s += `<line x1="${x(t).toFixed(1)}" y1="${P.temp.y}" x2="${x(t).toFixed(1)}" y2="${H - 18}" stroke="var(--border)" stroke-width="1" opacity=".45"/>`;
    }
    if (d.getHours() === 0) {
      s += `<line x1="${x(t).toFixed(1)}" y1="4" x2="${x(t).toFixed(1)}" y2="${H - 18}" stroke="var(--border)" stroke-width="1"/>`;
    }
    if (d.getHours() === 12) {
      s += `<text x="${x(t).toFixed(1)}" y="14" text-anchor="middle" font-size="11" font-weight="600" fill="var(--text)">${escapeHtml(
        d.toLocaleDateString(LOCALE, narrow ? { weekday: "short" } : { weekday: "short", day: "numeric", month: "numeric" }))}</text>`;
    }
    if (tickEvery < 24 && d.getHours() % tickEvery === 0) {
      const label = hourly ? String(d.getHours()) : d.getHours() + ":00";
      s += `<text x="${x(t).toFixed(1)}" y="${H - 5}" text-anchor="middle" font-size="${hourly && narrow ? 10 : 11}" fill="var(--text-muted)">${label}</text>`;
    }
  }

  // temperature
  const tl = pts("TEMPERATURE"), td = pts("TEMPERATURE", "dwd");
  const allT = tl.concat(td).map(p => p.v);
  if (allT.length) {
    let lo = Math.min(...allT), hi = Math.max(...allT);
    const st = fcNiceStep(Math.max(hi - lo, 2), narrow ? 4 : 6);
    lo = Math.floor(lo / st) * st; hi = Math.ceil(hi / st) * st;
    if (hi === lo) hi = lo + st;
    const y = v => P.temp.y + (1 - (v - lo) / (hi - lo)) * P.temp.h;
    for (let v = lo; v <= hi + 1e-9; v += st) {
      s += `<line x1="${L}" x2="${W - R}" y1="${y(v).toFixed(1)}" y2="${y(v).toFixed(1)}" stroke-width="1" ${v === 0 ? 'stroke="#78c8ff" stroke-dasharray="4 3"' : 'stroke="var(--border)"'}/>`;
      s += `<text x="${L - 5}" y="${(y(v) + 4).toFixed(1)}" text-anchor="end" font-size="11" fill="var(--text-muted)">${fcInt(v)}°</text>`;
    }
    const gid = "fcT" + Math.random().toString(36).slice(2, 8);
    const stops = [0, .25, .5, .75, 1].map(k => {
      const v = hi - k * (hi - lo);
      return `<stop offset="${k * 100}%" stop-color="${fcTempColor(v)}"/>`;
    }).join("");
    s += `<defs><linearGradient id="${gid}" gradientUnits="userSpaceOnUse" x1="0" y1="${P.temp.y}" x2="0" y2="${P.temp.y + P.temp.h}">${stops}</linearGradient>
      <linearGradient id="${gid}a" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stop-color="${FC_COLORS.temp}" stop-opacity=".22"/><stop offset="100%" stop-color="${FC_COLORS.temp}" stop-opacity="0"/></linearGradient></defs>`;
    if (tl.length > 1) {
      s += `<path d="${path(tl, y)} L ${x(tl[tl.length - 1].t).toFixed(1)} ${P.temp.y + P.temp.h} L ${x(tl[0].t).toFixed(1)} ${P.temp.y + P.temp.h} Z" fill="url(#${gid}a)"/>`;
    }
    if (td.length > 1) s += `<path d="${path(td, y)}" fill="none" stroke="var(--text-muted)" stroke-width="1.3" stroke-dasharray="4 3"/>`;
    if (tl.length > 1) s += `<path d="${path(tl, y)}" fill="none" stroke="url(#${gid})" stroke-width="2.6" stroke-linejoin="round" stroke-linecap="round"/>`;
    // measured part drawn over it in plain white, joined to the first forecast hour
    const nPast = hours.filter(h => h.measured && val(h, "TEMPERATURE") != null).length;
    if (nPast) s += `<path d="${path(tl.slice(0, nPast + 1), y)}" fill="none" stroke="var(--text)" stroke-width="2.6" stroke-linejoin="round" stroke-linecap="round"/>`;
    // daily extremes
    const byDay = new Map();
    for (const p of tl) {
      const k = new Date(p.t - 1).toDateString();
      const d = byDay.get(k) || { max: p, min: p };
      if (p.v > d.max.v) d.max = p;
      if (p.v < d.min.v) d.min = p;
      byDay.set(k, d);
    }
    if (hourly) {
      // the value of every hour (every second one on phones) instead of the daily extremes
      const every = narrow ? 2 : 1;
      tl.forEach((p, i) => {
        if (i % every) return;
        s += `<text x="${x(p.t).toFixed(1)}" y="${(y(p.v) - 7).toFixed(1)}" text-anchor="middle" font-size="${narrow ? 10 : 11}" font-weight="600" fill="${fcTempColor(p.v)}">${fcInt(p.v)}°</text>`;
      });
    } else if (!narrow || byDay.size <= 3) {
      for (const d of byDay.values()) {
        s += `<text x="${x(d.max.t).toFixed(1)}" y="${(y(d.max.v) - 6).toFixed(1)}" text-anchor="middle" font-size="11" font-weight="600" fill="${fcTempColor(d.max.v)}">${fcInt(d.max.v)}°</text>`;
        s += `<text x="${x(d.min.t).toFixed(1)}" y="${(y(d.min.v) + 13).toFixed(1)}" text-anchor="middle" font-size="11" font-weight="600" fill="${fcTempColor(d.min.v)}">${fcInt(d.min.v)}°</text>`;
      }
    }
  }

  // rain bars: each value is the hour ending at its time, clipped to the plot
  const rain = pts("RAIN");
  const rPeak = Math.max(0, ...rain.map(p => p.v));
  const rMax = Math.max(1, Math.ceil(rPeak * (hourly && !narrow ? 1.3 : 1) * 2) / 2);   // room for the value labels
  const ry = v => P.rain.y + P.rain.h - v / rMax * P.rain.h;
  const step = x(t0 + hourMs) - x(t0);
  const gap = Math.min(3, step * 0.2);
  s += `<line x1="${L}" x2="${W - R}" y1="${P.rain.y + P.rain.h}" y2="${P.rain.y + P.rain.h}" stroke="var(--border)"/>`;
  s += `<text x="${L - 5}" y="${P.rain.y + 9}" text-anchor="end" font-size="11" fill="var(--text-muted)">${fmtValue(rMax, 1)}</text>`;
  s += `<text x="${L - 5}" y="${P.rain.y + P.rain.h}" text-anchor="end" font-size="11" fill="var(--text-muted)">mm</text>`;
  for (const p of rain) {
    if (p.v < 0.05) continue;
    const xa = Math.max(L, x(p.t) - step + gap / 2), xb = Math.min(W - R, x(p.t) - gap / 2);
    if (xb - xa < 0.5) continue;
    s += `<rect x="${xa.toFixed(1)}" y="${ry(p.v).toFixed(1)}" width="${(xb - xa).toFixed(1)}" height="${(P.rain.y + P.rain.h - ry(p.v)).toFixed(1)}" rx="1" fill="${FC_COLORS.rain}" opacity=".85"/>`;
    if (hourly && !narrow) {
      s += `<text x="${((xa + xb) / 2).toFixed(1)}" y="${(ry(p.v) - 3).toFixed(1)}" text-anchor="middle" font-size="10" fill="${FC_COLORS.rain}">${fmtValue(p.v, 1)}</text>`;
    }
  }

  // wind and gusts
  const wind = pts("WIND"), gust = pts("WIND_GUST");
  const wMax = Math.max(5, ...wind.map(p => p.v), ...gust.map(p => p.v));
  const wst = fcNiceStep(wMax, 2);
  const wTop = Math.ceil(wMax / wst) * wst;
  const wy = v => P.wind.y + P.wind.h - v / wTop * P.wind.h;
  for (let v = 0; v <= wTop + 1e-9; v += wst) {
    s += `<line x1="${L}" x2="${W - R}" y1="${wy(v).toFixed(1)}" y2="${wy(v).toFixed(1)}" stroke="var(--border)"/>`;
    s += `<text x="${L - 5}" y="${(wy(v) + 4).toFixed(1)}" text-anchor="end" font-size="11" fill="var(--text-muted)">${fcInt(v)}</text>`;
  }
  if (gust.length > 1) {
    s += `<path d="${path(gust, wy)} L ${x(gust[gust.length - 1].t).toFixed(1)} ${wy(0)} L ${x(gust[0].t).toFixed(1)} ${wy(0)} Z" fill="${FC_COLORS.gust}" opacity=".16"/>`;
    s += `<path d="${path(gust, wy)}" fill="none" stroke="${FC_COLORS.gust}" stroke-width="1" opacity=".6"/>`;
  }
  if (wind.length > 1) s += `<path d="${path(wind, wy)}" fill="none" stroke="${FC_COLORS.wind}" stroke-width="2.2" stroke-linejoin="round"/>`;
  s += `<text x="${W - R}" y="${P.wind.y + 10}" text-anchor="end" font-size="11" fill="var(--text-muted)">m/s</text>`;

  // direction arrows (pointing where the wind blows to)
  const arrowEvery = Math.max(1, Math.round(hours.length / (W / 34)));
  hours.forEach((h, i) => {
    const dir = val(h, "WIND_DIRECTION"), sp = val(h, "WIND");
    if (dir == null || i % arrowEvery !== 0) return;
    const cx = x(h.time), cy = P.arrows.y + P.arrows.h / 2;
    const op = sp == null ? .6 : Math.min(1, .45 + sp / 10);
    s += `<g transform="translate(${cx.toFixed(1)} ${cy}) rotate(${(dir + 180) % 360})" opacity="${op.toFixed(2)}">
      <path d="M0 -7 L4 4 L0 1.5 L-4 4 Z" fill="var(--text)"/></g>`;
  });

  // pressure
  const pres = pts("PRESSURE");
  if (pres.length > 1) {
    let lo = Math.min(...pres.map(p => p.v)), hi = Math.max(...pres.map(p => p.v));
    if (hi - lo < 4) { const m = (hi + lo) / 2; lo = m - 2; hi = m + 2; }
    const py = v => P.pres.y + (1 - (v - lo) / (hi - lo)) * P.pres.h;
    s += `<line x1="${L}" x2="${W - R}" y1="${P.pres.y + P.pres.h}" y2="${P.pres.y + P.pres.h}" stroke="var(--border)"/>`;
    s += `<text x="${L - 5}" y="${P.pres.y + 9}" text-anchor="end" font-size="11" fill="var(--text-muted)">${fcInt(hi)}</text>`;
    s += `<text x="${L - 5}" y="${P.pres.y + P.pres.h}" text-anchor="end" font-size="11" fill="var(--text-muted)">${fcInt(lo)}</text>`;
    s += `<path d="${path(pres, py)}" fill="none" stroke="${FC_COLORS.pressure}" stroke-width="1.8"/>`;
    s += `<text x="${W - R}" y="${P.pres.y + 10}" text-anchor="end" font-size="11" fill="var(--text-muted)">hPa</text>`;
  }

  box.innerHTML = `<svg viewBox="0 0 ${W} ${H}" width="${W}" height="${H}" role="img" aria-label="Vorhersage-Diagramm">${s}
    <line class="fc-guide" x1="0" x2="0" y1="${P.temp.y}" y2="${H - 18}"/></svg>
    <div class="chart-tip fc-tip hidden"></div>`;
  fcHover(box, hours, x, W);
}

function fcHover(box, hours, x, W) {
  const svg = box.querySelector("svg"), guide = svg.querySelector(".fc-guide"), tip = box.querySelector(".fc-tip");
  const xs = hours.map(h => x(h.time));
  svg.style.touchAction = "pan-y";
  const hide = () => { guide.classList.remove("visible"); tip.classList.add("hidden"); };
  const show = ev => {
    const r = svg.getBoundingClientRect();
    const vx = (ev.clientX - r.left) / r.width * W;
    let i = 0;
    for (let k = 1; k < xs.length; k++) if (Math.abs(xs[k] - vx) < Math.abs(xs[i] - vx)) i = k;
    const h = hours[i], L = h.local || {}, D = h.dwd || {};
    guide.setAttribute("x1", xs[i]);
    guide.setAttribute("x2", xs[i]);
    guide.classList.add("visible");
    const d = new Date(h.time);
    tip.innerHTML = `<b>${escapeHtml(d.toLocaleString(LOCALE, { weekday: "short", hour: "2-digit", minute: "2-digit" }))}</b>
      ${h.measured ? '<span class="muted">gemessen</span>' : ""}<br>
      ${fmtValue(L.TEMPERATURE, 1)} °C ${h.measured ? "" : `<span class="muted">(DWD ${fmtValue(D.TEMPERATURE, 1)})</span>`}<br>
      Regen ${fmtValue(L.RAIN ?? 0, 1)} mm<br>
      Wind ${fmtValue(L.WIND, 1)} m/s ${compass(L.WIND_DIRECTION)} · Böen ${fmtValue(L.WIND_GUST, 1)}<br>
      ${L.PRESSURE != null ? fmtValue(L.PRESSURE, 1) + " hPa" : ""}`;
    tip.classList.remove("hidden");
    const c = box.getBoundingClientRect();
    const px = r.left - c.left + xs[i] / W * r.width;
    const tw = tip.offsetWidth;
    const left = px + 12 + tw > c.width ? px - 12 - tw : px + 12;
    tip.style.left = Math.max(0, left) + "px";
    tip.style.top = "28px";
  };
  svg.addEventListener("pointermove", show);
  svg.addEventListener("pointerdown", show);
  svg.addEventListener("pointerleave", hide);
  svg.addEventListener("pointercancel", hide);
}

let fcResizeTimer = null;
window.addEventListener("resize", () => {
  clearTimeout(fcResizeTimer);
  fcResizeTimer = setTimeout(() => {
    document.querySelectorAll(".forecast-card").forEach(card => {
      const id = Number(card.dataset.device), hit = fcCache.get(id);
      if (hit) drawForecastCard(card, { id }, hit.data);
    });
  }, 200);
});
