# Shah v0.2 «الحلقة»: the coach remembers (overview)

_Owner: لمسة (design). 2026-12-06. Branch `wave5/design-v02`, based on main `df8648c` (Shah v0.1.1)._
_Builds on: [DESIGN-SYSTEM.md](../DESIGN-SYSTEM.md), [BOARD.md](../BOARD.md), [SCREENS.md](../SCREENS.md), [DECISIONS.md](../DECISIONS.md). If this folder and those files disagree on a v0.1 surface, those files win. For v0.2 surfaces, this folder wins._

**How to read the wireframes** (same convention as SCREENS.md). They are drawn in **English LTR** so the ASCII stays aligned. Every label is given in both languages in the element tables, Arabic first. The Arabic build is the exact mirror under DESIGN-SYSTEM §10. The **board, coordinates, SAN, numbers, clocks and times never mirror**. [01-TODAY-SESSION-HUB.md §1.3](01-TODAY-SESSION-HUB.md) shows one mirrored example.

---

## 1. What v0.2 is, in one sentence

Every day, Shah gives a ten-minute session built from **his own mistakes**. It **remembers** what he fixed and brings it back at the right time. After each new game it answers one question: **"Did it repeat?"**

The loop the whole release serves:

```
   ┌──────────── Today's session (≈10 min) ────────────┐
   │ ① Fix      ② Learn       ③ Review       ④ Play    │
   │ a mistake  one idea +    2–4 positions  one Rapid │
   │ from your  3 themed      that are due   game on   │
   │ games      puzzles       (spaced)       Chess.com │
   └─────┬───────────┬─────────────┬─────────────┬─────┘
         │           │             │             │
         ▼           ▼             ▼             ▼
   ┌──────────────── Coach memory (on the phone) ──────┐
   │ patterns + trend · positions + next due date ·    │
   │ "did it repeat?" per game · corrections / hidden  │
   └───────────────────────────────▲───────────────────┘
                                   │
          new game synced → analysed → "Did it repeat?" card
                                   │
                         tomorrow's ① Fix comes from it
```

## 2. Design principles for v0.2 (additions to DESIGN-SYSTEM §1)

1. **The session is one primary button.** While anything is left to do today, Today shows exactly one filled button, and it points at the next undone step. Everything else on Today is a list card, a tonal or a ghost button. When the whole session is done, Today has **no** filled button on purpose: a calm end to the day.
2. **The coach says why.** Every step carries a one-line reason taken from his evidence: «من مباراتك أمس ضد Ahmed. القطع المعلّقة أكثر أخطائك تكراراً.» A step with no evidence-based reason doesn't get shown.
3. **Memory you can see and correct.** Anything the coach "knows" is visible on one screen (Coach memory). The player can correct it, hide it, or restore it. Nothing is hidden in a model.
4. **Honest numbers.** Trends need enough games. Otherwise we say «من المبكر الحكم» / "Too early to tell". Intervals are shown as plain dates («غداً»، «بعد 3 أيام»), never as "stability 4.2".
5. **Kind, never punishing (stronger in v0.2).** A missed day never "breaks" anything in the copy. A mistake that comes back is information («عاد مرة واحدة. سيكون في جلسة الغد.»), not a failure. No red, no buzzers, no guilt in notifications.
6. **Shah never plays for him.** The Play step sends him to Chess.com (or a Shah engine game) with a plan. Shah gives no help during a game (hard rule 2), and the step says so.
7. **Analytics-free.** v0.2 adds no analytics, no telemetry and no event tracking. Every counter on these screens (streak, due, trend, tap counts) is computed on the phone, from his data, for him. Tap-count targets in this folder are checked by a manual walkthrough, not by measuring users.

## 3. Information architecture changes

