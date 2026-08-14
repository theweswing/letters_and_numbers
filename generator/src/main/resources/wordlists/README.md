# Word lists

Vendored verbatim from [dolph/dictionary](https://github.com/dolph/dictionary) (public
domain). See `docs/02-CONTENT-GENERATION.md` §1 for why these two and not TWL06/SOWPODS/
Collins (copyrighted Scrabble lexica) or `legacy/oxford_english_dictionary.txt` (§5 — a
dictionary body, not a word list, and its provenance is unclear).

| File | Purpose | Lines | SHA-256 |
|---|---|---|---|
| `enable1.txt` | Validation list — what counts as a word | 172,823 | `3f16130220645692ed49c7134e24a18504c2ca55b3c012f7290e3e77c63b1a89` |
| `popular.txt` | Commonality list — gates which words can be *the nine* | 25,322 | `2201768e05382bceb6402cb33ea5a147cc03c83c4271e6237abe9d4ec220bd34` |

`CHECKSUMS.sha256` is the machine-readable copy of the column above; `WordLists` verifies
against it at load time and fails fast if either file has drifted, since previously generated
letter sets would no longer be consistent with runtime validation.

Ingest rule (§1.2): `lowercase → strip → reject if not /^[a-z]{2,9}$/ → dedupe → sort`. Applied
in code (`WordList`), not baked into these files — the files stay exactly as downloaded so the
checksums mean something.
