"use strict";

/* ------------------------------------------------------------- settings */

const settings = {
  serverUrl: localStorage.getItem("settings.serverUrl") || "",
  refreshSec: parseInt(localStorage.getItem("settings.refreshSec") || "30", 10),
};

const TOKEN_KEY = "auth.token";

function apiUrl(path) {
  return (settings.serverUrl.replace(/\/+$/, "")) + path;
}

function authHeaders() {
  const headers = { Accept: "application/json" };
  const token = localStorage.getItem(TOKEN_KEY);
  if (token) headers.Authorization = "Bearer " + token;
  return headers;
}

class AuthRequired extends Error {
  constructor(configured) {
    super("unauthorized");
    this.isAuth = true;
    this.configured = configured;
  }
}

async function api(path, options = {}) {
  const headers = authHeaders();
  if (options.body) headers["Content-Type"] = "application/json";
  const res = await fetch(apiUrl(path), {
    method: options.method || "GET",
    headers,
    body: options.body,
  });
  if (res.status === 401) {
    let configured = true;
    try { configured = (await res.json()).authConfigured !== false; } catch (_) { /* ignore */ }
    showLogin(configured);
    throw new AuthRequired(configured);
  }
  if (!res.ok) {
    let msg = "HTTP " + res.status;
    try { msg = (await res.json()).error || msg; } catch (_) { /* ignore */ }
    throw new Error(msg);
  }
  if (res.status === 204) return null;
  return res.json();
}

/* ---------------------------------------------------------------- icons */

const SENSOR_ICONS = {
  TEMPERATURE: '<svg viewBox="0 0 24 24"><path d="M15 14.55V5a3 3 0 0 0-6 0v9.55a5 5 0 1 0 6 0zM11 18a3 3 0 1 1 0-6 3 3 0 0 1 0 6z" fill="currentColor"/></svg>',
  PRESSURE:    '<svg viewBox="0 0 24 24"><path d="M12 2a10 10 0 1 0 10 10A10 10 0 0 0 12 2zm0 18a8 8 0 1 1 8-8 8 8 0 0 1-8 8zm.5-13.5V14l4.5 2.6-.8 1.4L11 15V6.5z" fill="currentColor"/></svg>',
  HUMIDITY:    '<svg viewBox="0 0 24 24"><path d="M12 2.7S5 10.1 5 14.6a7 7 0 0 0 14 0C19 10.1 12 2.7 12 2.7z" fill="currentColor"/></svg>',
  WIND:        '<svg viewBox="0 0 24 24"><path d="M3 8h10.2a3 3 0 1 0-2.8-4H3zm0 8h13.2a3 3 0 1 1-2.8 4H3zm0-4h7.2A3 3 0 1 1 7.4 16H3z" fill="currentColor"/></svg>',
  WIND_GUST:   '<svg viewBox="0 0 24 24"><path d="M3 8h10.2a3 3 0 1 0-2.8-4H3zm0 8h13.2a3 3 0 1 1-2.8 4H3z" fill="currentColor"/><path d="M19 3l-2 5h3l-3 6" stroke="currentColor" stroke-width="1.6" fill="none" stroke-linecap="round" stroke-linejoin="round"/></svg>',
  WIND_DIRECTION: '<svg viewBox="0 0 24 24"><path d="M12 2 6.5 20 12 16.5 17.5 20z" fill="currentColor"/></svg>',
  RAIN:        '<svg viewBox="0 0 24 24"><path d="M17.5 11a4.5 4.5 0 0 0-8.6-1.7A3.5 3.5 0 0 0 6 16h11a3 3 0 0 0 .5-5zM8 18l-1 3m4-3-1 3m4-3-1 3" stroke="currentColor" stroke-width="1.6" fill="none" stroke-linecap="round"/></svg>',
  ALTITUDE:    '<svg viewBox="0 0 24 24"><path d="M14 6 8.5 15H12l-2 5 7.5-10H14z" fill="currentColor"/><path d="M3 19h18" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/></svg>',
  VOLTAGE:     '<svg viewBox="0 0 24 24"><path d="M13 2 4 14h6l-1 8 9-12h-6z" fill="currentColor"/></svg>',
  BATTERY_LOW: '<svg viewBox="0 0 24 24"><rect x="3" y="7" width="16" height="10" rx="2" stroke="currentColor" stroke-width="1.6" fill="none"/><path d="M21 10v4" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/><rect x="5" y="9" width="4" height="6" fill="currentColor"/></svg>',
  CUSTOM:      '<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="8" fill="currentColor"/></svg>',
};

function sensorIcon(type) {
  return SENSOR_ICONS[type] || SENSOR_ICONS.CUSTOM;
}

// BATTERY_LOW is a flag (1 = low), shown as text instead of a number
function batteryText(v) {
  return v == null ? "–" : Number(v) >= 0.5 ? "schwach" : "ok";
}

const BATTERY_OK_ICON = '<svg viewBox="0 0 24 24"><rect x="3" y="7" width="16" height="10" rx="2" stroke="currentColor" stroke-width="1.6" fill="none"/><path d="M21 10v4" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/><rect x="5" y="9" width="12" height="6" fill="currentColor"/></svg>';

// Battery flag of a device's radio sender, shown in the device card instead of as a sensor
function batteryTag(m) {
  if (!m || m.value == null) return "";
  const low = Number(m.value) >= 0.5;
  const title = `Batterie des Funksenders ${low ? "schwach" : "ok"} · gemeldet ${fmtAge(m.timestamp)}`;
  return `<span class="battery-tag ${low ? "low" : "ok"}" title="${escapeHtml(title)}">`
    + `${low ? SENSOR_ICONS.BATTERY_LOW : BATTERY_OK_ICON}${low ? "Batterie schwach" : "Batterie ok"}</span>`;
}

function sensorLabel(type) {
  const labels = {
    TEMPERATURE: "Temperatur", PRESSURE: "Luftdruck", HUMIDITY: "Luftfeuchte",
    WIND: "Wind", WIND_GUST: "Böen", WIND_DIRECTION: "Windrichtung", RAIN: "Regen", ALTITUDE: "Höhe", VOLTAGE: "Spannung", BATTERY_LOW: "Batterie", CUSTOM: "Sensor",
  };
  return labels[type] || type || "Sensor";
}

/* -------------------------------------------------------------- helpers */

const COMPASS = ["N", "NO", "O", "SO", "S", "SW", "W", "NW"];

function compass(deg) {
  const n = Number(deg);
  if (deg === null || deg === undefined || Number.isNaN(n)) return "";
  return COMPASS[Math.round((((n % 360) + 360) % 360) / 45) % 8];
}

