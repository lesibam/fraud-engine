"use strict";
/* Fraud Engine operator UI — vanilla JS + fetch, no framework/CDN.
   API shapes verified against adapter/in/rest/dto/*:
   GET /flags -> {items: FlagResponse[], nextCursor, hasMore}  (FlagPageResponse)
   GET /rules -> RuleResponse[] {ruleId,version,enabled,mode,params,updatedAt,updatedBy,fireRate,evaluated,fired,errored}
   POST /evaluations (TransactionRequest) -> EvaluationResponse {decision,totalScore,flags[{ruleId,ruleVersion,severity,score,reason,evidence,shadow}],errors,outcome,...}
   PUT /rules/{id} (RuleUpdateRequest {enabled,mode,params}) -> RuleResponse. NOTE: params null => cleared server-side, so always send current params.
   fireRate is a fraction 0..1 (fired/evaluated, persistence adapter) — rendered as %. */

const $ = (id) => document.getElementById(id);
const expandedFlags = new Set(); // flagIds the operator expanded; survives re-render on poll
let seenFlagIds = null; // null until first successful load (initial paint does not flash)

function el(tag, text, className) {
  const n = document.createElement(tag);
  if (text != null) n.textContent = text;
  if (className) n.className = className;
  return n;
}
function fmtTime(iso) {
  if (!iso) return "—";
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? String(iso) : d.toLocaleString();
}

/* RFC 9457 problem+json: {title, status, detail, errors?:[{field,message}]} */
async function fetchJson(url, options = {}) {
  const xsrfCookie = () =>
    document.cookie.split("; ").find((c) => c.startsWith("XSRF-TOKEN="));
  const doFetch = () => {
    const headers = { ...(options.headers || {}) };
    if (authState.accessToken) {
      headers.Authorization = `Bearer ${authState.accessToken}`;
    } else {
      // CSRF cookie echo (SecurityConfig CookieCsrfTokenRepository): state-changing
      // requests without a Bearer token must present the XSRF-TOKEN cookie value.
      const xsrf = xsrfCookie();
      if (xsrf) headers["X-XSRF-TOKEN"] = decodeURIComponent(xsrf.slice("XSRF-TOKEN=".length));
    }
    return fetch(url, { ...options, headers });
  };
  let res = await doFetch();
  // First state-changing request in local mode arrives before the server has issued
  // an XSRF-TOKEN cookie (it sets one on the 403 response): retry once with it.
  if (res.status === 403 && !authState.accessToken && xsrfCookie()) {
    res = await doFetch();
  }
  if (res.status === 401 && authState.enabled && authState.refreshToken) {
    if (await refreshAccessToken()) res = await doFetch();
  }
  if (res.status === 401 && authState.enabled) {
    clearTokens();
    updateAuthArea();
    applyRbac();
  }
  const text = await res.text();
  let body = null;
  try { body = text ? JSON.parse(text) : null; } catch { body = null; }
  if (!res.ok) {
    let msg = `Request failed (${res.status} ${res.statusText})`;
    if (body && typeof body === "object") {
      const parts = [];
      if (body.detail) parts.push(body.detail);
      else if (body.title) parts.push(body.title);
      if (Array.isArray(body.errors)) {
        body.errors.forEach((e) => parts.push(e.field ? `${e.field}: ${e.message}` : e.message));
      }
      if (parts.length) msg = parts.join("; ");
    } else if (text) {
      msg += `: ${text.slice(0, 300)}`;
    }
    throw new Error(msg);
  }
  return body;
}

/* ---------------- Panel 1: live flags ---------------- */
/* Keyset pagination state: cursors[i] is the cursor that produced page i (null = first page). */
const flagsPaging = { pageSize: 25, pageIndex: 0, cursors: [null], nextCursor: null, hasMore: false };

function flagsPageUrl() {
  const qs = new URLSearchParams({ limit: String(flagsPaging.pageSize), includeShadow: "true" });
  const cursor = flagsPaging.cursors[flagsPaging.pageIndex];
  if (cursor) qs.set("cursor", cursor);
  return "/api/v1/flags?" + qs;
}

