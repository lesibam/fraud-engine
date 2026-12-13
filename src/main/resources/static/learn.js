"use strict";
/* Detection Lab — interactive explainer (vanilla JS, no dependencies).
   Mirrors the seeded rule defaults client-side for teaching only; the engine
   remains the source of truth. Rule copy mirrors docs/rules-guide.md. */

const LAB_RULES = [
  {
    id: "amount-threshold",
    whyFraud: "Stolen cards are often maxed out in one big purchase before the owner notices or the card is cancelled.",
    innocent: "Cars, furniture, tuition, weddings — big legitimate purchases happen every day.", name: "amount-threshold", nick: "the big purchase check",
    points: 35, severity: "HIGH",
    analogy: "A till alarm for unusually large single payments.",
    looksFor: "One payment bigger than the limit for its currency (R25,000 for ZAR here).",
    example: "You buy a car with your card — this fires, which is expected; alone it never blocks.",
    evaluate: (s) => s.amount > 25000
      ? `Amount R${fmtZar(s.amount)} exceeds the R25,000 limit.` : null,
  },
  {
    id: "velocity-count",
    whyFraud: "Testing whether a stolen card still works, or hammering it before it's cancelled.",
    innocent: "A glitchy terminal, a retried payment, or a family sharing one card.", name: "velocity-count", nick: "trying again and again",
    points: 25, severity: "MEDIUM",
    analogy: "A card being tapped over and over in a short burst — a classic stolen-card test pattern.",
    looksFor: "More than 5 payments within 10 minutes.",
    example: "A glitchy card reader charging you 7 times in a minute looks exactly like this.",
    evaluate: (s) => s.payments10 > 5
      ? `${s.payments10} payments in 10 minutes, limit is 5.` : null,
  },
  {
    id: "velocity-amount",
    whyFraud: "Draining an account fast, splitting into smaller payments that attract less scrutiny.",
    innocent: "Moving house, holiday spending, or a big day of paying bills.", name: "velocity-amount", nick: "a lot of money, very quickly",
    points: 30, severity: "HIGH",
    analogy: "Emptying the account before anyone notices, even if each payment looks ordinary.",
    looksFor: "Everything spent in the last hour adding up to more than R50,000.",
    example: "Ten R6,000 purchases in twenty minutes.",
    evaluate: (s) => s.spendHour > 50000
      ? `R${fmtZar(s.spendHour)} in one hour exceeds the R50,000 limit.` : null,
  },
  {
    id: "impossible-travel",
    whyFraud: "The real card and a clone are being used in different countries at the same time.",
    innocent: "A spouse travelling with a supplementary card, or a merchant processing abroad.", name: "impossible-travel", nick: "in two places at once",
    points: 45, severity: "CRITICAL",
    analogy: "Your card used in South Africa, then overseas minutes later — no plane flies that fast.",
    looksFor: "Country changes faster than feasible travel time (under 2 hours here). Nearby countries (ZA/LS/SZ) are exempt.",
    example: "Coffee in Johannesburg, shopping in London 20 minutes later. One of those isn't you.",
    evaluate: (s) => s.prevAbroad && s.country !== "ZA" && s.country !== "LS"
      ? `Country changed ZA -> ${s.country} almost immediately.` : null,
  },
  {
    id: "spending-spike",
    whyFraud: "A whale purchase made with someone else's money, far outside the victim's normal pattern.",
    innocent: "Once-a-year spending: holidays, annual premiums, a new phone for the family.", name: "spending-spike", nick: "way above your normal",
    points: 30, severity: "HIGH",
    analogy: "Eight times your usual spending, judged against your own habits — not anyone else's.",
    looksFor: "Payment more than 8× your typical (median) amount, once enough history exists to know what's normal.",
    example: "R5,000 is everyday money for one person and a once-a-year purchase for another.",
    evaluate: (s) => s.history && s.multiple > 8
      ? `This is ${trimNum(s.multiple)}× your usual spending (limit 8×).` : null,
  },
  {
    id: "new-merchant-high-value",
    whyFraud: "A first blow-out purchase at a shop the victim has never used — often a compromised or fake merchant.",
    innocent: "Your first big buy at a new store, or a retailer's preferred partner.", name: "new-merchant-high-value", nick: "first time here, and it's expensive",
    points: 20, severity: "MEDIUM",
    analogy: "A first-ever big purchase at a brand-new shop — fraudsters love a clean first blow-out.",
    looksFor: "First payment to this merchant, above R5,000.",
    example: "Your first big appliance purchase at a new store. Usually nothing more happens.",
    evaluate: (s) => s.newMerchant && s.amount >= 5000
      ? `First payment to this merchant and it is R${fmtZar(s.amount)}.` : null,
  },
  {
    id: "blocklist",
    whyFraud: "These merchants, countries and categories are linked to fraud or sanctions at rates far above ordinary commerce.",
    innocent: "Rarely innocent at transaction level — but miscategorised merchants do occur, which is why review/appeal exists.", name: "blocklist", nick: "on the never list",
    points: 60, severity: "CRITICAL",
    analogy: "Some places and categories are blocked in advance — no per-transaction judgement needed.",
    looksFor: "Merchant, country (e.g. KP), or business category (e.g. gambling MCC 7995) on the blocklist.",
    example: "A payment in North Korea never goes through, regardless of amount.",
    evaluate: (s) => s.country === "KP"
      ? `Country KP is blocklisted.` : null,
  },
  {
    id: "structuring",
    whyFraud: "Deliberately splitting money to stay under reporting thresholds so the activity looks unremarkable.",
    innocent: "A small business that genuinely bills just under R25,000 again and again.", name: "structuring", nick: "just under the line, again and again",
    points: 40, severity: "HIGH",
    analogy: "Splitting money into chunks just below R25,000 to dodge reporting — one is innocent, a pattern isn't.",
    looksFor: "3 or more payments within 10% under the R25,000 threshold.",
    example: "Three R24,000 payments in a day. A business invoicing R24,000 repeatedly trips this too.",
    evaluate: (s) => s.justUnder >= 3
      ? `${s.justUnder} payments just under R25,000.` : null,
  },
];

