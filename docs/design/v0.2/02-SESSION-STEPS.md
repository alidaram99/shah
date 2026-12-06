> **Superseded by «المجلس» (v1.1)** — rejected on 6 Dec; kept for history. See DESIGN-SYSTEM.md "v1.1 «المجلس» deltas".

# S1–S4 The four session steps

_Components: **StepHeader** + **SessionProgressBar** (new, [08 §2](08-COMPONENTS-AND-TOKENS.md)), `ShahBoard` (BOARD.md, context "Moment / puzzle" §7.3), coach card (T1 style), **AddedToMemoryChip** (new, 08 §5), **RecallRatingBar** (new, 08 §4), **IdeaCard** (new, 08 §6), buttons, banners, snackbars._

All four steps are full-screen and share one frame, so moving between steps feels like one continuous session rather than four apps.

## 0. Shared frame

```
┌──────────────────────────────────────┐
│ ✕   Fix · Step 1 of 4           ⓘ ⋮ │  StepHeader (64dp)
│ ▬▬▬▬▬▬▬▬ ▭▭▭▭▭▭▭▭ ▭▭▭▭▭▭▭▭ ▭▭▭▭▭▭▭▭ │  SessionProgressBar (4 segments, 4dp, under the bar)
│ vs Ahmed (712) · Rapid · 3 Dec       │  context line (caption → bodySmall, textSecondary)
│ ┌──────────────────────────────────┐ │
│ │                                  │ │
│ │       BOARD (his side down)      │ │  edge-to-edge (BOARD §1.2)
│ │                                  │ │
│ └──────────────────────────────────┘ │
│ ┌ (◎) ─────────────────────────────┐ │  coach card: the prompt / feedback
│ │ …                                │ │
│ └──────────────────────────────────┘ │
│ [ secondary ]           [ PRIMARY ]  │  action row (primary at inline-end)
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| ✕ | «إغلاق» / "Close" | Saves exactly where he is and returns to Today. No dialog |
| Step title | «صحّح · الخطوة 1 من 4» / "Fix · Step 1 of 4"; «تعلّم · الخطوة 2 من 4»; «راجع · الخطوة 3 من 4»; «العب · الخطوة 4 من 4» | — |
| ⓘ | «لماذا هذه الخطوة؟» / "Why this step?" | The step sheet from H1 §1.5 (reason only, no Start button) |
| ⋮ | «اقلب الرقعة»، «أدخل نقلة»، «أبلغ عن مشكلة»، «تخطَّ هذه الخطوة» / "Flip board", "Enter move", "Report a problem", "Skip this step" | Skip marks the step `skipped` (counts as done for the session; the position is not scheduled) and goes to the next step |
| Progress bar | segment per step; the current segment fills by inner progress (e.g. puzzle 2 of 3 = 2/3) | Not interactive. TalkBack reads it with the title: «الخطوة 2 من 4، اللغز 2 من 3» |

**Rules shared by all steps**
- The board follows BOARD §7.3 "Moment / puzzle": only the side to move can move; a wrong move slides back after 600ms with `snd_try_again`; no haptic on a wrong move; `Confirm` + `snd_correct` on a correct one.
- The hint ladder is the v0.1 one (SCREENS T1): ① threat arrow + «ماذا يهدد الخصم؟» ② hint ring on the piece ③ «أرني الحل».
- The explanation always sits **directly under the board** (DESIGN-SYSTEM §0).
- Board size: the same rule as Review (DESIGN-SYSTEM §4). On windows shorter than 680dp the board shrinks so the coach card and the action row are never pushed below the fold.

### 0.1 Between steps (the step-complete moment)

When a step finishes, the coach card shows the step's result and the action row's primary becomes «التالي: تعلّم» / "Next: Learn" (the name of the next undone step). The progress-bar segment fills to 100% and its end cap pops (badgePop spring). `Confirm` haptic once. **No interstitial screen**: one tap continues. A ghost «استراحة» / "Take a break" sits at the start side and returns to Today (progress kept).

If the next step is `rest` (e.g. nothing due), the primary skips to the one after it, and its label says so: «التالي: العب» / "Next: Play". After step ③ (or the last training step that exists) the primary is «أنهِ الجلسة» / "Finish session" → R Recap.

---

## S1 Fix «صحّح»: a mistake from his games

Goal: try first, before any explanation. Show the position **before** his mistake and ask «ماذا تلعب هنا؟».

### S1a Prompt

```
┌──────────────────────────────────────┐
│ ✕   Fix · Step 1 of 4           ⓘ ⋮ │
│ ▬▬▬▬▬▬▬▬ ▭▭▭▭▭▭▭▭ ▭▭▭▭▭▭▭▭ ▭▭▭▭▭▭▭▭ │
│ vs Ahmed (712) · Rapid · 3 Dec · move 18
│ ┌──────────────────────────────────┐ │
│ │       BOARD — White to move      │ │  last-move highlight = opponent's move 17
│ └──────────────────────────────────┘ │
│ ┌ (◎) ─────────────────────────────┐ │
│ │ In this game you lost a piece a  │ │  body: no spoiler, names the cost
│ │ few moves later. What do you     │ │
│ │ play here?                       │ │  "What do you play here?" in titleSmall
│ └──────────────────────────────────┘ │
│ [  Hint  ]               Show answer │  secondary (start) · ghost (end)
└──────────────────────────────────────┘
```

| Element | AR / EN |
|---|---|
| Context | «ضد Ahmed (712) · سريع · 3 كانون الأول · النقلة 18» / "vs Ahmed (712) · Rapid · 3 Dec · move 18" (`النقلة 18`) |
| Prompt (hanging piece) | «في هذه المباراة خسرت قطعة بعد نقلات قليلة. ماذا تلعب هنا؟» / "In this game you lost a piece a few moves later. What do you play here?" |
| Prompt (missed threat) | «خصمك هدّد شيئاً هنا. ماذا تلعب؟» / "Your opponent threatened something here. What do you play?" |
| Prompt (missed tactic / free piece / mate) | «كانت لديك فرصة هنا. ماذا تلعب؟» / "You had a chance here. What do you play?" |
| Hint | «تلميح» → «تلميح آخر» / "Hint" → "Another hint" (ladder) |
| Show answer | «أرني الحل» / "Show answer" |

### S1b Feedback states (coach card changes; the board stays)

| State | Visual | AR / EN | Actions |
|---|---|---|---|
| **Checking** (engine > 300ms) | spinner in the card; board locked | «أتحقّق…» / "Checking…" | — |
| **Correct (best)** | card → `successContainer`, "best" badge on the square, `snd_correct`, `Confirm` | «تماماً! Nc3 تحمي الحصان. في المباراة لعبت Bd3 وخسرته بعد 3 نقلات.» / "Exactly! Nc3 protects the knight. In the game you played Bd3 and lost it 3 moves later." | Primary «التالي: تعلّم»; ghost «لماذا هذه أفضل؟» (expands 1–2 sentences + best/threat arrows + ArrowLegend) |
| **Also good** (within the "excellent" band) | same as correct, "excellent" badge | «نقلة جيدة أيضاً! الأفضل كانت Nc3 لأنها…» / "Good move too! The best was Nc3 because…" | same |
| **Wrong** | piece slides back after 600ms, `snd_try_again`, no haptic | «ليست هذه. بعد Nxe5 يلعب الأسود Qd4+ ويكسب الفيل.» / "Not this one. After Nxe5, Black plays Qd4+ and wins the bishop." | ghost «أرني لماذا» / "Show me why" (animates the refutation, then returns); he tries again. After 2 wrong tries the Hint button pulses once |
| **Answer shown** | best move plays at 220ms, then explanation | «الحل: Nc3. تحمي الحصان وتُبقي التثبيت.» / "The answer: Nc3. It protects the knight and keeps the pin." | Primary «التالي: تعلّم» |
| **Error** (engine failure) | error icon + text in the card; move undone | «تعذّر التحقق من نقلتك.» / "Couldn't check your move." | «حاول مرة أخرى» / "Try again" |

**The memory moment.** In every finished state (correct, also good, answer shown), an **AddedToMemoryChip** fades in under the coach text (`short`, after the badge pop):

> ◷ «أُضيف إلى مراجعاتك · موعده: غداً» / "Added to your reviews · back tomorrow"

Tap → a small sheet: «سيعود هذا الموقف إليك غداً، ثم على فترات أطول كلما عرفته. يمكنك رؤيته في «ما يتذكّره المدرّب».» / "This position comes back tomorrow, then less often each time you know it. You can see it in What the coach remembers." with ghost «افتح ذاكرة المدرّب» → M1. This chip is the visible promise of v0.2: the coach remembers.

### S1c "What did you miss?" (P1, optional, one tap)

After the result, under the AddedToMemoryChip, one row of up to 3 suggestion chips (§8.3), title `bodySmall` «ماذا حدث في المباراة؟» / "What happened in the game?":
- «لم أرَ التهديد» / "I didn't see the threat"
- «رأيته وأخطأت الحساب» / "I saw it but miscalculated"
- «كنت مستعجلاً» / "I was rushing"

One tap records it (it feeds Coach memory's "why it happens" line in M2) and the chips collapse into «شكراً، سأتذكّر هذا.» / "Thanks, I'll remember that." It is never required: pressing Next simply skips it. It is not shown in S3 Review (only for a fresh mistake).

### S1 states summary

| State | What he sees |
|---|---|
| Loading | Board skeleton + coach card skeleton ≤ 300ms; after 10s «ما زلنا نعمل…» |
| Empty (no candidate) | Doesn't open: the hub marks ① `rest` (H1 §1.2). If reached by a stale deep link: empty state «لا أخطاء جديدة الآن» / "No new mistakes right now" + primary «التالي: تعلّم» |
| Error loading position | Error state «تعذّر فتح هذا الموقف» / "Couldn't open this position" + «تخطَّ إلى الخطوة التالية» / "Skip to the next step" (primary) + ghost «أبلغ عن مشكلة» |
| Offline | Works fully (local analysis) |
| Complete | Result state above with primary «التالي: …» |

### S1 tap count
Start → board: 1. Solve: 1 move. Continue: 1. **Total 2 taps + 1 move.** With hints: +1 per hint.

---

## S2 Learn «تعلّم»: one idea, three puzzles

### S2a Idea card

```
┌──────────────────────────────────────┐
│ ✕   Learn · Step 2 of 4         ⓘ ⋮ │
│ ▬▬▬▬▬▬▬▬ ▬▬▬▬▭▭▭▭ ▭▭▭▭▭▭▭▭ ▭▭▭▭▭▭▭▭ │
│ IDEA                                 │  labelSmall, accentText
│ The fork                             │  headline
│ ┌──────────────────────────────────┐ │
│ │      mini board 280dp, radius sm │ │  example position, arrows (idea) ×2
│ │      Nc7+ forks king and rook    │ │
│ └──────────────────────────────────┘ │
│ ▬ Idea  ▬ Threat                     │  ArrowLegend (BOARD §4) when 2 kinds
│ One piece attacks two things at once.│  body, max 3 short sentences
│ Your opponent can only save one.     │
│ Knights are best at it.              │
│ ┌ Seen in your game vs Ahmed, move  ┐│  evidence row (when the idea came from his game)
│ │ 22: Nd5 would have forked.     ›  ││  → R1 Moves at that ply
│ └───────────────────────────────────┘│
│ [       Show me puzzles         ]    │  PRIMARY
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| Eyebrow | «فكرة» / "Idea" | — |
| Title | e.g. «الشوكة» / "The fork" | — |
| Mini board | — | Tap = step through the example (≤ 3 plies, 220ms each, arrows grow 180ms). TalkBack: «مثال: الحصان يهاجم الملك والقلعة معاً.» |
| Body | e.g. «قطعة واحدة تهاجم شيئين معاً. خصمك يستطيع إنقاذ واحد فقط. الحصان أفضل من يفعلها.» / "One piece attacks two things at once. Your opponent can only save one. Knights are best at it." | — |
| Evidence row | «رأيناها في مباراتك ضد Ahmed، النقلة 22: كانت Nd5 شوكة.» / "Seen in your game vs Ahmed, move 22: Nd5 would have forked." | → R1 at that ply (back returns here) |
| Show me puzzles | «أرني الألغاز» / "Show me puzzles" | → S2b, puzzle 1 |