async function loadFlags() {
  const status = $("flags-status");
  if (authState.enabled && !authState.accessToken) { status.textContent = "Login required to view flags."; return; }
  try {
    const [page, kpiPage] = await Promise.all([
      fetchJson(flagsPageUrl()),
      fetchJson("/api/v1/flags?limit=100&includeShadow=true"),
    ]);
    const items = (page && Array.isArray(page.items)) ? page.items : [];
    if (!items.length && flagsPaging.pageIndex > 0) { goPrevPage(); return; }
    flagsPaging.nextCursor = (page && page.nextCursor) ? page.nextCursor : null;
    flagsPaging.hasMore = !!(page && page.hasMore);
    renderFlags(items);
    renderKpis((kpiPage && Array.isArray(kpiPage.items)) ? kpiPage.items : []);
    renderPagination();
    setHealthPill(true);
    status.textContent = items.length
      ? `${items.length} flag(s) on this page — updated ${new Date().toLocaleTimeString()}. Activate a row for evidence.`
      : "No flags yet — updated " + new Date().toLocaleTimeString() + ".";
  } catch (err) {
    setHealthPill(false);
    status.textContent = "Could not load flags: " + err.message;
  }
}

function renderPagination() {
  const info = $("flags-pageinfo");
  if (info) info.textContent = `Page ${flagsPaging.pageIndex + 1}`;
  const prev = $("flags-prev"), next = $("flags-next");
  if (prev) prev.disabled = flagsPaging.pageIndex === 0;
  if (next) next.disabled = !flagsPaging.hasMore;
}

function goNextPage() {
  if (!flagsPaging.hasMore || !flagsPaging.nextCursor) return;
  flagsPaging.pageIndex += 1;
  flagsPaging.cursors[flagsPaging.pageIndex] = flagsPaging.nextCursor;
  loadFlags();
}

function goPrevPage() {
  if (flagsPaging.pageIndex === 0) return;
  flagsPaging.pageIndex -= 1;
  loadFlags();
}

function setHealthPill(live) {
  const pill = $("health-pill");
  if (!pill) return;
  pill.classList.toggle("is-live", live);
  pill.classList.toggle("is-down", !live);
  pill.lastChild.textContent = live ? " live" : " degraded";
}

const sparkData = []; // recent-flag counts, one point per poll (~3s)

function renderKpis(items) {
  const set = (id, v) => { const n = $(id); if (n) n.textContent = String(v); };
  set("kpi-flags", items.length);
  set("kpi-critical", items.filter((f) => String(f.severity).toUpperCase() === "CRITICAL").length);
  set("kpi-blocked", items.filter((f) => f.transactionDecision === "BLOCK").length);
  // Sparkline from item timestamps: 24 buckets x 15s ending now (6-minute window),
  // so it has shape on first load instead of accruing one point per poll.
  const now = Date.now();
  const times = items
    .map((f) => Date.parse(f.createdAt || f.occurredAt || ""))
    .filter((ts) => !Number.isNaN(ts));
  sparkData.length = 0;
  for (let b = 0; b < 24; b++) {
    const start = now - (24 - b) * 15_000;
    sparkData.push(times.filter((ts) => ts >= start && ts < start + 15_000).length);
  }
  drawSparkline();
}

function drawSparkline() {
  const c = $("kpi-spark");
  if (!c || sparkData.length < 2) return;
  const dpr = window.devicePixelRatio || 1;
  const w = c.clientWidth || 200, h = 28;
  if (c.width !== Math.round(w * dpr) || c.height !== Math.round(h * dpr)) {
    c.width = Math.round(w * dpr); c.height = Math.round(h * dpr);
  }
  const ctx = c.getContext("2d");
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  ctx.clearRect(0, 0, w, h);
  const max = Math.max(1, ...sparkData);
  const denom = 23; // fixed window: 24 polls ≈ 72 seconds of history
  const point = (i, v) => [(i / denom) * w, h - 3 - (v / max) * (h - 8)];
  ctx.beginPath();
  sparkData.forEach((v, i) => {
    const [x, y] = point(i, v);
    if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
  });
  ctx.strokeStyle = "#f2a81d"; ctx.lineWidth = 1.6; ctx.stroke();
  ctx.lineTo(((sparkData.length - 1) / denom) * w, h);
  ctx.lineTo(0, h);
  ctx.closePath();
  ctx.fillStyle = "rgba(242, 168, 29, 0.15)";
  ctx.fill();
}