function fmtZar(n) {
  return Math.round(n).toLocaleString("en-ZA");
}
function trimNum(n) {
  return Number.isInteger(n) ? String(n) : String(Math.round(n * 10) / 10);
}

const labState = () => ({
  amount: Number($("lab-amount").value),
  payments10: Number($("lab-payments10").value),
  spendHour: Number($("lab-spendhour").value),
  multiple: Number($("lab-multiple").value),
  country: $("lab-country").value,
  history: $("lab-history").checked,
  newMerchant: $("lab-newmerchant").checked,
  prevAbroad: $("lab-prevabroad").checked,
  justUnder: Number($("lab-justunder").value),
});

const expandedLab = new Set(["amount-threshold"]);

function buildLabRules() {
  const ul = $("lab-rules");
  ul.replaceChildren();
  for (const rule of LAB_RULES) {
    const li = document.createElement("li");
    li.className = "lab-rule is-dim";
    li.id = "lab-rule-" + rule.id;
    const head = document.createElement("button");
    head.type = "button";
    head.className = "lab-rule-head";
    head.setAttribute("aria-expanded", String(expandedLab.has(rule.id)));
    head.innerHTML = "";
    const dot = document.createElement("span"); dot.className = "lab-rule-dot"; dot.setAttribute("aria-hidden", "true");
    const name = document.createElement("span"); name.className = "lab-rule-name"; name.textContent = rule.name;
    const nick = document.createElement("span"); nick.className = "lab-rule-nick"; nick.textContent = "— " + rule.nick;
    const points = document.createElement("span"); points.className = "lab-rule-points"; points.id = "lab-points-" + rule.id;
    points.textContent = rule.severity === "CRITICAL" ? `${rule.points} pts` : "";
    head.append(dot, name, nick, points);
    const detail = document.createElement("div");
    detail.className = "lab-rule-detail";
    detail.hidden = !expandedLab.has(rule.id);
    const why = document.createElement("p"); why.className = "why"; why.textContent = rule.analogy;
    const looks = document.createElement("p"); looks.textContent = "Looks for: " + rule.looksFor;
    const ex = document.createElement("p"); ex.textContent = "Example: " + rule.example;
    const wf = document.createElement("p"); wf.className = "fraud-why"; wf.textContent = "Why fraudsters do this: " + rule.whyFraud;
    const inn = document.createElement("p"); inn.className = "innocent";
    const innLabel = document.createElement("em"); innLabel.textContent = "Common innocent reasons: ";
    inn.append(innLabel, document.createTextNode(rule.innocent));
    detail.append(why, looks, ex, wf, inn);
    if (rule.id === "impossible-travel") {
      const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
      const wrap = document.createElement("div");
      wrap.innerHTML = `<svg class="travel-arc" viewBox="0 0 320 92" role="img" aria-label="Animated route from South Africa to the United States — far too fast for a plane">
        <path class="arc-path" d="M 28 72 Q 160 -18 292 52" fill="none"/>
        <circle cx="28" cy="72" r="4.5" class="arc-node"/>
        <circle cx="292" cy="52" r="4.5" class="arc-node arc-node-end"/>
        <text x="28" y="90" text-anchor="middle" class="arc-label">ZA</text>
        <text x="292" y="36" text-anchor="middle" class="arc-label">US</text>
        ${reducedMotion
          ? '<circle cx="292" cy="52" r="4" class="arc-plane"/>'
          : '<circle r="4" class="arc-plane"><animateMotion dur="3s" repeatCount="indefinite" path="M 28 72 Q 160 -18 292 52"/></circle>'}
      </svg>`;
      detail.prepend(wrap);
    }
    head.addEventListener("click", () => {
      const open = expandedLab.has(rule.id);
      if (open) expandedLab.delete(rule.id); else expandedLab.add(rule.id);
      detail.hidden = open;
      head.setAttribute("aria-expanded", String(!open));
    });
    li.append(head, detail);
    ul.appendChild(li);
  }
}

