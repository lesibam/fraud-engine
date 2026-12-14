# How fraud detection works — a plain-English guide

*For customers, support teams, managers, and anyone who has ever wondered
"why was my card stopped?" No technical background needed.*

## The short version

Every time money moves — a card payment, a transfer, a cash withdrawal — a set of
**checks** runs automatically, in less than a blink. Each check is looking for a
specific *pattern* that is common in fraud but rare in everyday spending. If a check
spots its pattern, it adds **risk points** and writes down exactly what it saw and why.

At the end, the points are added up:

| Total points | What happens | What it feels like |
|---|---|---|
| **Under 30** | **Allow** — the payment goes through | Nothing. You never notice. |
| **30–69** | **Review** — a person (or an extra check) looks closer before it proceeds | "Please confirm…" or a short delay |
| **70 or more** | **Block** — the payment is stopped | Card declined |

**Points are not a verdict.** A high score means "this looks unusual", not "this is fraud".
Plenty of honest purchases look unusual — that's why the middle band goes to a human,
and why recording what actually happened afterwards (was it genuine?) matters so much.

## The eight checks, one by one

### 1. Big purchase check — *"that's a lot for one payment"*
If a single payment is bigger than a set limit for that currency
(for example, more than R25,000), this check fires.
**Why:** fraudsters often drain an account in one big purchase.
**Everyday example:** you buy a car with your card. The check fires — that's expected.
On its own it doesn't block anything; it just adds caution points.

### 2. Fast repeated payments — *"trying again and again"*
More than 5 payments within 10 minutes (the limit can be tuned).
**Why:** criminals test stolen cards with rapid small purchases, or hammer a card
that keeps being declined.
**Everyday example:** a card reader glitching and charging you 7 times in a minute
looks exactly like this — which is why this alone only adds a moderate number of points.

### 3. Fast spending — *"a lot of money, very quickly"*
If everything spent in the last hour adds up to more than a set ceiling (R50,000),
this fires.
**Why:** it catches the "empty the account before anyone notices" pattern even when
each individual payment is ordinary.

### 4. Impossible travel — *"in two places at once"*
If your card is used in one country and then another very soon afterwards —
too soon for a plane — this fires strongly.
**Why:** your physical card can't be in two places; one of those uses is almost
certainly someone else.
**Exceptions:** nearby countries people move between often (South Africa, Lesotho,
Eswatini) are exempt, to avoid punishing normal cross-border life.
**Everyday example:** you shop in Johannesburg at coffee time and again in London
20 minutes later. One of those isn't you.

### 5. Spending spike — *"way above your normal"*
The system learns what you *usually* spend (your typical middle amount — not your
biggest month ever). If a payment is more than **8 times** your usual, this fires.
**Why:** it adapts to each person. R5,000 is shop-till money for one customer and
a once-a-year purchase for another.
**Safeguard:** if there isn't enough history to know what's normal for you (fewer
than 10 past payments), this check stays silent rather than guessing.

### 6. New shop, big spend — *"first time here, and it's expensive"*
Your first-ever payment to a merchant, above R5,000.
**Why:** fraudsters often use a brand-new merchant (or a compromised one) for a
first big blow-out purchase with a stolen card.
**Everyday example:** your first big appliance purchase at a new store. The check
fires, adds a few points, and usually nothing more happens.

### 7. Blocklist — *"this place is on the never list"*
Some merchants, countries, and business types are blocked outright — for example
certain high-risk countries, or gambling-category codes.
**Why:** these are so strongly associated with fraud (or sanctions) that the decision
is made in advance, not per-transaction.
This is the strongest check: it adds the most points and often blocks on its own.
**Mandatory control (AUD-02):** when the blocklist check is in ACTIVE mode, a hit
forces **Block regardless of the total score** — list hits are pre-decided controls
(e.g. sanctions-grade entries), not points to be outweighed. In SHADOW mode it only
adds points, like every other check. The list of mandatory-block rules is
configurable (`fraud.engine.decision.mandatory-block-rule-ids`, default: blocklist).

### 8. Structuring — *"just under the line, again and again"*
Repeated payments kept deliberately just below R25,000 (within 10% of that line).
**Why:** criminals split large amounts into chunks just under reporting thresholds
to avoid attracting attention. One payment at R24,000 is innocent; four in a day
is a pattern.
**Everyday example:** a business that genuinely invoices R24,000 repeatedly will
trip this — again, points first, human judgement after.

## How the points add up (policy, AUD-06)

- **Lone weak signals allow.** A burst of small payments (velocity-count, 25 points)
  or a first big purchase at a new shop (new-merchant, 20 points) on their own stay
  under the 30-point review line and are **allowed**. That is deliberate: either
  pattern alone is common in honest behaviour (busy shopping days, new stores), so
  the system waits for corroboration — a second signal, a big amount, a blocklist
  hit — before asking a human to look.
- **No repeat nagging.** Once a check has flagged a customer, the same check does
  not raise a fresh alert for the same customer again within one hour (configurable
  cooldown). The payment is still evaluated and recorded; only the duplicate alert
  is suppressed, so a burst produces one alert, not fifty.

## Putting it together: one story

Mrs Dlamini buys groceries for R480 (**nothing fires → Allow**, silently).

Later that day her card is used online overseas for R31,000 of electronics,
then three more times within minutes, each just under R25,000, in a blocked country.

- Big purchase check fires (+35)
- Fast repeated payments fires (+25)
- Structuring fires (+40)
- Blocklist fires (+60)

Points cap at 100 → **Block**. Every check has written down *what it saw*
("7 transactions in 10 minutes, limit is 5"), so a reviewer — or Mrs Dlamini
herself, on the phone — can see exactly why, and the bank can release or confirm
the block with the facts in hand. If it turns out she really was travelling and
shopping, someone records the outcome as **Legitimate**; if it was fraud, as
**Confirmed fraud**. Those recorded outcomes are gold: they teach the system
which patterns were real danger and which were false alarms, so thresholds can
be tuned over time to bother honest customers less while catching more fraud.

## "Shadow mode": testing new checks safely

Before a new check (or a retuned one) is allowed to affect real payments, it can
run in **shadow mode**: it watches, records what it *would* have done, but
changes nothing. Amounts of real false alarms become visible before a single
customer is inconvenienced. Only when the shadow data looks good is it switched
on for real. Anything can also be switched off again instantly — no reprogramming
or restarting needed.

## Good to know

- **A decline is not an accusation.** Most reviews end with the payment going
  through. The system is built to ask questions, not to judge.
- **Every decision can be explained.** For any blocked or reviewed payment there
  is a list of which checks fired, what values they compared, and how many
  points each added.
- **Settings can be tuned.** Limits like "5 payments in 10 minutes" or "R25,000"
  are dials, not laws of physics. They are adjusted as fraud patterns change —
  ideally based on the recorded outcomes, not hunches.
- **History matters, privacy-protected.** Checks 2–6 and 8 look at your past
  payments to know what "normal" looks like for you. That history is only loaded
  for the current check, only looking backwards from the payment in question,
  and the checks themselves are automatic rules — no human reads your statement
  unless a payment lands in review.

*Technical readers: the precise definitions, thresholds, scores and data model
live in the [README](../README.md) rule table and the [design records](adr/); this
guide deliberately describes behaviour, not implementation.*