```
Bottom navigation (unchanged: 4 tabs)
  ① Today «اليوم»
       ├─ H1 Session hub (replaces v0.1 "Your moment" hero)
       │     ├─ S1 Fix  ─► S2 Learn (idea → puzzle set) ─► S3 Review (2–4 positions) ─► R Recap ─► S4 Play
       │     │   (steps can be opened in any order from the stepper; the primary always goes to the next undone)
       │     └─ Streak sheet (from the streak chip)
       ├─ "Then" list: Did-it-repeat card (new game) · Continue game review · Practice game · Puzzles
       └─ Coach memory summary card ─► M1
  ② My games «مبارياتي»
       └─ R1 Game review › Summary now shows the D1 "Did it repeat?" card for newly analysed games
  ③ Coach «المدرّب»   (unchanged in v0.2; one new starter chip, P1)
  ④ Me «أنا»
       ├─ Coach memory card (replaces "Your top patterns") ─► M1 Coach memory
       │                                                      ├─ M2 Pattern detail (+ D2 full repeat timeline)
       │                                                      ├─ M3 Correct / hide sheet
       │                                                      └─ M4 How the coach decides (sheet)
       └─ ⚙ Settings
             ├─ N2 Study reminder «تذكير التدريب»   (new row, group "Study")
             └─ Data «البيانات» ─► B1 Learning backup «نسخة احتياطية للتعلّم»
Global
  N1 Notification permission primer (first shown on the first Recap)
  Notifications ─► deep link to the next undone step, or to D1 for a new game
```

**Full-screen flows (no bottom nav):** S1–S4, R (Recap), M2, N2, B1. M1 is pushed from Me and keeps the bottom nav hidden like other pushed screens.

### 3.1 New deep links (internal)
- `shah://session` → Today, scrolled to the hub; if a session is in progress, opens the next undone step directly.
- `shah://session/step/{fix|learn|review|play}` → that step.
- `shah://memory` and `shah://memory/pattern/{code}` → M1 / M2.
- `shah://review/{gameId}?repeat=1` → R1 Summary with the D1 card scrolled into view.

### 3.2 Back behaviour inside a session
System back or ✕ inside a step **saves progress and returns to Today**. No confirmation dialog: nothing is lost. A half-solved position is restored exactly (same position, same hint level) when he comes back the same day.

## 4. Session rules (what design assumes; owners in brackets)

| Rule | Value | Owner |
|---|---|---|
| Session day | Local day starting at **04:00** (a session at 01:30 counts for the evening before) | `:app` Today, Q-D1 |
| Fix | 1 mistake from his games, newest first, preferring his top pattern; never one already in his reviews | `:core:data` |
| Learn | 1 idea card + **3** themed puzzles (Lichess CC0, bundled pack first) | `:core:data` + «أستاذ» for the idea text |
| Review | Due positions, **max 4** per session (2–4 typical); extra due ones are offered as optional "Review more" | FSRS scheduler (`:core:data`) |
| Play | Suggested: one Rapid 10+5 on Chess.com, or a Shah engine game. Optional: never blocks the session or the streak | `:app` |
| Session complete | Every **available** step among Fix/Learn/Review is done (a step with nothing to do counts as done) | `:app` |
| Streak day | At least one step done that day (keeps v0.1.1 `TodayLogic.streak` meaning) | `:app` |
| Rest day | One missed day per rolling 7 days is covered automatically and shown as «يوم راحة» / "Rest day" | `:app`, Q-D2 |
| Where it lives | On the phone only. Backup is a file the player saves himself (B1) | `:core:data` |

## 5. Glossary additions (extends DESIGN-SYSTEM §9; fixed AR ↔ EN)

| Arabic | English | Notes |
|---|---|---|
| جلسة اليوم | Today's session | Never «درس» (that is v0.3 lessons) |
| خطوة | step | «الخطوة 2 من 4» / "Step 2 of 4" |
| صحّح | Fix | Step ① label (verb, like the others) |
| تعلّم | Learn | Step ② |
| راجع | Review | Step ③. A game review is always written in full: «راجع المباراة» / "Review game", so the two never collide on one screen |
| العب | Play | Step ④ |
| فكرة | idea | The Learn card |
| موقف للمراجعة (مواقف) | review position(s) | The spaced-repetition item. Never "card", "item" or "FSRS" on main screens |
| حان وقتها | due | «3 مواقف حان وقتها» / "3 positions due" |
| موعدها التالي | next review | «موعدها التالي: بعد 3 أيام» |
| السلسلة | streak | Existing v0.1.1 string family `today_streak_*` |
| يوم راحة | rest day | |
| ذاكرة المدرّب | Coach memory | Screen title is the friendlier «ما يتذكّره المدرّب» / "What the coach remembers" |
| نمط (أنماط) | pattern(s) | A recurring kind of mistake |
| تكرّر | repeated | In "Did it repeat?" |
| تجنّبته | avoided | He met the same situation and handled it |
| لم يظهر | didn't come up | The situation didn't arise in that game |
| أتقنته | mastered | |
| يتحسّن / ثابت / يحتاج انتباهاً | improving / steady / needs attention | Never «أسوأ» / "worse" |
| من المبكر الحكم | too early to tell | |
| تذكير التدريب | study reminder | |
| نسخة احتياطية للتعلّم | learning backup | |
| دمج / استبدال | merge / replace | |