function renderLab() {
  const s = labState();
  // output labels
  $("lab-amount-out").textContent = "R" + fmtZar(s.amount);
  $("lab-payments10-out").textContent = String(s.payments10);
  $("lab-spendhour-out").textContent = "R" + fmtZar(s.spendHour);
  $("lab-multiple-out").textContent = "×" + trimNum(s.multiple);
  $("lab-justunder-out").textContent = String(s.justUnder);

  let total = 0;
  for (const rule of LAB_RULES) {
    const li = $("lab-rule-" + rule.id);
    const pts = $("lab-points-" + rule.id);
    let reason = null;
    try { reason = rule.evaluate(s); } catch { reason = null; }
    // reasons already carry the plain-English sentence for the fired state; keep them
    // in the points label so the list doubles as the live explanation.
    if (reason) {
      total += rule.points;
      li.classList.remove("is-dim");
      li.classList.add("is-fired");
      li.classList.toggle("is-critical", rule.severity === "CRITICAL");
      pts.textContent = `+${rule.points} · ${reason}`;
    } else {
      li.classList.add("is-dim");
      li.classList.remove("is-fired", "is-critical");
      pts.textContent = rule.severity === "CRITICAL" ? `${rule.points} pts` : "";
    }
  }
  total = Math.min(100, total);
  $("lab-score").textContent = String(total);
  $("lab-fill").style.width = total + "%";
  const gauge = $("lab-gauge");
  gauge.setAttribute("aria-valuenow", String(total));
  const decision = $("lab-decision");
  const label = total >= 70 ? "BLOCK" : total >= 30 ? "REVIEW" : "ALLOW";
  decision.textContent = label;
  decision.className = "lab-decision " + (label === "BLOCK" ? "lab-block" : label === "REVIEW" ? "lab-review" : "lab-allow");
}