function renderRuleKpi() {
  const active = rulesCache.filter((r) => r.enabled).length;
  const elNum = $("kpi-rules");
  if (elNum) elNum.textContent = `${active}/${rulesCache.length || 0}`;
}

function severityBadge(sev) {
  const s = String(sev || "LOW").toUpperCase();
  return el("span", s, "sev sev-" + s); // text label in addition to colour
}

function renderFlags(items) {
  const body = $("flags-body");
  body.replaceChildren();
  if (!items.length) {
    seenFlagIds = new Set();
    const tr = el("tr");
    const td = el("td", "No flags returned.");
    td.colSpan = 7;
    tr.appendChild(td);
    body.appendChild(tr);
    return;
  }
  const isNew = (f) => seenFlagIds !== null && !seenFlagIds.has(f.flagId);
  for (const f of items) {
    const row = el("tr", null, isNew(f) ? "flag-row is-new" : "flag-row");
    row.tabIndex = 0;
    row.setAttribute("aria-expanded", String(expandedFlags.has(f.flagId)));
    row.setAttribute("aria-label", `Flag ${f.severity || ""} ${f.ruleId || ""}, activate to ${expandedFlags.has(f.flagId) ? "hide" : "show"} evidence`);
    row.dataset.flagId = f.flagId;

    const sevTd = el("td");
    sevTd.appendChild(severityBadge(f.severity));
    if (f.shadow) { sevTd.appendChild(document.createTextNode(" ")); sevTd.appendChild(el("span", "SHADOW", "badge")); }
    row.appendChild(sevTd);
    row.appendChild(el("td", String(f.score ?? "—"), "mono"));
    row.appendChild(el("td", `${f.ruleId || "—"} v${f.ruleVersion ?? "—"}`, "mono idcell"));
    row.appendChild(el("td", f.customerId || "—", "mono idcell"));
    row.appendChild(el("td", f.transactionDecision || "—", "decision"));
    row.appendChild(el("td", f.reason || "—"));
    row.appendChild(el("td", fmtTime(f.occurredAt || f.createdAt), "mono"));

    const toggle = () => {
      if (expandedFlags.has(f.flagId)) expandedFlags.delete(f.flagId);
      else expandedFlags.add(f.flagId);
      renderFlags(items);
    };
    row.addEventListener("click", toggle);
    row.addEventListener("keydown", (e) => {
      if (e.key === "Enter" || e.key === " ") { e.preventDefault(); toggle(); }
    });
    body.appendChild(row);

    if (expandedFlags.has(f.flagId)) {
      const detail = el("tr", null, "detail");
      const td = el("td");
      td.colSpan = 7;
      const heading = el("p", `Evidence — ${f.ruleId || ""} (flag ${f.flagId})`);
      heading.style.fontWeight = "700";
      td.appendChild(heading);
      const meta = el("p", `transaction ${f.transactionId || "—"} · customer ${f.customerId || "—"} · created ${fmtTime(f.createdAt)} · occurred ${fmtTime(f.occurredAt)}`);
      td.appendChild(meta);
      const pre = el("pre", JSON.stringify(f.evidence ?? {}, null, 2));
      td.appendChild(pre);
      detail.appendChild(td);
      body.appendChild(detail);
    }
  }
  seenFlagIds = new Set(items.map((f) => f.flagId));
}

/* ---------------- Panel 2: rules ---------------- */
let rulesCache = []; // last GET /rules payload; PUT sends params from here