Idea text is written by «أستاذ» per theme (≤ 3 sentences, no notation needed to understand it), and checked against the example position by the engine (hard rule 1). If no written idea exists for a theme, the card falls back to the theme name + a one-line definition from the puzzle theme list, and the evidence row.

### S2b Themed puzzle (×3)

Same layout as T3 (SCREENS §2) inside the shared frame. Context line «لغز 1 من 3 · الشوكة» / "Puzzle 1 of 3 · Fork" (the puzzle rating is not shown here: focus mode). Multi-move puzzles: opponent replies at 220ms, prompt «أكمل!» / "Keep going!".

| State | AR / EN | Primary |
|---|---|---|
| Solved | «حللته! الحصان هاجم الملك والوزير معاً.» / "Solved! The knight hit the king and the queen at once." (one line from the theme + the final move) | «اللغز التالي» / "Next puzzle"; after puzzle 3: «التالي: راجع» |
| Solved after a hint | «حللته بتلميح.» / "Solved with a hint." | same |
| Answer shown | «هذا هو الحل. سنعيده إليك لاحقاً.» / "Here's the answer. We'll bring it back later." + AddedToMemoryChip | same |
| Loading | board skeleton + «نجهّز لغزاً…» / "Getting a puzzle ready…" | — |
| Offline and pack missing | «الألغاز تحتاج إنترنت الآن.» / "Puzzles need internet right now." | «تخطَّ إلى الخطوة التالية» / "Skip to the next step" (the step counts as `skipped`) |
| Error (invalid puzzle) | The puzzle is replaced silently by the next one in the set; if the set runs out: the offline copy above with «أبلغ عن مشكلة» | — |

