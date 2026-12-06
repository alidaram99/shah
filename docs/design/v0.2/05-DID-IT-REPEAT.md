# D1–D2 "Did it repeat?" «هل تكرّر؟»

_After every newly analysed game, Shah checks each pattern it is working on and answers one question: did the same mistake come back, and how did he handle the same kind of situation? This is the v0.2 promise made visible after each game (PLAN v0.2, benchmark B1, §5.3)._
_Components: **RepeatCard** (new, [08 §9](08-COMPONENTS-AND-TOKENS.md)), **RepeatMarker** (08 §9.1), move chips (§8.3), mini badges (BOARD §5), list rows._

## Where it appears

| Place | Variant | When |
|---|---|---|
| R1a Review › Summary, directly under the coach summary card | **Full** D1 | The game was analysed after v0.2 was installed and at least one pattern is being worked on. Stays on that game's Summary permanently |
| Today › "Then" list | **Compact** row (H1 §1.1) | A game was analysed since the last session and its Summary hasn't been opened yet. Disappears after opening |
| S4 Play, "Found, ready" state | Line + «افتح» | The Play step's game |
| Notification (06 §N3, P1) | Text only | Optional, ≤ 1 per day |
| M2 Pattern detail | **D2** full timeline per pattern | Always |

## D1 Full card (on Review › Summary)

```
│ ┌──────────────────────────────────┐ │
│ │ ◇ Did it repeat?                 │ │  title (title), leading ic_key_moment
│ │ Checked against what we're       │ │  caption, textSecondary
│ │ working on.                      │ │
│ │                                  │ │
│ │ ✓ Hanging pieces       Avoided   │ │  row 1 (listRowTwoLine, 72dp)
│ │   2 chances, both handled.  ›    │ │  → Moves at the first chance
│ │ ◆ Missed threats       Repeated  │ │  row 2
│ │   Move 23: Nxe5 ?  ignored Qh4. ›│ │  move chip + mini badge
│ │ · Two-move tactics  Didn't come up│ │  row 3, not tappable
│ │                                  │ │
│ │ ✦ 3 games in a row without a     │ │  streak line (only when ≥ 2 in a row)
│ │   hanging piece.                 │ │
│ │ Repeated ones go into tomorrow's │ │  caption (only if something repeated)
│ │ Fix.                             │ │
│ └──────────────────────────────────┘ │
```

The Summary's own primary («ابدأ المراجعة» / "Start review") stays the only filled button on R1a. D1 uses row taps only.

| Element | AR / EN | Action |
|---|---|---|
| Title | «هل تكرّر؟» / "Did it repeat?" | — |
| Sub | «مقارنةً بما نعمل عليه.» / "Checked against what we're working on." | — |
| Row status: Avoided | «تجنّبته» / "Avoided"; detail «فرصتان، تعاملت معهما جيداً.» / "2 chances, both handled." (one: «فرصة واحدة، تعاملت معها جيداً.») | → R1b Moves at the first chance ply, the coach line says «هنا تجنّبت القطعة المعلّقة: حميت الحصان بـ Nc3.» / "Here you avoided it: you protected the knight with Nc3." |
| Row status: Repeated | «تكرّر» / "Repeated"; detail «النقلة 23: Nxe5 ؟ تجاهلت Qh4.» / "Move 23: Nxe5? ignored Qh4." (move chip + mini badge); two or more: «مرتين: النقلة 23 والنقلة 31» / "Twice: moves 23 and 31" | → R1b at that ply (1 tap) |
| Row status: Mixed | «تكرّر مرة وتجنّبته مرتين» / "Repeated once, avoided twice" | → first repeat |
| Row status: Didn't come up | «لم يظهر» / "Didn't come up" (`textSecondary`) | none |
| Streak line | «3 مباريات متتالية بلا قطعة معلّقة.» / "3 games in a row without a hanging piece." with the 8-point star glyph in `accent` | — |
| Follow-up caption | «ما تكرّر سيكون في خطوة «صحّح» غداً.» / "Repeated ones go into tomorrow's Fix." | — |

**Ordering:** repeated rows first (they are the actionable ones), then avoided, then didn't come up. Max 3 rows; more → «اعرض الكل (5)».

### D1 tone rules
- All avoided: title gets a quiet positive line instead of the follow-up caption: «مباراة نظيفة لما نعمل عليه.» / "A clean game for what we're working on." No celebration animation here (the review is about the game).
- Repeated: never «فشلت» / "failed", never red. The repeated marker uses the mistake shape family (rounded square, BOARD §5) in `warning`, not `danger`.
- A lost game with everything avoided still says avoided. A won game with repeats still says repeated. The card is about patterns, not results.

### D1 states

| State | What he sees |
|---|---|
| Analysing | Card with title + skeleton rows + caption «نتحقّق بعد انتهاء التحليل…» / "Checking once the analysis finishes…" (the R1 analysing banner already shows %) |
| No patterns yet (< 5 games analysed) | Card body: «بعد 5 مباريات سأبدأ بمقارنة كل مباراة بما يتكرّر عندك. (3 من 5)» / "After 5 games I'll start checking each game against what repeats for you. (3 of 5)" |
| Patterns hidden / none working on | Card not shown |
| Game not his (imported PGN between others) | Card not shown (only games where he is a player) |
| Very short game (< 10 moves each) | Rows say «لم يظهر» for all; footer «المباراة قصيرة جداً للحكم.» / "The game was too short to tell." |
| Error | Card body «تعذّر التحقق من هذه المباراة.» / "Couldn't check this game." + ghost «حاول مرة أخرى» |
| Engine can't tell "avoided" yet (data dependency, NOTES Q-R1) | Two-state fallback: rows say «تكرّر» or «لم يتكرّر» / "Didn't repeat"; the avoided wording and the "chances" counts are hidden |

### Compact row on Today

`◇ «هل تكرّر؟ ضد Sara» · «تجنّبته مرتين» ›` — summary is the most important line: a repeat if any («تكرّر: تهديد فاتك»), otherwise the best avoided count. TalkBack: «هل تكرّر؟ مباراتك ضد Sara. تجنّبت القطع المعلّقة مرتين. افتح.»

## D2 Full timeline (on M2)

Per pattern, newest first, one row per analysed game where he played (last 20; «اعرض الكل»):

| Column | Content |
|---|---|
| Date | «6 كانون الأول» / "6 Dec" (`bodySmall`, Western digits) |
| Opponent | «ضد Sara» / "vs Sara" (LTR-isolated name) |
| Marker + word | RepeatMarker (08 §9.1) + «تكرّر» / «تجنّبته (2)» / «لم يظهر» |
| Detail | Repeated: move chip «23.Nxe5» ; Avoided: «(2)» chance count |
| Tap | Repeated/avoided rows → R1 at that ply |

A thin divider marks the day the pattern was **first tracked** («بدأنا نتابعه هنا» / "We started tracking it here") so earlier games are clearly the baseline.

## RTL, accessibility
- D1 rows: marker at the inline-start, status word at the inline-end; chevron auto-mirrors. Move chips are LTR-isolated; in Arabic the sentence starts with a word, never with SAN (DESIGN-SYSTEM §10 RLM rule if it must).
- Each row is a merged node: «القطع المعلّقة: تجنّبته. فرصتان، تعاملت معهما جيداً. زر، يفتح النقلة.»
- The marker shape + the word carry meaning; colour is secondary.
- 200% font: status word moves under the pattern name (2-line title), detail wraps to 2 lines.

## Tap counts
- Review Summary → the exact move where it repeated: **1**.
- Today → that move: **2** (compact row → D1 row).
- New-game notification → D1: **1**.