// Mean of angles: averaging 350 and 10 must give 0, not 180
function circularMean(points) {
  if (!points || points.length === 0) return null;
  let x = 0, y = 0;
  for (const p of points) {
    const r = Number(p.v) * Math.PI / 180;
    x += Math.cos(r);
    y += Math.sin(r);
  }
  return ((Math.atan2(y, x) * 180 / Math.PI) + 360) % 360;
}

function fmtValue(v, digits) {
  if (v === null || v === undefined) return "–";
  const n = typeof v === "number" ? v : parseFloat(v);
  if (Number.isNaN(n)) return String(v);
  const d = digits !== undefined ? digits : (Math.abs(n) >= 100 ? 1 : Math.abs(n) >= 10 ? 1 : 2);
  return n.toLocaleString(undefined, { maximumFractionDigits: d, minimumFractionDigits: 0 });
}

function fmtTime(ms, withDate) {
  if (!ms) return "–";
  const d = new Date(ms);
  const opts = { hour: "2-digit", minute: "2-digit" };
  if (withDate) { opts.day = "2-digit"; opts.month = "2-digit"; }
  return d.toLocaleString(undefined, opts);
}

function ageMs(ms) {
  return ms ? Date.now() - ms : null;
}

function fmtAge(ms) {
  const a = ageMs(ms);
  if (a === null) return "–";
  if (a < 60_000) return "gerade eben";
  if (a < 3_600_000) return "vor " + Math.floor(a / 60_000) + " min";
  if (a < 86_400_000) return "vor " + Math.floor(a / 3_600_000) + " h";
  return "vor " + Math.floor(a / 86_400_000) + " T";
}

function el(tag, cls, html) {
  const e = document.createElement(tag);
  if (cls) e.className = cls;
  if (html !== undefined) e.innerHTML = html;
  return e;
}