A puzzle he couldn't solve (answer shown, or ≥ 2 wrong tries) goes into his reviews; a clean solve does not (it isn't his weakness).

### S2c Learn complete
After puzzle 3, the coach card shows «3 من 3. فكرة الشوكة الآن في ذاكرتك.» / "3 of 3. The fork is now in your memory." (or «2 من 3. اللغز الذي فاتك سيعود غداً.» / "2 of 3. The one you missed comes back tomorrow.").

### S2 tap count
Show me puzzles 1 + Next ×2 + Next to Review 1 = **4 taps + 3 moves** (for 1-move puzzles).

---

## S3 Review «راجع»: 2–4 positions that are due

### S3a Position

```
┌──────────────────────────────────────┐
│ ✕   Review · Step 3 of 4        ⓘ ⋮ │
│ ▬▬▬▬▬▬▬▬ ▬▬▬▬▬▬▬▬ ▬▬▬▬▭▭▭▭ ▭▭▭▭▭▭▭▭ │
│ 2 of 3 · from your game vs Sara ·    │  context line
│ 6 days ago                           │
│ ┌──────────────────────────────────┐ │
│ │       BOARD — Black to move      │ │
│ └──────────────────────────────────┘ │
│ ┌ (◎) ─────────────────────────────┐ │
│ │ You've seen this one. What do you│ │
│ │ play?                            │ │
│ │ Last time: found it with a hint. │ │  bodySmall, textSecondary
│ └──────────────────────────────────┘ │
│ [  Hint  ]               Show answer │
└──────────────────────────────────────┘
```