async function loadRules() {
  const status = $("rules-status");
  if (authState.enabled && !authState.accessToken) { status.textContent = "Login required to view rules."; return; }
  try {
    const rules = await fetchJson("/api/v1/rules");
    rulesCache = Array.isArray(rules) ? rules : [];
    renderRules(null);
    status.textContent = rulesCache.length ? `${rulesCache.length} rule(s).` : "No rules returned.";
  } catch (err) {
    status.textContent = "Could not load rules: " + err.message;
    $("rules-grid").replaceChildren();
  }
}

function fireRatePct(rule) {
  const r = Number(rule.fireRate) || 0;
  const pct = r <= 1 ? r * 100 : r; // fraction 0..1 per persistence adapter; tolerate 0..100
  return pct.toFixed(1) + "%";
}

function renderRules(errorByRule) {
  const grid = $("rules-grid");
  grid.replaceChildren();
  for (const rule of rulesCache) {
    const id = rule.ruleId;
    const card = el("article", null, "rule-card");
    card.setAttribute("aria-labelledby", "rule-" + id);

    const h = el("h3", id);
    h.id = "rule-" + id;
    card.appendChild(h);
    card.appendChild(el("p", `version ${rule.version ?? "—"} · updated ${fmtTime(rule.updatedAt)} by ${rule.updatedBy || "—"}`, "meta"));
    card.appendChild(el("p",
      `Hit rate ${fireRatePct(rule)} of evaluated — evaluated ${rule.evaluated ?? 0}, fired ${rule.fired ?? 0}, errored ${rule.errored ?? 0}.`, "meta"));

    const progress = document.createElement("progress");
    const pct = Math.min(100, Math.max(0, parseFloat(fireRatePct(rule)) || 0));
    progress.value = pct; progress.max = 100;
    progress.setAttribute("aria-label", `Hit rate ${fireRatePct(rule)}`);
    card.appendChild(progress);

    const errText = errorByRule && errorByRule[id];
    if (errText) {
      const p = el("p", "Update failed: " + errText, "error");
      p.setAttribute("role", "alert");
      card.appendChild(p);
    }

    const controls = el("div", null, "controls");
    card.appendChild(controls);
    const enabledId = "enabled-" + id;
    const enabledLabel = el("label", "Enabled");
    enabledLabel.htmlFor = enabledId;
    const enabled = document.createElement("input");
    enabled.type = "checkbox";
    enabled.id = enabledId;
    enabled.checked = !!rule.enabled;
    enabled.setAttribute("aria-label", `Enable ${id}`);
    controls.appendChild(enabledLabel);
    controls.appendChild(enabled);

    const modeId = "mode-" + id;
    const modeLabel = el("label", "Mode");
    modeLabel.htmlFor = modeId;
    const mode = document.createElement("select");
    mode.id = modeId;
    mode.setAttribute("aria-label", `Mode for ${id}`);
    for (const m of ["ACTIVE", "SHADOW"]) {
      const opt = el("option", m);
      opt.value = m;
      if ((rule.mode || "ACTIVE") === m) opt.selected = true;
      mode.appendChild(opt);
    }
    controls.appendChild(modeLabel);
    controls.appendChild(mode);

    const apply = async () => {
      enabled.disabled = true; mode.disabled = true;
      try {
        // Always send current params: server treats null/missing params as "clear them" (RuleUpdateRequest Javadoc).
        const updated = await fetchJson("/api/v1/rules/" + encodeURIComponent(id), {
          method: "PUT",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ enabled: enabled.checked, mode: mode.value, params: rule.params ?? {} }),
        });
        const idx = rulesCache.findIndex((r) => r.ruleId === id);
        if (updated && updated.ruleId && idx >= 0) rulesCache[idx] = updated;
        else await loadRules();
        renderRules(null);
        $("rules-status").textContent = `${id} updated: enabled=${enabled.checked}, mode=${mode.value}.`;
      } catch (err) {
        renderRules({ [id]: err.message }); // re-renders with controls reset to server state
        $("rules-status").textContent = `Could not update ${id}: ${err.message}`;
      }
    };
    enabled.addEventListener("change", apply);
    mode.addEventListener("change", apply);
    grid.appendChild(card);
  }
  renderRuleKpi();
  if (typeof applyRbac === "function") applyRbac();
}