function setLabControls(patch) {
  const apply = (id, value, checkbox) => {
    const elx = $(id);
    if (!elx) return;
    if (checkbox) elx.checked = !!value; else elx.value = String(value);
  };
  if (patch.amount !== undefined) apply("lab-amount", patch.amount);
  if (patch.payments10 !== undefined) apply("lab-payments10", patch.payments10);
  if (patch.spendHour !== undefined) apply("lab-spendhour", patch.spendHour);
  if (patch.multiple !== undefined) apply("lab-multiple", patch.multiple);
  if (patch.country !== undefined) apply("lab-country", patch.country);
  if (patch.history !== undefined) apply("lab-history", patch.history, true);
  if (patch.newMerchant !== undefined) apply("lab-newmerchant", patch.newMerchant, true);
  if (patch.prevAbroad !== undefined) apply("lab-prevabroad", patch.prevAbroad, true);
  if (patch.justUnder !== undefined) apply("lab-justunder", patch.justUnder);
  renderLab();
}

const sleepMs = (ms) => new Promise((r) => setTimeout(r, ms));

async function playStory() {
  const btn = $("lab-play");
  const story = $("lab-story");
  const reduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  const wait = reduced ? 60 : 1400;
  btn.disabled = true;
  try {
    story.textContent = "Meet Mrs Dlamini. First, her weekly groceries…";
    setLabControls({ amount: 480, payments10: 1, spendHour: 480, multiple: 1, country: "ZA", history: true, newMerchant: false, prevAbroad: false, justUnder: 0 });
    await sleepMs(wait);
    story.textContent = "Nothing fires — payment allowed, silently. Now suppose her card is stolen that evening…";
    await sleepMs(wait);
    setLabControls({ amount: 31000, payments10: 2, spendHour: 31500, multiple: 12, country: "US", newMerchant: true, prevAbroad: true });
    await sleepMs(wait);
    story.textContent = "Big purchase + impossible travel + spending spike + new merchant — points pile up. Then three more payments just under R25,000, from a blocklisted country…";
    await sleepMs(wait);
    setLabControls({ amount: 24000, payments10: 8, spendHour: 80000, country: "KP", justUnder: 3 });
    await sleepMs(wait);
    story.textContent = "Blocked — and every check wrote down exactly what it saw, so a reviewer can explain the decision in one sentence. Try the controls yourself now.";
  } finally {
    btn.disabled = false;
  }
}

/* init (script is deferred, DOM is ready) */
buildLabRules();
for (const id of ["lab-amount", "lab-payments10", "lab-spendhour", "lab-multiple", "lab-justunder"]) {
  $(id).addEventListener("input", renderLab);
}
for (const id of ["lab-country", "lab-history", "lab-newmerchant", "lab-prevabroad"]) {
  $(id).addEventListener("change", renderLab);
}
$("lab-play").addEventListener("click", playStory);
renderLab();

/* ---------------- AI & ML view: stage explorer + live config status ---------------- */