| Element | AR / EN |
|---|---|
| Context | «2 من 3 · من مباراتك ضد Sara · قبل 6 أيام» / "2 of 3 · from your game vs Sara · 6 days ago"; for a puzzle: «2 من 3 · لغز الشوكة · قبل 6 أيام» |
| Prompt | «رأيت هذا الموقف من قبل. ماذا تلعب؟» / "You've seen this one. What do you play?" (never repeats the original explanation: that would give the answer away) |
| Last time | «آخر مرة: وجدتها بتلميح.» / "Last time: found it with a hint."; «آخر مرة: وجدتها.» / "Last time: you found it."; «آخر مرة: لم تجدها.» / "Last time: you didn't find it." |

### S3b After the answer: grading

Shah grades the **move**; he grades **how it felt**. This is honest spaced repetition with one tap.

**If he found it** (first try, with or without a hint), the coach card turns `successContainer` with one line («صحيح! Qd4 تهاجم الحصان والقلعة.») and the **RecallRatingBar** appears in place of the action row:

```
│ How well did you know it?            │  bodySmall, textSecondary (bar title)
│ ┌────────┐┌────────┐┏━━━━━━━━┓┌────────┐
│ │Guessed ││ Hard   │┃ Knew it┃│ Easy   │  label (label style)
│ │Tomorrow││In 2 day│┃In 5 day┃│In 2 wks│  interval (bodySmall)
│ └────────┘└────────┘┗━━━━━━━━┛└────────┘
```