function escapeHtml(s) {
  return String(s ?? "").replace(/[&<>"']/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
}

let toastTimer = null;
function toast(msg, isErr) {
  const t = document.getElementById("toast");
  t.textContent = msg;
  t.classList.toggle("err", !!isErr);
  t.classList.remove("hidden");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => t.classList.add("hidden"), 3500);
}

/* ---------------------------------------------------------- SVG charts */

function niceDomain(min, max) {
  if (!Number.isFinite(min) || !Number.isFinite(max)) return [0, 1];
  if (min === max) {
    const pad = Math.abs(min) * 0.05 || 1;
    return [min - pad, max + pad];
  }
  const pad = (max - min) * 0.08;
  return [min - pad, max + pad];
}

// Scales shared by chart rendering and hover lookup (viewBox units)
function chartGeo(points, box) {
  const vals = points.map(p => Number(p.v));
  const [lo, hi] = niceDomain(Math.min(...vals), Math.max(...vals));
  const t0 = points[0].t, t1 = points[points.length - 1].t;
  const span = Math.max(t1 - t0, 1);
  const x = t => box.L + ((t - t0) / span) * (box.W - box.L - box.R);
  const y = v => box.T + (1 - (v - lo) / (hi - lo)) * (box.H - box.T - box.B);
  return { ...box, lo, hi, t0, t1, x, y };
}

const SPARK_BOX = { W: 120, H: 34, L: 3, R: 3, T: 3, B: 3 };
const CHART_BOX = { W: 600, H: 240, L: 44, R: 12, T: 14, B: 26 };  // W/H follow the box size

function sparkline(points, g) {
  const d = points.map((p, i) => (i ? "L" : "M") + g.x(p.t).toFixed(1) + " " + g.y(Number(p.v)).toFixed(1)).join(" ");
  return `<svg class="sensor-spark" viewBox="0 0 ${g.W} ${g.H}" preserveAspectRatio="none" aria-hidden="true">
    <path d="${d}" fill="none" stroke="var(--accent)" stroke-width="1.6" vector-effect="non-scaling-stroke" stroke-linejoin="round"/>
  </svg>`;
}

function renderSparkline(slot, points, unit) {
  if (!points || points.length < 2) { slot.innerHTML = ""; return; }
  const g = chartGeo(points, SPARK_BOX);
  slot.innerHTML = sparkline(points, g);
  // Cards open the detail view on tap, so touch keeps that and only the mouse hovers
  attachChartHover(slot, points, g, unit, { mouseOnly: true });
}

// Drawn at the box's real width so labels keep their size on phones
function renderBigChart(box, points, unit) {
  lastChart = { box, points, unit };
  if (!points || points.length === 0) { box.innerHTML = bigChart(points, unit); return; }
  const width = Math.max(280, Math.min(900, box.clientWidth - 16));
  const g = chartGeo(points, { ...CHART_BOX, W: width, H: width < 480 ? 220 : 240 });
  box.innerHTML = bigChart(points, unit, g);
  attachChartHover(box, points, g, unit, { mouseOnly: false });
}

let lastChart = null;
let resizeTimer = null;
window.addEventListener("resize", () => {
  clearTimeout(resizeTimer);
  resizeTimer = setTimeout(() => {
    if (lastChart && !$("view-detail").classList.contains("hidden")) {
      renderBigChart(lastChart.box, lastChart.points, lastChart.unit);
    }
  }, 150);
});

// Shows the nearest data point (guide line, dot, value + time) under mouse or finger
function attachChartHover(container, points, g, unit, { mouseOnly }) {
  const svg = container.querySelector("svg");
  if (!svg) return;
  const guide = document.createElementNS("http://www.w3.org/2000/svg", "line");
  guide.setAttribute("class", "chart-guide");
  guide.setAttribute("y1", g.T);
  guide.setAttribute("y2", g.H - g.B);
  guide.setAttribute("vector-effect", "non-scaling-stroke");
  svg.appendChild(guide);
  const dot = el("div", "chart-dot hidden");
  const tip = el("div", "chart-tip hidden");
  container.append(dot, tip);
  if (!mouseOnly) svg.style.touchAction = "pan-y";

  const xs = points.map(p => g.x(p.t));
  const hide = () => {
    guide.classList.remove("visible");
    dot.classList.add("hidden");
    tip.classList.add("hidden");
  };
  const show = ev => {
    if (mouseOnly && ev.pointerType !== "mouse") return;
    const r = svg.getBoundingClientRect();
    const vx = ((ev.clientX - r.left) / r.width) * g.W;
    let a = 0, b = xs.length - 1;
    while (b - a > 1) { const m = (a + b) >> 1; if (xs[m] < vx) a = m; else b = m; }
    const i = Math.abs(xs[a] - vx) <= Math.abs(xs[b] - vx) ? a : b;
    const p = points[i];

    guide.setAttribute("x1", xs[i]);
    guide.setAttribute("x2", xs[i]);
    guide.classList.add("visible");

    const c = container.getBoundingClientRect();
    const px = r.left - c.left + (xs[i] / g.W) * r.width;
    const py = r.top - c.top + (g.y(Number(p.v)) / g.H) * r.height;
    dot.style.left = px + "px";
    dot.style.top = py + "px";
    dot.classList.remove("hidden");

    tip.textContent = `${fmtValue(Number(p.v))}${unit ? " " + unit : ""} · ${fmtTime(p.t, true)}`;
    tip.classList.remove("hidden");
    const tw = tip.offsetWidth, th = tip.offsetHeight;
    tip.style.left = Math.min(Math.max(px - tw / 2, 0), c.width - tw) + "px";
    tip.style.top = (py - th - 10 >= 0 ? py - th - 10 : py + 10) + "px";
  };
  svg.addEventListener("pointermove", show);
  svg.addEventListener("pointerdown", show);
  svg.addEventListener("pointerleave", hide);
  svg.addEventListener("pointercancel", hide);
}

function bigChart(points, unit, g) {
  if (!points || points.length === 0) {
    return '<div class="chart-empty">Keine Daten im gewählten Zeitraum</div>';
  }
  const { W, H, L, R, B, lo, hi, t0, t1, x, y } = g;

  const line = points.map((p, i) => (i ? "L" : "M") + x(p.t).toFixed(1) + " " + y(Number(p.v)).toFixed(1)).join(" ");
  const area = line + ` L ${x(t1).toFixed(1)} ${H - B} L ${x(t0).toFixed(1)} ${H - B} Z`;

  let grid = "";
  for (let i = 0; i <= 3; i++) {
    const gv = lo + (hi - lo) * (i / 3);
    const gy = y(gv);
    grid += `<line x1="${L}" y1="${gy.toFixed(1)}" x2="${W - R}" y2="${gy.toFixed(1)}" stroke="var(--border)" stroke-width="1"/>`;
    grid += `<text x="${L - 6}" y="${(gy + 4).toFixed(1)}" text-anchor="end" font-size="11" fill="var(--text-muted)">${fmtValue(gv)}</text>`;
  }

  const last = points[points.length - 1];
  const unitAttr = unit ? ` ${unit}` : "";
  return `<svg viewBox="0 0 ${W} ${H}" role="img" aria-label="Verlauf${unitAttr}">
    <defs>
      <linearGradient id="areaFill" x1="0" y1="0" x2="0" y2="1">
        <stop offset="0%" stop-color="var(--accent)" stop-opacity=".28"/>
        <stop offset="100%" stop-color="var(--accent)" stop-opacity="0"/>
      </linearGradient>
    </defs>
    ${grid}
    <path d="${area}" fill="url(#areaFill)"/>
    <path d="${line}" fill="none" stroke="var(--accent)" stroke-width="2" stroke-linejoin="round" stroke-linecap="round"/>
    <circle cx="${x(last.t).toFixed(1)}" cy="${y(Number(last.v)).toFixed(1)}" r="4" fill="var(--accent)"/>
    <text x="${L}" y="${H - 6}" font-size="11" fill="var(--text-muted)">${fmtTime(t0, t1 - t0 > 86400000)}</text>
    <text x="${W - R}" y="${H - 6}" text-anchor="end" font-size="11" fill="var(--text-muted)">${fmtTime(t1, true)}</text>
  </svg>`;
}

/* ------------------------------------------------------------ app state */

const state = {
  sensors: [],
  rangeMs: 86400000,
  refreshTimer: null,
  currentSensorId: null,
  loggedIn: false,
  adminOpen: false,
  me: null,
};

function isAdmin() {
  return state.me?.role === "ADMIN";
}

const $ = id => document.getElementById(id);

/* ------------------------------------------------------------ auth flow */

/** Picks up the one-time token from the OAuth redirect fragment and
 *  immediately removes it from the URL/history. */
function consumeAuthFragment() {
  const hash = location.hash || "";
  if (hash.startsWith("#token=")) {
    const token = hash.substring("#token=".length).split("&")[0];
    if (token) localStorage.setItem(TOKEN_KEY, token);
    history.replaceState(null, "", location.pathname + location.search);
    return "ok";
  }
  if (hash === "#auth-error") {
    history.replaceState(null, "", location.pathname + location.search);
    return "error";
  }
  return null;
}

function showLogin(configured) {
  state.loggedIn = false;
  clearInterval(state.refreshTimer);
  $("login-screen").classList.remove("hidden");
  $("login-error").classList.add("hidden");
  $("login-config-hint").classList.toggle("hidden", configured !== false);
  $("user-chip").classList.add("hidden");
  $("btn-logout").classList.add("hidden");
  document.querySelector("main").classList.add("faded");
}

function showApp(me) {
  state.loggedIn = true;
  $("login-screen").classList.add("hidden");
  document.querySelector("main").classList.remove("faded");
  state.me = me;
  document.body.classList.toggle("is-admin", isAdmin());
  if (me) {
    $("user-chip").classList.remove("hidden");
    $("btn-logout").classList.remove("hidden");
    $("user-name").textContent = me.name || me.email || "";
    $("user-name").dataset.initial = (me.name || me.email || "?").trim().charAt(0).toUpperCase();
    const pic = $("user-pic");
    if (me.picture && /^https:\/\//.test(me.picture)) {
      pic.src = me.picture;
      pic.classList.remove("hidden");
    } else {
      pic.classList.add("hidden");
    }
  }
}

$("btn-login").addEventListener("click", () => {
  // full-page navigation to the server so the callback lands on our origin
  location.href = apiUrl("/auth/login");
});

$("btn-logout").addEventListener("click", async () => {
  try {
    await fetch(apiUrl("/auth/logout"), { method: "POST", headers: authHeaders() });
  } catch (_) { /* best effort */ }
  localStorage.removeItem(TOKEN_KEY);
  location.reload();
});

/* ------------------------------------------------------------ dashboard */

async function loadDashboard() {
  const [devices, sensors, latest] = await Promise.all([
    api("/api/devices"),
    api("/api/sensors"),
    api("/api/measurements/latest"),
  ]);
  state.sensors = sensors;
  const byId = new Map(latest.map(m => [m.sensorId, m]));
  const battery = new Map(sensors.filter(s => s.sensorType === "BATTERY_LOW")
    .map(s => [s.deviceId, byId.get(s.id)]));
  const shown = sensors.filter(s => s.sensorType !== "BATTERY_LOW");
  renderDevices(devices, battery);
  renderSensors(shown, latest);
  const pending = state.me && !state.me.approved && devices.length === 0;
  $("pending-hint").classList.toggle("hidden", !pending);
  $("empty-hint").classList.toggle("hidden", pending || shown.length > 0);
  $("devices-head").classList.toggle("hidden", pending);
  $("sensors-title").classList.toggle("hidden", shown.length === 0);
  const latestTs = latest.map(m => m.timestamp).filter(Boolean).sort((a, b) => b - a)[0];
  const line = $("status-line");
  line.className = "status-line ok";
  line.textContent = latestTs
    ? `Letzter Wert ${fmtAge(latestTs)}`
    : `${sensors.length} Sensor${sensors.length === 1 ? "" : "en"} · keine eigenen Daten`;

  await Promise.all(shown.map(async s => {
    try {
      const data = await api(`/api/measurements?sensorId=${s.id}&window=86400000&limit=500`);
      const slot = document.querySelector(`.sensor-card[data-id="${s.id}"] .sensor-spark-slot`);
      if (slot) renderSparkline(slot, data.points, s.unit || "");
      // Rain arrives per report interval: the card shows the 24 h total instead
      if (s.sensorType === "RAIN") {
        const card = document.querySelector(`.sensor-card[data-id="${s.id}"]`);
        card.querySelector(".sensor-value").innerHTML =
          `${fmtValue(data.stats?.sum ?? 0)}<span class="unit">${escapeHtml(s.unit || "")} / 24 h</span>`;
      }
    } catch (_) { /* sparkline is optional */ }
  }));
}

const PENCIL_ICON = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 20h9"/><path d="M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4Z"/></svg>';

const CLOUD_ICON = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M17.5 19a4.5 4.5 0 1 0-1.4-8.78A6 6 0 0 0 4.3 12.6 3.5 3.5 0 0 0 6.5 19Z"/></svg>';

function renderDevices(devices, battery) {
  const root = $("devices");
  root.innerHTML = "";
  for (const d of devices) {
    const bat = battery.get(d.id);
    const count = (d.sensorCount || 0) - (battery.has(d.id) ? 1 : 0);
    const card = el("div", "device-card" + (bat && Number(bat.value) >= 0.5 ? " battery-low" : ""));
    card.innerHTML = `
      <span class="device-dot ${d.online ? "on" : ""}"></span>
      <div>
        <h3>${escapeHtml(d.name || "–")}</h3>
        <p>${escapeHtml(d.deviceType || "SENSOR")} · ${count} Sensor${count === 1 ? "" : "en"}${d.firmware ? " · Firmware " + escapeHtml(d.firmware) : ""}</p>
        ${batteryTag(bat)}
      </div>
      <div class="device-meta">${d.lastSeen ? fmtAge(d.lastSeen) : ""}</div>
      ${d.hasLocation ? `<button class="icon-btn device-forecast" aria-label="Lokale Vorhersage" title="Lokale Vorhersage">${CLOUD_ICON}</button>` : ""}
      <button class="icon-btn device-edit admin-only" aria-label="Bearbeiten">${PENCIL_ICON}</button>`;
    card.querySelector(".device-edit").addEventListener("click", e => {
      e.stopPropagation();
      openRename(d);
    });
    card.querySelector(".device-forecast")?.addEventListener("click", e => {
      e.stopPropagation();
      openForecast(d);
    });
    root.appendChild(card);
  }
}

function renderSensors(sensors, latest) {
  const byId = new Map(latest.map(m => [m.sensorId, m]));
  const grid = $("sensor-grid");
  grid.innerHTML = "";
  for (const s of sensors) {
    const m = byId.get(s.id) || {};
    const card = el("button", "sensor-card");
    card.dataset.id = s.id;
    card.innerHTML = `
      <div class="sensor-head">
        <span class="sensor-icon">${sensorIcon(s.sensorType)}</span>
        <span class="sensor-name" title="${escapeHtml(s.deviceName)}">${escapeHtml(s.deviceName)} · ${escapeHtml(sensorLabel(s.sensorType))}</span>
      </div>
      <div class="sensor-value">${s.sensorType === "BATTERY_LOW" ? batteryText(m.value) : fmtValue(m.value, s.sensorType === "WIND_DIRECTION" ? 0 : undefined)}<span class="unit">${escapeHtml(s.unit || "")}${s.sensorType === "WIND_DIRECTION" ? " " + compass(m.value) : ""}</span></div>
      <div class="sensor-spark-slot"></div>
      <div class="sensor-time">${m.timestamp ? fmtAge(m.timestamp) : "keine Daten"}</div>`;
    card.addEventListener("click", () => openDetail(s.id));
    grid.appendChild(card);
  }
}

/* --------------------------------------------------------------- detail */

async function openDetail(sensorId) {
  state.currentSensorId = sensorId;
  const s = state.sensors.find(x => x.id === sensorId);
  $("detail-icon").innerHTML = sensorIcon(s?.sensorType);
  $("detail-title").textContent = sensorLabel(s?.sensorType) + (s?.deviceName ? " · " + s.deviceName : "");
  $("detail-sub").textContent = s ? `${s.name || s.sensorType} · ${s.deviceName}` : "";
  $("view-dashboard").classList.add("hidden");
  $("view-detail").classList.remove("hidden");
  window.scrollTo(0, 0);
  await loadDetail();
}

async function loadDetail() {
  const id = state.currentSensorId;
  if (id == null) return;
  const data = await api(`/api/measurements?sensorId=${id}&window=${state.rangeMs}&limit=2000`);
  if (state.currentSensorId !== id) return; // user navigated away
  const unit = data.sensor?.unit || "";
  const cal = data.sensor?.calibration || { factor: 1, offset: 0 };
  state.currentCalibration = cal;
  const s = data.sensor;
  const corrected = cal.factor !== 1 || cal.offset !== 0;
  $("detail-sub").textContent = s
    ? `${s.name || s.sensorType} · ${s.deviceName}` + (corrected ? ` · korrigiert (×${fmtValue(cal.factor, 4)} ${cal.offset < 0 ? "−" : "+"} ${fmtValue(Math.abs(cal.offset), 4)})` : "")
    : "";
  const pts = data.points || [];
  const last = pts.length ? pts[pts.length - 1] : null;
  const isRain = data.sensor?.sensorType === "RAIN";
  const isDir = data.sensor?.sensorType === "WIND_DIRECTION";
  const isBattery = data.sensor?.sensorType === "BATTERY_LOW";
  $("detail-current").textContent = isRain ? fmtValue(data.stats?.sum ?? 0)
    : isBattery ? batteryText(last?.v) : (last ? fmtValue(Number(last.v)) : "–");
  $("detail-unit").textContent = isRain ? `${unit} im Zeitraum` : isDir && last ? `${unit} ${compass(last.v)}` : unit;
  renderBigChart($("chart"), pts, unit);
  $("stat-min").textContent = fmtValue(data.stats?.min);
  $("stat-avg-label").textContent = isRain ? "Σ" : "Ø";
  $("stat-avg").textContent = isDir
    ? (pts.length ? `${fmtValue(circularMean(pts), 0)}° ${compass(circularMean(pts))}` : "–")
    : fmtValue(isRain ? data.stats?.sum : data.stats?.avg);
  $("stat-max").textContent = fmtValue(data.stats?.max);
  $("stat-count").textContent = data.stats?.count ?? "–";
}

$("btn-back").addEventListener("click", () => {
  state.currentSensorId = null;
  $("view-detail").classList.add("hidden");
  $("view-dashboard").classList.remove("hidden");
  refresh().catch(() => {});
});

$("range-tabs").addEventListener("click", e => {
  const btn = e.target.closest("button[data-window]");
  if (!btn) return;
  state.rangeMs = parseInt(btn.dataset.window, 10);
  for (const b of $("range-tabs").children) b.classList.toggle("active", b === btn);
  loadDetail().catch(err => { if (!err.isAuth) toast(err.message, true); });
});

/* ---------------------------------------------------------------- admin */

const reportError = err => { if (!err.isAuth) toast(err.message, true); };
const ADMIN_TABS = { users: () => loadAdminUsers(), network: () => loadAdminNetwork(), server: () => loadAdminSettings(), app: async () => loadAppSettings() };

$("btn-settings").addEventListener("click", () => {
  if (!isAdmin()) return; // the button is hidden for users; the API enforces it anyway
  state.currentSensorId = null;
  state.adminOpen = true;
  $("view-dashboard").classList.add("hidden");
  $("view-detail").classList.add("hidden");
  $("view-admin").classList.remove("hidden");
  window.scrollTo(0, 0);
  showAdminTab("users");
});

$("btn-admin-back").addEventListener("click", closeAdmin);

function closeAdmin() {
  state.adminOpen = false;
  $("view-admin").classList.add("hidden");
  $("view-dashboard").classList.remove("hidden");
  refresh().catch(() => {});
}

$("admin-tabs").addEventListener("click", e => {
  const btn = e.target.closest("button[data-tab]");
  if (btn) showAdminTab(btn.dataset.tab);
});

function showAdminTab(tab) {
  for (const b of $("admin-tabs").children) b.classList.toggle("active", b.dataset.tab === tab);
  for (const name of Object.keys(ADMIN_TABS)) {
    $("admin-" + name).classList.toggle("hidden", name !== tab);
  }
  ADMIN_TABS[tab]().catch(reportError);
}

/* ------------------------------------------------- network map (admin) */

const NET_ICONS = {
  server: '<svg viewBox="0 0 24 24"><path d="M6.5 19a4.5 4.5 0 0 1-.6-8.96A6 6 0 0 1 17.6 9 4 4 0 0 1 17.5 19z" fill="currentColor"/></svg>',
  collector: '<svg viewBox="0 0 24 24"><rect x="4" y="6" width="16" height="12" rx="2" fill="none" stroke="currentColor" stroke-width="1.8"/><path d="M8 10h3v4H8zm5 0h3m-3 2h3m-3 2h3M9 3v3m6-3v3M9 18v3m6-3v3" stroke="currentColor" stroke-width="1.6" fill="none"/></svg>',
  sensor: '<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="2.2" fill="currentColor"/><path d="M8.5 8.5a5 5 0 0 0 0 7m7-7a5 5 0 0 1 0 7M5.6 5.6a9 9 0 0 0 0 12.8m12.8-12.8a9 9 0 0 1 0 12.8" stroke="currentColor" stroke-width="1.6" fill="none" stroke-linecap="round"/></svg>',
};

function netNode(kind, title, lines, version, state, online) {
  const node = el("div", "net-node" + (online ? "" : " offline"));
  node.innerHTML = `
    <div class="net-icon">${NET_ICONS[kind]}<span class="net-dot${online ? " on" : ""}"></span></div>
    <div class="net-title">${escapeHtml(title)}</div>
    ${lines.map(l => `<div class="net-line">${escapeHtml(l)}</div>`).join("")}
    <div class="net-version ${state}">${escapeHtml(version || "–")}</div>`;
  return node;
}

function netItem(node, children) {
  const li = el("li", "");
  li.appendChild(node);
  if (children && children.length) {
    const ul = el("ul", "");
    for (const c of children) ul.appendChild(c);
    li.appendChild(ul);
  }
  return li;
}

function sensorState(fw, offered) {
  if (!fw) return ["unknown", "–"];
  if (fw === "dev") return ["warn", "dev (lokal)"];
  if (offered && fw !== offered) return ["warn", `${fw} → ${offered}`];
  return ["ok", fw];
}

function sensorNode(d, offered) {
  const [state, label] = sensorState(d.firmware, offered);
  const seen = d.lastSeen ? "zuletzt " + fmtTime(d.lastSeen, true) : "noch nie gemeldet";
  return netNode("sensor", d.name, [d.name !== d.hardwareId ? d.hardwareId : "", seen].filter(Boolean),
    label, state, d.online);
}

async function loadAdminNetwork() {
  const net = await api("/api/admin/network");
  const server = net.server;
  const collectors = net.collectors.map(c => {
    const state = c.version === server.version ? "ok" : "warn";
    const lines = [c.online ? "online" : "offline seit " + fmtTime(c.lastSeen, true)];
    if (c.sensorFirmware) lines.push("Empfänger: Sensor-FW " + c.sensorFirmware);
    return netItem(netNode("collector", c.name, lines, c.version, state, c.online),
      c.devices.map(d => netItem(sensorNode(d, c.sensorFirmware))));
  });
  if (net.unassigned.length) {
    const node = netNode("collector", "Ohne Zuordnung", ["Sensoren vor der Netzwerk-Karte"], "", "unknown", false);
    collectors.push(netItem(node, net.unassigned.map(d => netItem(sensorNode(d, null)))));
  }
  const root = netItem(netNode("server", "Web-Server", [location.host], server.version, "ok", true), collectors);
  const tree = el("ul", "net-tree");
  tree.appendChild(root);
  const map = $("net-map");
  map.replaceChildren(tree);
  if (!net.collectors.length && !net.unassigned.length) {
    map.appendChild(el("p", "hint", "Noch kein Collector gemeldet."));
  }
}

async function loadAdminUsers() {
  // admins see every device, so /api/devices is the full list here
  const [users, devices] = await Promise.all([api("/api/admin/users"), api("/api/devices")]);
  const root = $("admin-user-list");
  root.innerHTML = "";
  for (const u of users) {
    const admin = u.role === "ADMIN";
    const self = u.id === state.me?.userId;
    const row = el("div", "dev-row user-row");
    const badge = admin ? '<span class="role-badge">ADMIN</span>'
      : u.deviceIds.length === 0 ? '<span class="role-badge pending">WARTET</span>' : "";
    row.innerHTML = `
      <div class="user-head">
        <div class="dev-info">
          <span class="dev-name">${escapeHtml(u.name || u.email)}${self ? " (du)" : ""}${badge}</span>
          <span class="dev-type">${escapeHtml(u.email)} · zuletzt ${u.lastLogin ? fmtAge(u.lastLogin) : "–"}</span>
        </div>
        <button class="small-btn ${admin ? "danger" : ""}" data-role="${admin ? "USER" : "ADMIN"}">
          ${admin ? "Admin entziehen" : "Zum Admin machen"}</button>
      </div>`;
    row.querySelector("[data-role]").addEventListener("click", e => setRole(u, e.currentTarget.dataset.role, self));

    if (admin) {
      row.appendChild(el("p", "hint", "Sieht alle Feldgeräte."));
    } else {
      const chips = el("div", "device-chips");
      for (const d of devices) {
        const chip = el("label", "device-chip");
        chip.innerHTML = `<input type="checkbox" ${u.deviceIds.includes(d.id) ? "checked" : ""}>${escapeHtml(d.name)}`;
        chip.querySelector("input").addEventListener("change", e => assignDevice(u, d, e.target));
        chips.appendChild(chip);
      }
      if (devices.length === 0) chips.appendChild(el("span", "hint", "Noch keine Feldgeräte vorhanden."));
      row.appendChild(chips);
    }
    root.appendChild(row);
  }
}

async function setRole(user, role, self) {
  if (self && role === "USER" && !confirm("Dir selbst die Admin-Rechte entziehen?")) return;
  try {
    await api(`/api/admin/users/${user.id}/role`, { method: "PUT", body: JSON.stringify({ role }) });
    toast(role === "ADMIN" ? `${user.name || user.email} ist jetzt Admin` : "Admin-Rechte entzogen");
    if (self) { location.reload(); return; }
    await loadAdminUsers();
  } catch (err) {
    reportError(err);
  }
}

async function assignDevice(user, device, checkbox) {
  checkbox.disabled = true;
  try {
    await api(`/api/admin/users/${user.id}/devices/${device.id}`, {
      method: checkbox.checked ? "PUT" : "DELETE",
      body: checkbox.checked ? "{}" : undefined,
    });
    if (checkbox.checked) user.deviceIds.push(device.id);
    else user.deviceIds = user.deviceIds.filter(id => id !== device.id);
  } catch (err) {
    checkbox.checked = !checkbox.checked;
    reportError(err);
  } finally {
    checkbox.disabled = false;
  }
}

async function loadAdminSettings() {
  const s = await api("/api/admin/settings");
  $("adm-client-id").value = s.googleClientId || "";
  $("adm-client-secret").value = "";
  $("adm-client-secret").placeholder = s.googleClientSecretSet ? "gespeichert – leer = unverändert" : "noch nicht gesetzt";
  $("adm-redirect").value = s.googleRedirectUri || "";
  $("adm-ttl").value = s.sessionTtlDays;
  $("adm-mail-host").value = s.mailHost || "";
  $("adm-mail-security").value = s.mailSecurity || "SSL";
  $("adm-mail-port").value = s.mailPort;
  $("adm-mail-user").value = s.mailUser || "";
  $("adm-mail-password").value = "";
  $("adm-mail-password").placeholder = s.mailPasswordSet ? "gespeichert – leer = unverändert" : "noch nicht gesetzt";
  $("adm-mail-from").value = s.mailFrom || "";
}

$("btn-test-mail").addEventListener("click", async () => {
  try {
    const r = await api("/api/admin/settings/test-mail", { method: "POST", body: "{}" });
    toast("Testmail an " + r.to + " gesendet");
  } catch (err) {
    reportError(err);
  }
});

$("admin-server").addEventListener("submit", async e => {
  e.preventDefault();
  const body = {
    googleClientId: $("adm-client-id").value.trim(),
    googleRedirectUri: $("adm-redirect").value.trim(),
    sessionTtlDays: parseInt($("adm-ttl").value, 10),
    mailHost: $("adm-mail-host").value.trim(),
    mailSecurity: $("adm-mail-security").value,
    mailPort: parseInt($("adm-mail-port").value || "0", 10),
    mailUser: $("adm-mail-user").value.trim(),
    mailFrom: $("adm-mail-from").value.trim(),
  };
  const secret = $("adm-client-secret").value.trim();
  if (secret) body.googleClientSecret = secret;
  const mailPassword = $("adm-mail-password").value;
  if (mailPassword) body.mailPassword = mailPassword;
  try {
    await api("/api/admin/settings", { method: "PUT", body: JSON.stringify(body) });
    toast("Einstellungen gespeichert");
    await loadAdminSettings();
  } catch (err) {
    reportError(err);
  }
});

/* ------------------------------------------------------ first-run setup */

async function fetchSetupStatus() {
  try {
    const res = await fetch(apiUrl("/api/setup"), { headers: { Accept: "application/json" } });
    return res.ok ? await res.json() : null;
  } catch (_) {
    return null; // offline: fall through to the normal start-up
  }
}

function showSetup(status) {
  $("setup-code-file").textContent = status.codeFile || "–";
  $("setup-redirect").textContent = status.redirectUri || "–";
  $("setup-client-id").value = status.googleClientId || "";
  $("setup-secret-hint").classList.toggle("hidden", !status.googleClientSecretSet);
  $("setup-client-secret").required = !status.googleClientSecretSet;
  $("setup-client-id").required = true;
  $("setup-screen").classList.remove("hidden");
  document.querySelector("main").classList.add("faded");
}

$("setup-form").addEventListener("submit", async e => {
  e.preventDefault();
  const error = $("setup-error");
  const submit = e.target.querySelector("button[type=submit]");
  error.classList.add("hidden");
  submit.disabled = true;
  try {
    // credentials so the claim cookie is stored for the /auth callback
    const res = await fetch(apiUrl("/api/setup"), {
      method: "POST",
      credentials: "same-origin",
      headers: { Accept: "application/json", "Content-Type": "application/json" },
      body: JSON.stringify({
        code: $("setup-code").value.trim(),
        googleClientId: $("setup-client-id").value.trim(),
        googleClientSecret: $("setup-client-secret").value.trim(),
        googleRedirectUri: /^https?:\/\//.test($("setup-redirect").textContent) ? $("setup-redirect").textContent.trim() : "",
      }),
    });
    const body = await res.json().catch(() => ({}));
    if (!res.ok) {
      const messages = {
        403: "Der Code stimmt nicht. Nach 10 Fehlversuchen wird ein neuer Code in die Datei geschrieben.",
        409: "Die Einrichtung ist bereits abgeschlossen.",
      };
      throw new Error(messages[res.status] || body.error || "HTTP " + res.status);
    }
    location.href = apiUrl(body.next || "/auth/login");
  } catch (err) {
    error.textContent = err.message;
    error.classList.remove("hidden");
    submit.disabled = false;
  }
});

/* --------------------------------------------------------------- rename */

const renameDlg = $("rename-dialog");
let renameDevice = null;

function openRename(device) {
  renameDevice = device;
  $("rename-name").value = device.name || "";
  $("rename-hwid").textContent = device.hardwareId || "–";
  $("loc-lat").value = device.lat ?? "";
  $("loc-lon").value = device.lon ?? "";
  $("loc-elev").value = device.elevation ?? "";
  renameDlg.showModal();
  $("rename-name").select();
}

$("rename-form").addEventListener("submit", () => {
  setTimeout(async () => {
    if (renameDlg.returnValue !== "save" || !renameDevice) return;
    const name = $("rename-name").value.trim();
    const loc = readLocation();
    if (loc === false) {
      toast("Bitte gültige Koordinaten eingeben", true);
      return;
    }
    const d = renameDevice;
    try {
      if (name !== d.name) {
        await api(`/api/devices/${d.id}`, { method: "PUT", body: JSON.stringify({ name }) });
      }
      if (loc.lat !== (d.lat ?? null) || loc.lon !== (d.lon ?? null) || loc.elevation !== (d.elevation ?? null)) {
        toast("Suche Gelände und DWD-Stationen…");
        const r = await api(`/api/devices/${d.id}/location`, { method: "PUT", body: JSON.stringify(loc) });
        toast(r.lat == null ? "Standort entfernt"
          : `Standort gespeichert · ${r.stations.length} DWD-Station${r.stations.length === 1 ? "" : "en"}`);
      } else {
        toast("Gespeichert");
      }
      await refresh();
    } catch (err) {
      if (!err.isAuth) toast(err.message, true);
    }
  }, 0);
});

function parseNum(text) {
  const t = String(text).trim().replace(",", ".");
  if (t === "") return null;
  const n = Number(t);
  return Number.isFinite(n) ? n : NaN;
}

// {lat, lon, elevation} with nulls for empty fields, or false if invalid
function readLocation() {
  let latText = $("loc-lat").value, lonText = $("loc-lon").value;
  // "52.12, 7.65" pasted into the first field (a lone "52,12" stays a German decimal)
  const pair = lonText.trim() === "" &&
    latText.match(/^\s*(-?\d+(?:[.,]\d+)?)\s*(?:;|,\s|\s)\s*(-?\d+(?:[.,]\d+)?)\s*$/);
  if (pair) { latText = pair[1]; lonText = pair[2]; }
  const lat = parseNum(latText), lon = parseNum(lonText), elevation = parseNum($("loc-elev").value);
  if ([lat, lon, elevation].some(Number.isNaN) || (lat === null) !== (lon === null)) return false;
  if (lat !== null && (Math.abs(lat) > 90 || Math.abs(lon) > 180)) return false;
  return { lat, lon, elevation: lat === null ? null : elevation };
}

/* ------------------------------------------------------------ forecast */

const forecastDlg = $("forecast-dialog");
const POSITION_DE = { VALLEY: "Senke / Tal", FLAT: "eben", SLOPE: "Hang", RIDGE: "Kuppe / Rücken" };

async function openForecast(device) {
  $("forecast-title").textContent = `Vorhersage · ${device.name || "–"}`;
  const body = $("forecast-body");
  body.innerHTML = '<p class="muted">Lade DWD-Daten…</p>';
  forecastDlg.showModal();
  try {
    renderForecast(await api(`/api/devices/${device.id}/forecast`));
  } catch (err) {
    if (!err.isAuth) body.innerHTML = `<p class="muted">${escapeHtml(err.message)}</p>`;
  }
}

function fmtSigned(v, digits) {
  return (v > 0 ? "+" : "") + fmtValue(v, digits);
}

function terrainLine(dev) {
  const parts = [];
  if (dev.elevation != null) parts.push(`${fmtValue(dev.elevation, 0)} m ü. NN`);
  if (dev.position) parts.push(POSITION_DE[dev.position] || dev.position);
  if (dev.tpi != null) parts.push(`${fmtSigned(dev.tpi, 0)} m gegenüber Umgebung`);
  if (dev.slope != null && dev.slope >= 1) {
    parts.push(`Neigung ${fmtValue(dev.slope, 0)}°${dev.aspect != null ? " nach " + compass(dev.aspect) : ""}`);
  }
  return parts.join(" · ");
}

function stationScore(sc, unit, kind) {
  if (!sc || sc.rmseCorrected == null) return "–";
  const corr = sc.kind === "factor" ? `×${fmtValue(sc.correction, 2)}` : `${fmtSigned(sc.correction, 1)} ${unit}`;
  return `${corr}<br><span class="muted">±${fmtValue(sc.rmseRaw, 1)} → ±${fmtValue(sc.rmseCorrected, 1)}</span>`;
}

function renderForecast(f) {
  const body = $("forecast-body");
  const dev = f.device || {};
  const enough = f.measuredHours >= 24;
  let html = `<p class="fc-terrain">${escapeHtml(terrainLine(dev))}</p>
    <p class="hint">${enough
      ? `Korrigiert mit ${f.measuredHours} Stunden eigener Messwerte (letzte ${f.trainingDays} Tage).`
      : "Noch zu wenig eigene Messwerte: nur auf die Höhe des Geräts umgerechnet."}</p>
    <h3 class="dialog-subtitle">DWD-Stationen</h3>
    <table class="fc-table fc-stations"><thead><tr>
      <th>Station</th><th>Temp.</th><th>Wind</th><th>Anteil</th></tr></thead><tbody>`;
  for (const s of f.stations) {
    const st = s.station, sc = s.scores || {};
    const w = sc.TEMPERATURE ? Math.round(sc.TEMPERATURE.weight * 100) : 0;
    html += `<tr><td><b>${escapeHtml(st.name)}</b><br><span class="muted">${fmtValue(st.distance / 1000, 1)} km · ${fmtValue(st.height, 0)} m</span></td>
      <td>${stationScore(sc.TEMPERATURE, "K")}</td><td>${stationScore(sc.WIND, "m/s")}</td><td>${w} %</td></tr>`;
  }
  html += `</tbody></table>
    <p class="hint">Korrektur und Fehler vorher → nachher (RMSE) gegenüber deinem Gerät.</p>
    <h3 class="dialog-subtitle">Nächste 48 Stunden</h3>
    <table class="fc-table fc-hours"><thead><tr>
      <th>Zeit</th><th>°C</th><th>Wind m/s</th><th>Böen</th><th>Regen mm</th></tr></thead><tbody>`;
  let lastDay = "";
  for (const h of f.hours.slice(0, 48)) {
    const d = new Date(h.time);
    const day = d.toLocaleDateString(undefined, { weekday: "short", day: "numeric", month: "numeric" });
    if (day !== lastDay) {
      html += `<tr class="fc-day"><td colspan="5">${escapeHtml(day)}</td></tr>`;
      lastDay = day;
    }
    const L = h.local || {}, D = h.dwd || {};
    const dwdT = D.TEMPERATURE != null && Math.abs(D.TEMPERATURE - L.TEMPERATURE) >= 0.1
      ? ` <span class="muted">(${fmtValue(D.TEMPERATURE, 1)})</span>` : "";
    html += `<tr>
      <td>${d.toLocaleTimeString(undefined, { hour: "2-digit", minute: "2-digit" })}</td>
      <td><b>${fmtValue(L.TEMPERATURE, 1)}</b>${dwdT}</td>
      <td>${fmtValue(L.WIND, 1)} ${compass(L.WIND_DIRECTION)}</td>
      <td>${fmtValue(L.WIND_GUST, 1)}</td>
      <td>${L.RAIN ? fmtValue(L.RAIN, 1) : ""}</td></tr>`;
  }
  html += `</tbody></table>
    <p class="hint">In Klammern: DWD-Vorhersage ohne Korrektur. Quelle: ${escapeHtml(f.attribution || "Deutscher Wetterdienst")}.</p>`;
  body.innerHTML = html;
}

/* ---------------------------------------------------------- calibration */

const calDlg = $("calibration-dialog");

$("btn-calibrate").addEventListener("click", () => {
  const cal = state.currentCalibration || { factor: 1, offset: 0 };
  $("cal-offset").value = cal.offset;
  $("cal-factor").value = cal.factor;
  calDlg.showModal();
  $("cal-offset").select();
});

$("calibration-form").addEventListener("submit", () => {
  setTimeout(async () => {
    const id = state.currentSensorId;
    if (id == null || (calDlg.returnValue !== "save" && calDlg.returnValue !== "reset")) return;
    const reset = calDlg.returnValue === "reset";
    const factor = reset ? 1 : Number($("cal-factor").value.replace(",", "."));
    const offset = reset ? 0 : Number($("cal-offset").value.replace(",", "."));
    if (!Number.isFinite(factor) || !Number.isFinite(offset)) {
      toast("Bitte gültige Zahlen eingeben", true);
      return;
    }
    try {
      await api(`/api/sensors/${id}/calibration`, {
        method: "PUT",
        body: JSON.stringify({ factor, offset }),
      });
      toast(reset ? "Korrektur entfernt" : "Korrekturwerte gespeichert");
      await loadDetail();
    } catch (err) {
      if (!err.isAuth) toast(err.message, true);
    }
  }, 0);
});

/* -------------------------------------------------------- refresh loop */

async function refresh() {
  const btn = $("btn-refresh");
  btn.classList.add("spinning");
  try {
    if (state.adminOpen) {
      // reload the visible admin tab, not the hidden dashboard
      const tab = $("admin-tabs").querySelector(".active")?.dataset.tab || "users";
      await ADMIN_TABS[tab]();
    } else if (state.currentSensorId != null) {
      await loadDetail();
    } else {
      await loadDashboard();
    }
  } catch (err) {
    if (err.isAuth) throw err; // login screen already shown
    const line = $("status-line");
    line.className = "status-line err";
    line.textContent = "Server nicht erreichbar";
    throw err;
  } finally {
    btn.classList.remove("spinning");
  }
}

function scheduleRefresh() {
  clearInterval(state.refreshTimer);
  if (settings.refreshSec > 0) {
    state.refreshTimer = setInterval(() => {
      refresh().catch(err => { if (!err.isAuth) toast(err.message, true); });
    }, settings.refreshSec * 1000);
  }
}

$("btn-refresh").addEventListener("click", () => {
  refresh().catch(err => { if (!err.isAuth) toast(err.message, true); });
});

document.addEventListener("visibilitychange", () => {
  if (!document.hidden && state.loggedIn) refresh().catch(() => {});
});

/* ------------------------------------------------ app settings (admin) */

function loadAppSettings() {
  $("set-server").value = settings.serverUrl;
  $("set-refresh").value = String(settings.refreshSec);
}

$("admin-app").addEventListener("submit", e => {
  e.preventDefault();
  settings.serverUrl = $("set-server").value.trim();
  settings.refreshSec = parseInt($("set-refresh").value, 10);
  localStorage.setItem("settings.serverUrl", settings.serverUrl);
  localStorage.setItem("settings.refreshSec", String(settings.refreshSec));
  scheduleRefresh();
  toast("Einstellungen gespeichert");
});

/* ------------------------------------------------------------- start-up */

if ("serviceWorker" in navigator) {
  window.addEventListener("load", () => {
    navigator.serviceWorker.register("sw.js").catch(() => { /* offline shell optional */ });
  });
}

(async function boot() {
  const fragment = consumeAuthFragment();
  const setup = await fetchSetupStatus();
  if (setup?.setupRequired) {
    showSetup(setup);
    if (fragment === "error") toast("Google-Anmeldung fehlgeschlagen", true);
    return;
  }
  try {
    const me = await api("/api/auth/me");
    showApp(me);
    if (fragment === "ok") toast(isAdmin() ? "Angemeldet als Administrator" : "Angemeldet");
  } catch (err) {
    if (err.isAuth) {
      if (fragment === "error") $("login-error").classList.remove("hidden");
      return; // login screen is up
    }
    // offline / server hiccup: keep the shell alive, SW serves cached data
    showApp(null);
  }
  if (fragment === "error") toast("Google-Anmeldung fehlgeschlagen", true);
  refresh().catch(err => { if (!err.isAuth) toast(err.message, true); });
  scheduleRefresh();
})();
