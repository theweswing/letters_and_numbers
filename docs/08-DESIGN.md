# 08 — Design Direction

**Open [`mockups/design-directions.html`](./mockups/design-directions.html) in a browser.**
It has a direction switcher (A/B/C) and a light/dark toggle, showing the three screens that
matter: Letters in play, Numbers in play, and the Letters results screen.

The direction is **not yet chosen** — see §4. This document exists so that whichever one wins
can be turned into Tailwind tokens without a second round of guesswork.

---

## 1. Brief

Lightweight, light-first, generously rounded, with a proper dark mode. Concretely:

- **Light-first.** The default is a light ground; dark mode is a genuine alternative, not a
  filter over the light palette. Both are designed, both are tested.
- **Lightweight in every sense.** Visually calm, and technically small — no component
  library, no icon font, no web fonts unless one is deliberately chosen. Target < 60 KB of
  CSS + JS gzipped for the shell. The prototype shipped MUI + Chart.js + styled-components
  for what is, structurally, nine squares and a countdown.
- **Rounded.** Nothing sharp anywhere. Radii range from 13px (direction C) to 26px
  (direction B), and the tiles are the most rounded element on the screen.
- **One accent per game.** Letters and Numbers get distinct accent hues so a player always
  knows which game they're in without reading a word.
- **The tiles are the product.** Everything else — chrome, buttons, stats — recedes.

---

## 2. The three directions

All three share identical HTML. Only custom properties change, which is the point: the
component structure is direction-independent, so choosing late costs nothing.

### A · Paper

Warm cream ground, ivory tiles with a soft lift, serif faces for letters and numerals.
Terracotta accent for Letters, sage for Numbers. Radii 16–20px, gentle warm shadows.

Calm and grown-up. Reads like a well-set crossword; the serif makes the tiles feel like
physical objects, which suits a game about arranging things. The warmest and least
"app-like" of the three. Best fit if the audience skews toward the NYT-Games crowd.

Risk: warm cream is the hardest ground to get right in dark mode, and serifs at small sizes
need care on low-DPI screens.

### B · Pill

Cool white-blue ground, large squircle tiles, completely flat — thick soft borders, zero
shadows. Indigo for Letters, mint for Numbers. Radii 22–26px, heavy sans.

The most playful and the most obviously mobile-first. Big tap targets fall out of the style
rather than being bolted on. Flat means nothing to tune across modes, so dark mode is the
easiest of the three to get right.

Risk: chunky can read as juvenile, and the large radii cost usable area inside each tile —
a 9-letter word in the entry row gets tight on a small phone.

### C · Card

Near-white with hairline borders and layered cards. Tightest radii (13–16px), most
whitespace, rounded-sans face. Amber for Letters, teal for Numbers.

The most product-like. Has the most headroom for the results screen — histograms, word
lists, streak history and archive all sit naturally in a card system, and this is the
direction that will still look right when there are five stats modules instead of three.

Risk: the most generic. Without the accent colours doing real work it could be any SaaS
dashboard.

---

## 3. What's fixed regardless of direction

These are decided, and apply to whichever direction wins:

- **Type scale:** tiles 24px, target numeral 52px, results word 34px, body 14–15px, labels
  11–12px uppercase with wide tracking. Never below 11px.
- **Tabular numerals everywhere numbers change** — the timer, the target, the step list, all
  stats. Proportional digits make a countdown jitter, which is maddening.
- **Tile grid:** Letters is 5 columns (5 + 4), Numbers is 3 columns (3 + 3) with derived
  tiles appended in the accent colour so a player can always tell an original tile from one
  they made.
- **Used tiles fade, they don't vanish.** Removing a tile shifts the grid and destroys the
  spatial memory a player builds during the round.
- **Two buttons maximum** in the action row: one destructive-ish (Clear / Undo), one primary
  (Lock in). Reset, rules, and settings live behind the header.
- **The timer is a chip, not a bar.** A depleting bar reads as pressure the whole minute; a
  number is calmer and more precise. It shifts to the accent colour under 10 seconds — a
  colour change, not a flash, and it respects `prefers-reduced-motion`.
- **Dark mode is a toggle plus `prefers-color-scheme`**, persisted per device. Never
  inferred from time of day.
- **Motion budget:** tile press 120ms scale, reveal stagger 40ms per tile, histogram grow
  300ms. Everything else is instant. All of it disabled under `prefers-reduced-motion`.

## 3.1 Accessibility constraints that shape the visuals

Not a polish pass — these change what the design can be, so they're recorded here:

- Every tap target ≥ 44×44px. The tiles are far larger; the operand row is the tight one.
- Contrast ≥ 4.5:1 for text, ≥ 3:1 for the tile borders that carry state.
- **State is never colour alone.** A used tile is faded *and* non-interactive; a derived
  number tile has a distinct border *and* a different shape treatment; the player's own
  histogram bar is highlighted *and* its axis label is marked.
- Focus rings are visible and never removed. Both games must be completable with a keyboard
  alone.
- The timer is announced by an ARIA live region at 30s, 10s, and 5s — not on every tick.

---

## 4. Choosing

Pick one before M3 begins. The chosen direction's custom properties become the Tailwind
theme in `frontend/src/styles/theme.css`, and the mockup file stays in the repo as the
reference for what "done" looks like.

If undecided, **C · Card** is the safest default — it has the most room for the stats
surfaces that arrive in M4 and the lowest risk of aging badly. **A · Paper** is the most
distinctive and the most likely to be remembered. **B · Pill** is the best pure phone
experience.

A hybrid is legitimate: A's warmth with C's card structure is a coherent fourth option, and
because the markup is shared, testing it is a matter of editing one block of custom
properties.