| Button | FSRS grade | AR label / interval example | EN label / interval example | Look |
|---|---|---|---|---|
| ① | Again | «خمّنتها» / «غداً» | "Guessed" / "Tomorrow" | Outline |
| ② | Hard | «بصعوبة» / «بعد يومين» | "Hard" / "In 2 days" | Outline |
| ③ | Good | «عرفتها» / «بعد 5 أيام» | "Knew it" / "In 5 days" | **Primary** (the default, the only filled button) |
| ④ | Easy | «سهلة جداً» / «بعد أسبوعين» | "Easy" / "In 2 weeks" | Outline |

- The interval under each button is computed live by the scheduler for **this** position and worded per [00 §5.2](00-OVERVIEW.md).
- **If a hint was used**, ④ Easy is not offered (3 buttons, equal widths) and ② Hard becomes the primary. A caption under the bar: «استخدمت تلميحاً، لذلك سنعيدها قريباً.» / "You used a hint, so it comes back soon."
- **One tap records the grade and advances** to the next position (or to the step-complete state). The rating bar slides out (`short`, exit) and the next position slides in from the inline-end (`medium`).
- **Undo:** a snackbar «سُجّلت: عرفتها · موعدها بعد 5 أيام» / "Saved: Knew it · back in 5 days" with action «تراجع» / "Undo" for 8s (§8.14). Undo returns to the graded position with the bar shown.

**If he didn't find it** (a wrong first move, or «أرني الحل»): no rating bar. Shah records **Again** itself, because the move already answered the question. The card shows the refutation/answer as in S1b, then:

> ◷ «سنعيدها إليك غداً.» / "We'll bring it back tomorrow."

Primary «الموقف التالي» / "Next position". Ghost «كانت ضغطة خاطئة» / "That was a mis-tap": allowed **once per position**, only when the wrong move was a wrong first move (not after «أرني الحل»). It undoes the move with no record, and he plays again.

**Why four buttons and not two:** the objective asks for honest self-assessment, and "found it but guessed" is a real case at 700. The labels are feelings, not FSRS words.

### S3c Review step states