/* ---------------- Panel 3: test a transaction ---------------- */
function newExternalId() {
  return "UI-" + Date.now().toString(36).toUpperCase() + "-" + Math.random().toString(36).slice(2, 8).toUpperCase();
}
function defaultOccurredAt() {
  const d = new Date();
  d.setSeconds(d.getSeconds() - d.getTimezoneOffset() * 60); // to local datetime-local format
  return d.toISOString().slice(0, 16);
}

function renderEvaluation(data) {
  const box = $("tx-result");
  box.replaceChildren();
  const wrap = el("div", null, "result-box");

  if (!data || data.decision == null) {
    wrap.appendChild(el("p", `Outcome: ${data && data.outcome ? data.outcome : "no decision returned"} (totalScore ${data ? data.totalScore : "—"})`));
    box.appendChild(wrap);
    return;
  }
  const head = el("p", `Decision: ${data.decision} · Total score: ${data.totalScore} / 100`);
  head.style.fontWeight = "700";
  wrap.appendChild(head);
  wrap.appendChild(el("p", `evaluation ${data.evaluationId || "—"} · transaction ${data.transactionId || "—"} · ruleset ${data.rulesetVersion || "—"} · evaluated ${fmtTime(data.evaluatedAt)} · ${data.durationMillis ?? "—"} ms${data.outcome ? " · outcome " + data.outcome : ""}`));

  const flags = Array.isArray(data.flags) ? data.flags : [];
  if (!flags.length) {
    wrap.appendChild(el("p", "No rules fired."));
  } else {
    const ul = document.createElement("ul");
    for (const f of flags) {
      const li = document.createElement("li");
      li.appendChild(severityBadge(f.severity));
      li.appendChild(document.createTextNode(` ${f.ruleId} v${f.ruleVersion} (score ${f.score})${f.shadow ? " [SHADOW — excluded from score]" : ""}: ${f.reason || ""}`));
      ul.appendChild(li);
    }
    wrap.appendChild(ul);
  }
  const errors = Array.isArray(data.errors) ? data.errors : [];
  if (errors.length) {
    wrap.appendChild(el("p", "Rule errors: " + errors.map((e) => `${e.ruleId}: ${e.message}`).join("; ")));
  }
  box.appendChild(wrap);
}

async function submitTransaction(ev) {
  ev.preventDefault();
  const form = ev.currentTarget;
  if (!form.reportValidity()) return;
  const box = $("tx-result");
  box.replaceChildren();
  const btn = $("tx-submit");
  btn.disabled = true;

  const occurredLocal = $("f-occurredAt").value;
  const occurred = occurredLocal ? new Date(occurredLocal) : new Date();
  const payload = {
    // transactionId omitted: server generates one (TransactionRequest Javadoc)
    externalId: $("f-externalId").value.trim(),
    customerId: $("f-customerId").value.trim(),
    amount: $("f-amount").value.trim(), // string, never a JSON number (§5.3 / DTO pattern)
    currency: $("f-currency").value.trim().toUpperCase(),
    merchantId: $("f-merchantId").value.trim(),
    merchantCategoryCode: $("f-mcc").value.trim(),
    country: $("f-country").value.trim().toUpperCase(),
    channel: $("f-channel").value,
    category: $("f-category").value,
    occurredAt: Number.isNaN(occurred.getTime()) ? new Date().toISOString() : occurred.toISOString(),
  };
  try {
    const data = await fetchJson("/api/v1/evaluations", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload),
    });
    renderEvaluation(data);
    $("f-externalId").value = newExternalId(); // upstream externalId is unique; avoid idempotent replays on resubmit
    loadFlags(); // a fired flag from this test should appear in panel 1
  } catch (err) {
    const wrap = el("div", null, "error-box");
    wrap.setAttribute("role", "alert");
    wrap.appendChild(el("p", "Evaluation failed: " + err.message));
    box.appendChild(wrap);
  } finally {
    btn.disabled = false;
  }
}