const AI_STAGES = [
  {
    title: "1 · A payment arrives",
    paragraphs: [
      "Every payment — card, transfer, withdrawal — arrives with its own timestamp: when it actually happened, not when the computer got around to processing it.",
      "That event time is the one clock the whole system uses. A payment that arrives late is still judged as of when it occurred, so re-running history later gives exactly the same answer as the first time.",
    ],
    bullets: [],
  },
  {
    title: "2 · The rules check it (always on)",
    paragraphs: [
      "Eight deterministic checks — the ones in the Detection Lab above — each add risk points and write a one-sentence reason with the evidence values it compared.",
      "This layer needs no AI and works identically with every AI feature switched off. A hard rules block can never be talked out of by a model later.",
    ],
    bullets: ["Under 30 points → ALLOW", "30–69 points → REVIEW (a human takes a closer look)", "70+ points → BLOCK"],
  },
  {
    title: "3 · A feature snapshot is taken",
    paragraphs: [
      "For the optional ML model, about a dozen numbers describe this payment against the customer's own history: amount vs their usual spending, payments in the last hour, first-time merchant, country change, device novelty, and the rule score itself.",
      "The snapshot is frozen and stored with the evaluation. It is what makes decisions auditable later — and what becomes training data once outcomes are known. Numbers that can't be computed (e.g. no history yet) are left out, never guessed.",
    ],
    bullets: [],
  },
  {
    title: "4 · The ML model scores it (optional)",
    paragraphs: [
      "A gradient-boosting model, trained offline in Python on thousands of past payments whose outcomes are known (confirmed fraud vs legitimate). It answers one question: given this snapshot, how likely is fraud? — a probability between 0 and 1, on a completely different scale from rule points.",
      "In SHADOW mode that score is recorded but changes nothing. In ACTIVE mode it may only adjust payments already in the REVIEW band, and only above a confidence threshold. If the model is unavailable or too slow, the engine simply falls back to rules-only.",
    ],
    bullets: ["SHADOW = measure first, trust later", "ACTIVE never overrides a hard rule block", "Fail-open: a broken model never breaks payments"],
  },
  {
    title: "5 · Decision + audit trail",
    paragraphs: [
      "The final decision (ALLOW / REVIEW / BLOCK) is stored with every reason, the feature snapshot, and the exact versions that produced it: ruleset, feature schema, model, and configuration.",
      "Later, analysts record what actually happened — confirmed fraud, legitimate, or inconclusive. Those outcomes close the loop: they measure the rules, measure the model in shadow, and become the training labels for the next model version.",
    ],
    bullets: ["Any past decision can be reconstructed exactly (replay)", "Outcomes are append-only — corrections keep the original on record"],
  },
];

function selectAiStage(index) {
  const stage = AI_STAGES[index];
  if (!stage) return;
  document.querySelectorAll(".ai-stage-btn").forEach((btn, i) => {
    const active = i === index;
    btn.classList.toggle("is-active", active);
    btn.setAttribute("aria-selected", String(active));
  });
  $("ai-stage-title").textContent = stage.title;
  const body = $("ai-stage-body");
  body.replaceChildren();
  for (const text of stage.paragraphs) {
    const p = document.createElement("p");
    p.textContent = text;
    body.appendChild(p);
  }
  if (stage.bullets.length) {
    const ul = document.createElement("ul");
    for (const b of stage.bullets) {
      const li = document.createElement("li");
      li.textContent = b;
      ul.appendChild(li);
    }
    body.appendChild(ul);
  }
}

async function refreshAiStatus() {
  const elx = $("ai-mode-current");
  if (!elx) return;
  try {
    const cfg = await fetchJson("/api/v1/admin/ai-config");
    const ml = cfg.mlEnabled
      ? `ML ${cfg.mlMode} (model ${cfg.modelVersion}, config v${cfg.scoringConfigurationVersion})`
      : "ML OFF";
    const analyst = cfg.analystEnabled ? "analyst copilot ON" : "analyst copilot OFF";
    elx.textContent = `Right now on this instance: ${ml} · ${analyst} · features ${cfg.featureSchemaVersion}`;
  } catch (err) {
    elx.textContent = "Could not load AI configuration: " + err.message;
  }
}

document.querySelectorAll(".ai-stage-btn").forEach((btn) => {
  btn.addEventListener("click", () => selectAiStage(Number(btn.dataset.stage)));
});
window.addEventListener("viewshown", (e) => {
  if (e.detail && e.detail.view === "ai") refreshAiStatus();
});
selectAiStage(0);
refreshAiStatus();
