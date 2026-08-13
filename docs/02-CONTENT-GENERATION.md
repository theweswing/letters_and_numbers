# 02 — Content Generation

This is the technically interesting part of the project and the highest-risk milestone.
Build it **first** — everything else depends on having puzzle content, and both algorithms
below have been prototyped and validated against real data (see §6).

Content is generated **offline** by the `generator` module and seeded into the database.
Nothing here runs at request time. That is what keeps the hosting bill at ~$13/month.

---

## 1. Word list ingestion

### 1.1 Sources

| Purpose | Source | Size | Licence |
|---|---|---|---|
| **Validation list** — what counts as a word | [ENABLE](https://github.com/dolph/dictionary/blob/master/enable1.txt) (`enable1.txt`) | 172,823 | Public domain |
| **Commonality list** — gates which words can be *the nine* | [`popular.txt`](https://github.com/dolph/dictionary/blob/master/popular.txt) from the same repo, or a frequency-ranked list | 25,322 | Public domain |
| **Definitions** (optional, results screen only) | `api.dictionaryapi.dev` | — | Free |

Do **not** use TWL06, SOWPODS, or Collins — those are copyrighted Scrabble lexica.
Do **not** continue parsing `oxford_english_dictionary.txt`; see §5.

### 1.2 Ingest rules

```
lowercase → strip → reject if not /^[a-z]{2,9}$/ → dedupe → sort
```

That's the whole pipeline. ENABLE is already clean, which is precisely why we're switching
to it — the prototype spent ~200 lines of fragile parsing on the OED text to produce a
worse list.

Ship the list as a resource in `generator/src/main/resources/wordlists/` and record its
SHA-256 in the generated seed metadata. If the list changes, previously generated sets could
become inconsistent with validation, so the checksum is how we detect that.

**Word counts after filtering to lengths 2–9: 105,241 words, 89,973 distinct signatures.**

---

## 2. Letter set generation

### 2.1 The key insight

The prototype generated random 9-letter draws and then scanned the entire dictionary to see
whether the draw happened to contain words of every length. Most draws fail, and each
attempt costs a full dictionary scan — O(candidates × 105k), with the whole thing running
inside a recursive retry.

Invert it. **Every valid letter set is, by definition, the multiset of letters of some
9-letter word.** So don't sample the space of letter draws; enumerate the space of 9-letter
words. Every candidate is then guaranteed to have a nine before you do any work at all.

### 2.2 Algorithm

```
signature(word) := the word's letters sorted alphabetically
                   "darkens" -> "adeknrs"   (7 chars)
                   "abasement" -> "aabeemnst" (9 chars)
```

**Step 1 — Build the signature index.** One pass over the word list.

```java
Map<String, List<String>> bySignature;   // 89,973 entries
```

**Step 2 — Candidate sets = the 9-character signatures.** There are **23,396** of them.
Anagram groups collapse automatically (`abasement` and `entamebas` share `aabeemnst`, so
that set is considered once and has two nines).

**Step 3 — For each candidate, find its words by enumerating sub-multisets.**

This is the part that makes it fast. Rather than testing all 105k words against the
candidate, enumerate the candidate's sub-multisets and look each one up in the index. A
9-letter multiset has at most 2⁹ = 512 sub-multisets (fewer when letters repeat), so this is
≤512 hash lookups instead of 105,241 comparisons — a ~200× reduction.

```java
// group the sorted signature into (char, count) runs, then take the
// cartesian product of 0..count for each run
List<String> subMultisets(String sortedSig) { ... }

for (String candidate : nineCharSignatures) {
    Map<Integer, List<String>> byLength = new HashMap<>();
    for (String sub : subMultisets(candidate)) {
        if (sub.length() < 2) continue;
        List<String> hits = bySignature.get(sub);
        if (hits != null) byLength.computeIfAbsent(sub.length(), k -> new ArrayList<>())
                                  .addAll(hits);
    }
    // keep only if every length 2..9 is populated
}
```

**Step 4 — Filter.** Applied in order, with the surviving count from the validated
prototype run:

| Filter | Rule | Survivors |
|---|---|---|
| 0. All 9-char signatures | — | 23,396 |
| 1. Full coverage | at least one word of every length 2–9 | **16,240** |
| 2. Vowel balance | 3–5 vowels (a e i o u) among the 9 | **14,695** |
| 3. Playability | ≥ 6 six-letter words, ≥ 3 seven-letter words, ≥ 1 eight | **12,688** |
| 4. Recognisable nine | at least one of the set's nines is in the commonality list | **1,526** |

Filter 4 is the important editorial one. ENABLE happily offers `aasvogels` as a nine, which
is a terrible reveal — nobody has ever been close to that word, and the reveal moment is
supposed to feel like "oh, of *course*." Gating on commonality yields sets whose nine is
`abdominal`, `abilities`, `absorbent`, `academics` — words a player can kick themselves for
missing.

Note the asymmetry, which is deliberate: **validate generously, reveal conservatively.**
A player who plays an obscure ENABLE word still gets credit (good feeling); the *revealed*
nine is always a word they recognise (also good feeling).

**Yield: 1,526 sets ≈ 4.2 years of daily puzzles.** That is comfortably enough to launch.
If more headroom is wanted later, relax filter 3 or widen the commonality list — filter 4
is the binding constraint, not the algorithm.

### 2.3 Shuffling for display

Store the sorted `signature` on `letter_set`, and a shuffled `display_letters` on
`letter_puzzle`. Shuffle with a seeded RNG (seed = puzzle number) so it is reproducible, and
reject shuffles that leave a long word readable in sequence — `DARKENS??` sitting left to
right in the tiles gives the game away.

### 2.4 Difficulty score

Compute per set, store 1–5. A reasonable formula, tunable after real play data arrives:

```
raw = 0.5·z(-log(count of 7+ letter words))
    + 0.3·z(-frequencyRank(the nine))
    + 0.2·z(rarity of the least common letter in the set)
```

Bucket into quintiles. Until there is play data, treat this as a hint, not gospel.

---

## 3. Number set generation

### 3.1 Tile drawing

```
largeCount ~ weighted{0:2%, 1:18%, 2:60%, 3:15%, 4:5%}   // v1 default
larges     = sample WITHOUT replacement from {25,50,75,100}
smalls     = sample from 1..10 where each value appears at most twice
```

> The prototype sampled larges *with* replacement (`@bigs.sample(1)` in a loop), so it could
> produce `[100, 100, ...]` — which violates the stated rule and the real show. Fixed here.

### 3.2 The solver (subset DP)

The prototype generated a target by performing random operations forward from the tiles.
That guarantees solvability but gives you no idea whether the puzzle is any good — you don't
know the minimum number of steps, how many solutions exist, or whether the "3+ operations"
requirement is actually met (a target reached in 5 random ops may be reachable in 2).

Replace it with an exhaustive solver over subsets. Six tiles ⇒ 2⁶ = 64 subsets. Trivial.

```java
// values[S] = every value obtainable using EXACTLY the tiles in subset S
Map<Integer, Set<Integer>> values;   // key: 6-bit subset mask

values[{i}] = { tile[i] }                                   // singletons

for each subset S with |S| >= 2:
    for each split of S into non-empty disjoint A, B (A | B == S, A & B == 0):
        for a in values[A], b in values[B]:
            values[S] += a + b
            values[S] += a * b
            if a > b:               values[S] += a - b        // positive only
            if b != 0 && a % b == 0 && b != 1: values[S] += a / b   // exact only
```

Because a value produced using exactly subset `S` required exactly `|S| - 1` operations,
**minimum steps for value v = min over subsets S producing v of (|S| − 1)** — exact, by
construction, with no extra bookkeeping.

> A naive DFS that memoises on "current multiset of values" and counts steps as
> "operations performed so far" *over-counts*, because operations in a disjoint subtree get
> charged to the value. The prototype-of-the-prototype hit exactly this. Use the subset DP.

Measured: ~30–110 ms per tile set in Python; expect 5–15 ms in Java. Fast enough to run
over thousands of sets in seconds.

### 3.3 Target selection

For a drawn tile set:

1. Run the solver, collect all reachable values in 101–999 (typically **~850–900** of the
   899 possible — most tile sets are very rich).
2. Discard values with `minSteps < 3` (too easy; the prototype's instinct here was right).
3. Weight the remaining candidates:
   - Prefer targets whose shortest solution uses `×` or `÷` — the prototype weighted the
     operand pool toward multiplication and division for exactly this reason, and it's a
     good instinct, but weighting the *target selection* by the operators its solution
     requires is a much more direct way to get it.
   - Prefer targets with a moderate `solutionCount`: too many and it's trivial, exactly one
     and it's brutal. Target the 20th–80th percentile of the set's own distribution.
   - Mild preference against multiples of 10 and 25 (they telegraph a `×100` opening).
4. Store `minSteps`, `solutionCount`, the shortest solution as `referenceSolution`, and a
   difficulty bucket derived from `minSteps` and `log(solutionCount)`.

Because scoring caps the differential at 10 ([00-OVERVIEW](./00-OVERVIEW.md) §2.2), the
generator should also record **`nearMissCount`** — how many values within ±9 of the target
are reachable. A target with an exact solution but almost nothing nearby is punishing:
players either nail it or take the full 10. Prefer targets with a healthy near-miss
neighbourhood, so a player who runs out of time with a good line still lands a 3 or a 6.
This metric only exists because of the cap, and it is the single best lever on how a
Numbers puzzle *feels*.

> The prototype's `valid_answer?` intended these heuristics but had two bugs:
> `string[2]` reads the *third character*, not the ones digit, and
> `set.include?(ones_digit)` compares a `String` against an array of `Integer`s, so it was
> always `false`. Neither filter ever fired.

### 3.4 Step replay (runtime validation)

The API replays a submitted step list rather than trusting any client computation. This is
in `core` and is used by both the API and the generator's self-tests.

```java
record Step(int a, Op op, int b) {}

int replay(int[] tiles, List<Step> steps) {
    Multiset<Integer> pool = Multiset.of(tiles);
    int last = 0;
    for (Step s : steps) {
        require(pool.remove(s.a()), "operand a not available");
        require(pool.remove(s.b()), "operand b not available");
        int r = switch (s.op()) {
            case ADD  -> s.a() + s.b();
            case SUB  -> requirePositive(s.a() - s.b());
            case MUL  -> s.a() * s.b();
            case DIV  -> requireExact(s.a(), s.b());
        };
        pool.add(r);
        last = r;
    }
    return last;
}
```

A multiset keyed by value (not by tile identity) is correct and simpler than tracking tile
ids: two tiles of value 4 are interchangeable, and an intermediate result of 4 is equally
usable. The only thing that matters is that the count of available 4s is respected.

Score = `|last − target|`.

### 3.5 Canonical solution signatures

For the "most common solutions" stat, two players who did the same thing in a different
order must collapse to one entry.

Build an expression tree from the step list, then serialise in prefix form with children of
commutative operators (`+`, `×`) sorted by their serialised form:

```
(100 × 4) + 9   →  "+(9,×(4,100))"
9 + (4 × 100)   →  "+(9,×(4,100))"     same signature ✓
```

Store the signature plus one `example_steps` payload for display.

---

## 4. The generator CLI

```bash
# One-off: build the reusable content library
./mvnw -pl generator exec:java -Dexec.args="letters --wordlist=enable1.txt --out=seed/letter_sets.jsonl"
./mvnw -pl generator exec:java -Dexec.args="numbers --count=2000 --out=seed/number_sets.jsonl"

# Repeatable: schedule content onto dates
./mvnw -pl generator exec:java -Dexec.args="schedule --game=LETTERS --from=2026-10-01 --days=730"
```

Design notes:

- Output **JSONL**, not SQL — diffable, streamable, and loadable by a Flyway Java migration
  or a one-shot loader.
- Generation must be **deterministic given a seed**. Take `--seed` and log it. Rerunning
  with the same seed must byte-for-byte reproduce the output; this is how a future agent
  regenerates content without churn.
- `schedule` picks unused sets and assigns dates. It must be **idempotent** — rerunning it
  never reassigns an existing date. Guarded by the `unique` constraints on
  `letter_puzzle.puzzle_date` and `letter_puzzle.letter_set_id`.
- Add a `verify` subcommand that re-solves every scheduled number set and re-validates every
  letter set against the current word list. Wire it into CI. It is cheap and it catches
  exactly the failure mode that would be most embarrassing in production: an unsolvable
  puzzle of the day.
- Keep at least **90 days** of scheduled puzzles ahead at all times, and emit a metric so
  it can be alerted on.

---

## 5. Why not the Oxford text file

`oxford_english_dictionary.txt` (72,325 entries) is a formatted dictionary *body text*, not
a word list, and the prototype's parser tried to recover inflections from the prose:

```
Abacus  n. (pl. -cuses) 1 frame with wires along which beads are slid...
Abate  v. (-ting) make or become less strong etc.; diminish.
```

Reconstructing `abacuses` and `abating` from those annotations is possible but lossy in both
directions: many valid inflections are never annotated (so they're missing), and the
heuristics occasionally synthesise non-words (so they're wrong). Neither failure is
acceptable in a game where the whole contract is "this is a real word."

Keep the file in `legacy/` for reference. Do not build on it.

There is also a provenance issue: the text appears to be a scanned dictionary body, which is
not something to ship in a public app when a public-domain alternative exists.

---

## 6. Validation status

Both algorithms in this document were prototyped and run against real data before being
written down. Results:

**Letters** — full pipeline over ENABLE, 8.1 s in Python (single-threaded, unoptimised):

```
words 2-9:                        105,241
distinct signatures:               89,973
distinct 9-letter signatures:      23,396
sub-multiset lookups performed:  7,476,166
sets with full 2-9 coverage:       16,240
  + 3-5 vowels:                    14,695
  + playability floor:             12,688
  + recognisable nine:              1,526   ≈ 4.2 years
```

Sample output: `aabdilmno → abdominal`, `abeiiilst → abilities`, `abinoorst → abortions`,
`abbenorst → absorbent`, `aaccdeims → academics`.

**Numbers** — solver over randomly drawn 2-large/4-small sets:

```
tiles=[75,25,7,2,2,1]     31 ms   846 reachable in 101-999   801 need >=3 steps
tiles=[100,25,9,7,2,1]    72 ms   897 reachable in 101-999   798 need >=3 steps
tiles=[75,25,10,7,5,3]   111 ms   895 reachable in 101-999   797 need >=3 steps
```

The prototyping scripts are not committed. Reimplement in Java in `core`, and hold the
counts above as **regression expectations** — if a Java implementation of the letter
pipeline produces materially different numbers at any filter stage, it has a bug.