/* ---------------- Panel 4: record outcome (Stage 1) ---------------- */
function renderOutcome(data) {
  const box = $("outcome-result");
  box.replaceChildren();
  const wrap = el("div", null, "result-box");
  wrap.appendChild(el("p",
    `Outcome ${data.outcome} (v${data.version}) · by ${data.recordedBy} via ${data.source} · ${fmtTime(data.recordedAt)} · status ${data.status || "RECORDED"}`));
  if (data.dispositionReason) wrap.appendChild(el("p", "Reason: " + data.dispositionReason));
  box.appendChild(wrap);
}

async function submitOutcome(ev) {
  ev.preventDefault();
  const form = ev.currentTarget;
  if (!form.reportValidity()) return;
  const box = $("outcome-result");
  box.replaceChildren();
  const btn = $("outcome-submit");
  btn.disabled = true;
  const evaluationId = $("o-evaluationId").value.trim();
  try {
    const data = await fetchJson(`/api/v1/fraud/evaluations/${encodeURIComponent(evaluationId)}/outcome`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        outcome: $("o-outcome").value,
        reason: $("o-reason").value.trim() || null,
        source: $("o-source").value.trim().toUpperCase(),
      }),
    });
    renderOutcome(data);
  } catch (err) {
    const wrap = el("div", null, "error-box");
    wrap.setAttribute("role", "alert");
    wrap.appendChild(el("p", "Recording failed: " + err.message));
    box.appendChild(wrap);
  } finally {
    btn.disabled = false;
  }
}

async function loadCurrentOutcome() {
  const box = $("outcome-result");
  box.replaceChildren();
  const evaluationId = $("o-evaluationId").value.trim();
  if (!evaluationId) {
    box.appendChild(el("p", "Enter an evaluation ID first."));
    return;
  }
  try {
    renderOutcome(await fetchJson(`/api/v1/fraud/evaluations/${encodeURIComponent(evaluationId)}/outcome`));
  } catch (err) {
    const wrap = el("div", null, "error-box");
    wrap.setAttribute("role", "alert");
    wrap.appendChild(el("p", "No disposition loaded: " + err.message));
    box.appendChild(wrap);
  }
}


/* ---------------- authentication (OIDC + PKCE, RBAC) ----------------
   The UI is a public client: Authorization Code flow with PKCE against Keycloak.
   Tokens live in sessionStorage only; the server still enforces every scope —
   the gating here is UX, not security. In local (auth-disabled) mode everything
   behaves exactly as before. */
const authState = { enabled: false, issuer: "", clientId: "fraud-ui", accessToken: null, refreshToken: null, idToken: null, username: null, scopes: new Set() };