| State | AR / EN | Primary |
|---|---|---|
| Loading | board skeleton | — |
| Nothing due | Not opened from the hub (step is `rest`). From a stale link: empty state with the crown-dots circle «لا شيء للمراجعة اليوم» / "Nothing to review today"; body «ذاكرتك بخير. أقرب موعد: الثلاثاء.» / "Your memory is fresh. The next one is on Tuesday." | «التالي: العب» |
| First day | Same layout: «المراجعة تبدأ غداً» / "Reviews start tomorrow"; body «ما صحّحته اليوم يعود إليك غداً.» / "What you fixed today comes back tomorrow." | «التالي: العب» |
| More than 4 due | Step shows 4. At step end: card line «بقي 3 مواقف حان وقتها.» / "3 more are due." + ghost «راجع المزيد» / "Review more" (optional, doesn't affect the session) | «أنهِ الجلسة» |
| Position's game deleted | The position still works (it is stored with its FEN). The context line drops the game: «من مبارياتك · قبل 6 أيام» | — |
| Error (scheduler / DB) | Error state «تعذّر حفظ تقدّمك» / "Couldn't save your progress" + «حاول مرة أخرى»; the grade is kept in memory and retried; never lost silently | «حاول مرة أخرى» |
| Offline | Works fully | — |
| Complete | «راجعت 3 مواقف. أقرب موعد: غداً (2).» / "You reviewed 3 positions. Next: tomorrow (2)." | «أنهِ الجلسة» / "Finish session" → R |

### S3 tap count
Per position: 1 move + 1 rating tap (which advances). **3 positions = 3 taps + 3 moves.** Missed position: 1 move + 1 "Next".

---

## S4 Play «العب»: one Rapid game, the bridge to tomorrow

### S4a Plan

```
┌──────────────────────────────────────┐
│ ✕   Play · Step 4 of 4          ⓘ    │
│ ▬▬▬▬▬▬▬▬ ▬▬▬▬▬▬▬▬ ▬▬▬▬▬▬▬▬ ▬▬▭▭▭▭▭▭ │
│                                      │
│ One Rapid game                       │  headline
│ Play one game at 10+5. Take your     │  body
│ time; you have it.                   │
│ ┌──────────────────────────────────┐ │
│ │ YOUR PLAN FOR THIS GAME          │ │  card (surface, e0), eyebrow labelSmall
│ │ ① Before every move: checks,     │ │  2–3 numbered lines from today's session
│ │   captures, threats.             │ │
│ │ ② Watch your knights: today's    │ │
│ │   idea was the fork.             │ │
│ └──────────────────────────────────┘ │
│ ┌ ↻ When it ends, Shah reviews it  ┐ │  info banner (primaryContainer)
│ │   and tomorrow's Fix comes from it│ │
│ └──────────────────────────────────┘ │
│ Shah doesn't help during a game.     │  caption, textSecondary
│                                      │
│ [     Play on Chess.com  ↗       ]   │  PRIMARY (open-in icon, auto-mirrored)
│ [     Play the engine here       ]   │  secondary (tonal)
│            Not today                 │  ghost
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| Title | «مباراة سريعة واحدة» / "One Rapid game" | — |
| Body | «العب مباراة واحدة بنظام 10+5. خذ وقتك.» / "Play one game at 10+5. Take your time." | — |
| Plan eyebrow | «خطتك لهذه المباراة» / "Your plan for this game" | — |
| Plan line ① (always) | «قبل كل نقلة: الكش، الأكل، التهديد.» / "Before every move: checks, captures, threats." | — |
| Plan line ② (from today's focus) | e.g. «انتبه لقطعك غير المحمية.» / "Watch for undefended pieces." or «ابحث عن الشوكات: فكرة اليوم.» / "Look for forks: today's idea." | — |
| Banner | «عندما تنتهي، يراجعها شاه، وتأتي خطوة «صحّح» في الغد منها.» / "When it ends, Shah reviews it and tomorrow's Fix comes from it." | — |
| Fair-play line | «شاه لا يساعد أثناء المباراة.» / "Shah doesn't help during a game." | — |
| Play on Chess.com | «العب على Chess.com» / "Play on Chess.com" | Opens Chess.com's play page as a link (`ACTION_VIEW`). Android hands it to the Chess.com app if it handles the link, else the browser. Shah cannot pre-select 10+5 (the body tells him) |
| Play the engine here | «العب ضد المحرّك هنا» / "Play the engine here" | → P1 setup sheet preset: suggested level, Random colour, **10+5**, hints off, takebacks off ("game conditions") |
| Not today | «ليس اليوم» / "Not today" | Marks ④ `skipped`, returns to Today. No guilt copy |

### S4b Waiting for the game (back from Chess.com)

When Shah returns to the foreground after «العب على Chess.com», the step screen (or Today's compact card, if he lands there) shows:

| State | AR / EN | Primary / action |
|---|---|---|
| Looking | «نبحث عن مباراتك الجديدة…» / "Looking for your new game…" (sync runs; spinner in the card) | — |
| Found, analysing | «وجدناها: ضد Karim · فوز. نحلّلها الآن (40%).» / "Found it: vs Karim · Win. Analysing now (40%)." | ④ is marked done at this point |
| Found, ready | «مراجعتها جاهزة. هل تكرّر خطأ اليوم؟» / "Its review is ready. Did today's mistake repeat?" | «افتح» / "Open" → R1 Summary with D1 |
| Not found yet | «لم تنتهِ بعد، أو لم تصل بعد. سنلتقطها عند انتهائها.» / "Not finished yet, or not synced yet. We'll pick it up when it ends." | «حاول الآن» / "Check now" (secondary); the step stays open |
| Wrong time class | A new game was found but it isn't Rapid: «وجدنا مباراة خاطفة. تُحتسب أيضاً.» / "We found a Blitz game. It counts too." (we don't police the plan) | — |
| Offline | «أنت غير متصل. لن نجد مباراتك حتى يعود الاتصال.» / "You're offline. We'll find your game when you're back online." | «العب ضد المحرّك هنا» becomes the primary |
| No Chess.com username | The Chess.com button becomes secondary «اربط Chess.com أولاً» / "Link Chess.com first" (→ O2 sheet); the engine button becomes the primary | — |
| Sync paused (v0.1.1 pause guard) | «المزامنة متوقفة في الإعدادات.» / "Sync is paused in Settings." + ghost «افتح الإعدادات» | — |

**Live-game guard:** while a Play step is waiting (Chess.com opened < 2 hours ago and no finished game found), the Coach tab shows the v0.1 live-game reply if he attaches a position from an unfinished game (SCREENS §6). The Play screen itself never shows a board.

### S4 tap count
Plan → Chess.com: **1 tap**. From the Recap: **1 tap** (Recap primary). Back to the reviewed game: 1 tap («افتح»).

---

## Motion summary (all steps)

| Event | Motion |
|---|---|
| Step enters (from hub or previous step) | Push from the inline-end, `medium` (DESIGN-SYSTEM §7.1). The progress bar does not move; only its segment fills |
| Correct answer | Piece lands (160ms), badge pops (spring), card colour crossfades to `successContainer` at `short`, AddedToMemoryChip fades in after 150ms |
| Rating tap | Pressed state (scale 0.97, `micro`), `SegmentTick` haptic, bar exits at `short`, next position enters at `medium` |
| Idea mini-board step | Arrows grow 180ms, piece moves 220ms |
| Reduce motion | Instant changes; crossfades at 60ms max; no pops |

## RTL specifics (all steps)
- StepHeader: ✕ at the start (right in RTL), ⓘ ⋮ at the end. The progress bar's first segment is at the inline-start (right in RTL) and each segment fills from its inline-start edge.
- RecallRatingBar: ① «خمّنتها» at the inline-start (right in RTL) → ④ «سهلة جداً» at the left. It is an ordered scale, so it follows reading direction.
- Context lines: opponent names, ratings, SAN, intervals with digits are LTR-isolated; `النقلة 18`.
- The plan list numbers ①② sit at the inline-start.
- The board, arrows and the idea mini-board never mirror.

## Accessibility (all steps)
- StepHeader title is a heading: «صحّح، الخطوة 1 من 4».
- Board: BOARD §7.4 move input (⋮ → «أدخل نقلة») is always available; after each wrong attempt the live region announces the coach line.
- Rating buttons: «عرفتها. موعدها التالي بعد 5 أيام، الأحد 13 كانون الأول. زر.» / "Knew it. Next review in 5 days, Sunday 13 December. Button." The primary one adds «مقترح» / "suggested".
- The undo snackbar's action is also reachable as a TalkBack custom action on the next position: «تراجع عن التقييم السابق» / "Undo previous rating".
- 200% font: the rating bar becomes a 2×2 grid at `fontScale ≥ 1.5` (08 §4); the coach card grows and the board shrinks to keep the action row visible; the plan card wraps.
- Nothing auto-advances on a timer. Every move-to-next is a tap.