**Banned on these screens** (in addition to hard rule 4): FSRS, stability, difficulty, retrievability, ease, interval (as a word; show the date instead), algorithm, model, card, deck, lapse, JSON (allowed only in B1's file-type caption).

### 5.1 Arabic plurals used in v0.2 (all six forms; `pluralStringResource`)

| Noun | zero / other (11+) | one | two | few (3–10) | many (11–99) |
|---|---|---|---|---|---|
| يوم | %d يوم | يوم واحد | يومان | %d أيام | %d يوماً |
| موقف | %d موقف | موقف واحد | موقفان | %d مواقف | %d موقفاً |
| لغز | %d لغز | لغز واحد | لغزان | %d ألغاز | %d لغزاً |
| مباراة | %d مباراة | مباراة واحدة | مباراتان | %d مباريات | %d مباراة |
| خطأ | %d خطأ | خطأ واحد | خطآن | %d أخطاء | %d خطأً |
| نمط | %d نمط | نمط واحد | نمطان | %d أنماط | %d نمطاً |
| أسبوع | %d أسبوع | أسبوع واحد | أسبوعان | %d أسابيع | %d أسبوعاً |
| شهر | %d شهر | شهر واحد | شهران | %d أشهر | %d شهراً |

When a count sits inside a longer sentence, keep the number with its noun using a no-break space (` `), per DESIGN-REVIEW-1 P2-15. Dates use the device region (`ar-IQ-u-nu-latn` → «كانون الأول»), Western digits (DECISIONS Q3).

### 5.2 Interval wording (used by the Review rating bar, Coach memory and Recap)

| Next review | AR | EN |
|---|---|---|
| later in this session | «بعد قليل» | "In a moment" |
| tomorrow | «غداً» | "Tomorrow" |
| 2–6 days | «بعد 3 أيام» | "In 3 days" |
| 7–13 days | «بعد أسبوع» | "In a week" |
| 14–29 days | «بعد أسبوعين» / «بعد 3 أسابيع» | "In 2 weeks" |
| 30–59 days | «بعد شهر» | "In a month" |
| ≥ 60 days | «بعد شهرين» / «بعد 4 أشهر» | "In 2 months" |

Rounding: days below 7 are exact; weeks round to the nearest whole week; months to the nearest whole month. The exact date is in the TalkBack label and in M2 («الأحد 13 كانون الأول»).

## 6. Tap-count targets (summary; details per screen)

Counted from the app already open on Today. A "move" is the 2 taps (or 1 drag) needed to play one chess move; moves are listed separately because they are the learning itself.

| Journey | Navigation taps | Chess moves | Target met by |
|---|---|---|---|
| Open app → first position of the session on the board | **1** | — | Primary «ابدأ» opens S1 with the board ready |
| Notification → board of the next undone step | **1** | — | Notification tap deep-links into the step |
| Full session (1 fix, 3 one-move puzzles, 3 reviews) → Recap | **9** (Start · Next after Fix · «أرني الألغاز» · Next ×2 between puzzles · Next to Review · 3 rating taps that also advance; the last one opens the Recap) | 7 | Rating tap = record + advance (no separate Next) |
| Resume an interrupted session | **1** | — | Primary becomes «تابع: …» |
| Recap → Chess.com | **2** | — | Recap primary → S4 (shows the plan for the game) → «العب على Chess.com». The plan screen is kept on purpose |
| New game → see where the pattern repeated | **1** from D1 (row tap) | — | Row opens R1 Moves at that ply |
| Today → Coach memory | **1** (summary card) | — | |
| Hide a pattern (from Coach memory) | **2** (card ⋮ → «أخفِ هذا النمط») + undo snackbar | — | No dialog: it's reversible |
| Turn the reminder on (first time) | **2** (primer «ذكّرني» → system «سماح») | — | Time preset preselected |
| Export a backup | **4** + system save (Me → ⚙ → Data → Learning backup → Export) | — | |

## 7. File map

See [README.md](README.md).