function b64url(bytes) {
  let s = "";
  bytes.forEach((b) => { s += String.fromCharCode(b); });
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}
function randomB64Url(n) {
  const a = new Uint8Array(n);
  crypto.getRandomValues(a);
  return b64url(a);
}
async function sha256B64Url(text) {
  const buf = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return b64url(new Uint8Array(buf));
}
function jwtPayload(token) {
  try {
    const part = token.split(".")[1].replace(/-/g, "+").replace(/_/g, "/");
    return JSON.parse(atob(part + "=".repeat((4 - (part.length % 4)) % 4)));
  } catch { return {}; }
}
function persistTokens() {
  try {
    sessionStorage.setItem("fraud.auth.tokens", JSON.stringify({
      accessToken: authState.accessToken, refreshToken: authState.refreshToken, idToken: authState.idToken,
    }));
  } catch { /* storage unavailable */ }
}
function clearTokens() {
  authState.accessToken = null; authState.refreshToken = null; authState.idToken = null;
  authState.username = null; authState.scopes = new Set();
  try { sessionStorage.removeItem("fraud.auth.tokens"); } catch { /* ignore */ }
}
function applyTokenResponse(data) {
  if (!data || !data.access_token) return false;
  authState.accessToken = data.access_token;
  if (data.refresh_token) authState.refreshToken = data.refresh_token;
  if (data.id_token) authState.idToken = data.id_token;
  const claims = jwtPayload(authState.accessToken);
  authState.username = claims.preferred_username || claims.sub || null;
  // Scopes come from the scope claim (service clients) and/or realm roles (browser users).
  const fromRoles = ((claims.realm_access || {}).roles || []).filter((r) => String(r).startsWith("fraud:"));
  authState.scopes = new Set([...String(claims.scope || "").split(" ").filter(Boolean), ...fromRoles]);
  persistTokens();
  return true;
}
function tokenExpiringSoon() {
  if (!authState.accessToken) return true;
  const exp = jwtPayload(authState.accessToken).exp;
  return !exp || exp * 1000 - Date.now() < 60_000;
}
async function refreshAccessToken() {
  if (!authState.refreshToken) return false;
  try {
    const res = await fetch(authState.issuer + "/protocol/openid-connect/token", {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({
        grant_type: "refresh_token", client_id: authState.clientId, refresh_token: authState.refreshToken,
      }),
    });
    if (!res.ok) { clearTokens(); return false; }
    const ok = applyTokenResponse(await res.json());
    updateAuthArea(); applyRbac();
    return ok;
  } catch { return false; }
}
async function exchangeCode(code) {
  const verifier = sessionStorage.getItem("fraud.pkce_verifier");
  try {
    const res = await fetch(authState.issuer + "/protocol/openid-connect/token", {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({
        grant_type: "authorization_code", client_id: authState.clientId, code,
        redirect_uri: window.location.origin + "/", code_verifier: verifier || "",
      }),
    });
    if (!res.ok) return false;
    return applyTokenResponse(await res.json());
  } catch { return false; }
}
async function login() {
  const verifier = randomB64Url(48);
  const challenge = await sha256B64Url(verifier);
  try {
    sessionStorage.setItem("fraud.pkce_verifier", verifier);
    sessionStorage.setItem("fraud.pkce_state", "state-" + randomB64Url(12));
  } catch { /* ignore */ }
  const qs = new URLSearchParams({
    client_id: authState.clientId, response_type: "code",
    scope: "openid",
    redirect_uri: window.location.origin + "/",
    code_challenge: challenge, code_challenge_method: "S256",
    state: "state-" + randomB64Url(12),
  });
  window.location.href = authState.issuer + "/protocol/openid-connect/auth?" + qs.toString();
}
function logout() {
  const params = new URLSearchParams({ post_logout_redirect_uri: window.location.origin + "/" });
  if (authState.idToken) params.set("id_token_hint", authState.idToken);
  const url = authState.issuer ? authState.issuer + "/protocol/openid-connect/logout?" + params.toString() : null;
  clearTokens();
  if (url) window.location.href = url; else { updateAuthArea(); applyRbac(); }
}
const canScope = (scope) => !authState.enabled || authState.scopes.has(scope);
function applyRbac() {
  const write = canScope("fraud:write"), admin = canScope("fraud:admin");
  const tx = $("tx-submit"); if (tx) tx.disabled = !write;
  const oc = $("outcome-submit"); if (oc) oc.disabled = !write;
  document.querySelectorAll(".rule-card input, .rule-card select").forEach((elx) => { elx.disabled = !admin; });
}
function updateGate() {
  const gate = $("auth-gate");
  if (gate) gate.hidden = !(authState.enabled && !authState.accessToken);
}

function updateAuthArea() {
  updateGate();
  const area = $("auth-area");
  if (!area) return;
  area.replaceChildren();
  if (!authState.enabled) {
    area.appendChild(el("span", "local mode · auth off", "auth-note"));
    return;
  }
  if (!authState.accessToken) {
    const btn = el("button", "Log in", "btn-auth");
    btn.id = "login-btn";
    btn.type = "button";
    btn.addEventListener("click", login);
    area.appendChild(btn);
    return;
  }
  const chip = el("span", null, "user-chip");
  chip.appendChild(el("span", authState.username || "user", "user-name"));
  for (const s of [...authState.scopes].filter((x) => x.startsWith("fraud:"))) {
    chip.appendChild(el("span", s.replace("fraud:", ""), "scope-badge"));
  }
  area.appendChild(chip);
  const out = el("button", "Log out", "btn-auth btn-secondary");
  out.type = "button";
  out.addEventListener("click", logout);
  area.appendChild(out);
}
async function initAuth() {
  let cfg = null;
  try {
    const res = await fetch("/auth/config");
    if (res.ok) cfg = await res.json();
  } catch { /* offline/static preview */ }
  if (!cfg || !cfg.authEnabled) {
    authState.enabled = false;
    updateAuthArea();
    applyRbac();
    return;
  }
  authState.enabled = true;
  authState.issuer = String(cfg.issuer || "").replace(/\/+$/, "");
  authState.clientId = cfg.clientId || "fraud-ui";
  try {
    const stored = JSON.parse(sessionStorage.getItem("fraud.auth.tokens") || "null");
    if (stored && stored.accessToken) {
      authState.accessToken = stored.accessToken;
      authState.refreshToken = stored.refreshToken;
      authState.idToken = stored.idToken;
      const claims = jwtPayload(stored.accessToken);
      authState.username = claims.preferred_username || claims.sub || null;
      const storedRoles = ((claims.realm_access || {}).roles || []).filter((r) => String(r).startsWith("fraud:"));
      authState.scopes = new Set([...String(claims.scope || "").split(" ").filter(Boolean), ...storedRoles]);
    }
  } catch { /* ignore */ }
  const params = new URLSearchParams(window.location.search);
  if (params.get("code")) {
    await exchangeCode(params.get("code"));
    try { history.replaceState({}, "", window.location.pathname + window.location.hash); } catch { /* ignore */ }
  } else if (authState.accessToken && tokenExpiringSoon() && authState.refreshToken) {
    await refreshAccessToken();
  }
  updateAuthArea();
  applyRbac();
}

/* ---------------- view switching (Dashboard <-> Detection Lab) ---------------- */
const VIEW_IDS = { dashboard: "dashboard-view", lab: "lab", ai: "ai-view", arch: "arch-view" };
const NAV_IDS = { dashboard: "nav-dash", lab: "nav-lab", ai: "nav-ai", arch: "nav-arch" };

function showView(name) {
  const view = VIEW_IDS[name] ? name : "dashboard";
  for (const [key, id] of Object.entries(VIEW_IDS)) $(id).hidden = key !== view;
  for (const [key, id] of Object.entries(NAV_IDS)) {
    const b = $(id);
    if (b) {
      const active = key === view;
      b.classList.toggle("is-active", active);
      b.setAttribute("aria-pressed", String(active));
    }
  }
  try { history.replaceState(null, "", view === "dashboard" ? window.location.pathname : "#" + view); } catch { /* file:// etc */ }
  window.dispatchEvent(new CustomEvent("viewshown", { detail: { view } }));
}

/* ---------------- init ---------------- */
$("gate-login").addEventListener("click", login);
$("nav-dash").addEventListener("click", () => showView("dashboard"));
$("nav-lab").addEventListener("click", () => showView("lab"));
$("nav-ai").addEventListener("click", () => showView("ai"));
$("nav-arch").addEventListener("click", () => showView("arch"));
{
  const h = window.location.hash.slice(1);
  const initial = h === "architecture" ? "arch" : h;
  if (VIEW_IDS[initial]) showView(initial);
}
$("f-externalId").value = newExternalId();
$("f-occurredAt").value = defaultOccurredAt();
$("tx-form").addEventListener("submit", submitTransaction);
$("outcome-form").addEventListener("submit", submitOutcome);
$("outcome-load").addEventListener("click", loadCurrentOutcome);
$("flags-next").addEventListener("click", goNextPage);
$("flags-prev").addEventListener("click", goPrevPage);
$("flags-pagesize").addEventListener("change", (e) => {
  flagsPaging.pageSize = parseInt(e.target.value, 10) || 25;
  flagsPaging.pageIndex = 0;
  flagsPaging.cursors = [null];
  loadFlags();
});
function tickClock() { const c = $("clock"); if (c) c.textContent = new Date().toLocaleTimeString(); }
tickClock();
setInterval(tickClock, 1000);
initAuth().catch(() => { /* auth discovery is best-effort in local preview */ }).finally(() => { loadFlags(); loadRules(); });
setInterval(loadFlags, 3000);
