# Shah (شاه) Screens: Phase 1 (v0.1)

_Owner: لمسة. 2026-12-06. Uses DESIGN-SYSTEM.md (components §8, states §8.16, RTL §10) and BOARD.md._

**How to read the wireframes.** They are drawn in **English LTR** so the ASCII stays aligned, and every label is given in both languages in the element tables (AR first). The Arabic build is the exact mirror, following DESIGN-SYSTEM §10. The **board, coordinates, SAN, numbers and clocks never mirror**. §0.3 shows one mirrored example.

Each element table lists the element, its Arabic and English copy, and what tapping it does. "→" means "navigates to".

---

## 0. Information architecture

### 0.1 Map

```
First run only
  O1 Welcome + language ─► O2 Chess.com username ─► O3 Import from chesskey ─► Today
                                                     (each step has "Skip")
Bottom navigation (4 tabs, start → end)
  ① Today «اليوم»
       ├─ T1 Moment trainer (full screen, ×3) ─► T2 Moments done ─► T3 Theme puzzle
       └─ "Practice game" ─► P1 Setup sheet ─► P2 Game ─► P3 Result ─► R1 Review
  ② My games «مبارياتي»
       ├─ R1 Game review  [Summary | Moves]  ─► All moves sheet, Retry, Ask coach
       └─ FAB "New game" ─► P1 ─► P2 ─► P3
  ③ Coach «المدرّب»
       └─ C1 Chat (positions open R1-style board; AI settings deep link ─► S2)
  ④ Me «أنا»
       └─ ⚙ ─► S1 Settings ─► S2 AI coach, S3 Board & pieces, Updates (U2), About
Global overlays
  U1 Update sheet (on launch, only at a tab root) · Offline banner · Snackbars
```

**Why 4 tabs, not 5.** Shah is for learning, and Chess.com stays the place to play (BRIEF). So "Play vs engine" is an action (on Today, and the FAB in My games), not a destination. The skeleton's `tab_ask` «اسأل» is renamed to **Coach «المدرّب»**, because a noun tab reads better next to the others and the coach is the product's front door. Strings: `tab_ask` → `tab_coach`.

**Full-screen flows** (no bottom nav): T1–T3, P2, R1, C1 when opened from another screen with a position (pushed), S1–S3, and onboarding.

### 0.2 Navigation rules
- System back: closes a sheet, then exits variation mode (Review), then pops the screen, then goes to the Today tab, then exits the app.
- Leaving a game in progress (P2) asks for confirmation. The game is always saved and can be resumed from My games («متابعة»).
- Deep links (internal): `shah://review/{gameId}?ply=N`, `shah://coach?fen=…&gameId=…&ply=N`, `shah://moment/{id}`.
- A pushed screen remembers its scroll and board position when you return.

### 0.3 Mirroring example (Today, Arabic). Same screen as §2, mirrored:

```
┌──────────────────────────────────────┐
│                                 اليوم│  ← title at the right (start)
│                  السبت، 6 ديسمبر      │
│ ┌──────────────────────────────────┐ │
│ │ ○○●                    لحظتك 1 من 3│ │  progress dots read right→left
│ │    مباراتك ضد Ahmed، النقلة 18 ┌──────┐│ │  thumbnail at the right
│ │                                │board ││ │  (the board image itself is NOT mirrored)
│ │                                └──────┘│ │
│ │ [            جرّب            ]  │ │
│ └──────────────────────────────────┘ │
│ ‹  لغز على نفس الفكرة                 │  chevron points left
├──────────────────────────────────────┤
│   أنا  │ المدرّب │ مبارياتي │  اليوم   │  Today at the far right
└──────────────────────────────────────┘
```

---

## 1. Onboarding (O1–O3)

The goal is to reach a useful Today in under 60 seconds and ≤ 3 screens, with no account or password. Every step can be skipped, and its data can be added later in Settings. The top bar has a step indicator (3 dots, `primary` for current/done) and no back on O1.

### O1 Welcome and language

```
┌──────────────────────────────────────┐
│                                      │
│              • • •                   │  crown dots (saffron), 48dp
│              (king)                  │  brand mark, 96dp
│               Shah                   │  wordmark (AR: شاه)
│    Learn from your own games         │  headline
│    تعلّم من مبارياتك أنت              │  same line in the other language, bodySmall
│                                      │
│ ┌───────────────┐ ┌───────────────┐ │
│ │   العربية      │ │   English     │ │  language cards (radio), 96dp tall
│ │   ◉            │ │   ○           │ │  preselected from system locale
│ └───────────────┘ └───────────────┘ │
│                                      │
│ [            Start               ]   │  primary, large
│ Works offline. No account needed.    │  caption, textSecondary
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| Language card ×2 | «العربية» / "English" (each in its own script, always) | Selects the language and **re-renders the screen live** in that direction |
| Headline | «تعلّم من مبارياتك أنت» / "Learn from your own games" | — |
| Start | «ابدأ» / "Start" | → O2 |
| Footnote | «يعمل بدون إنترنت. لا حاجة لحساب.» / "Works offline. No account needed." | — |

States: none. This screen is static. It honours the system dark theme.

### O2 Chess.com username

```
┌──────────────────────────────────────┐
│  ●○○                         Skip    │  step dots · ghost Skip at end
│                                      │
│ What's your Chess.com username?      │  headline
│ We only read your public games.      │  body, textSecondary
│ We never ask for your password.      │
│                                      │
│ Username                             │  label
│ ┌──────────────────────────────────┐ │
│ │ player_01                      ✓ │ │  input, LTR always; ✓ after verification
│ └──────────────────────────────────┘ │
│ ┌ (A) player_01 · Rapid 690 ───────┐ │  found card (after check)
│ └──────────────────────────────────┘ │
│                                      │
│ [           Continue             ]   │  primary; disabled when empty
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| Skip | «تخطَّ» / "Skip" | → O3. Today will offer linking later |
| Field | label «اسم المستخدم» / "Username"; placeholder «مثال: magnus» / "e.g. magnus" | Text is trimmed and lowercased. IME action "Done" = Continue |
| Continue | «متابعة» / "Continue" | Verifies via the Chess.com public API (`/pub/player/{u}` + stats). Shows the found card, then → O3 after 600ms |

States:
- **Loading:** the button shows a spinner and the field stays editable. After 5s add the caption «جارٍ التحقق من Chess.com…» / "Checking Chess.com…".
- **Not found (404):** field error «لم نجد هذا الاسم في Chess.com. تأكد من الكتابة.» / "We couldn't find this username on Chess.com. Check the spelling."
- **Network error:** warning banner «لا يمكن الوصول إلى Chess.com الآن. يمكنك المتابعة وسنحاول لاحقاً.» / "Can't reach Chess.com right now. You can continue and we'll try later." Continue stays enabled and saves the name unverified.
- **Found:** a card with the initial avatar, the username (LTR) and the Rapid rating (or the best available time control).

### O3 Import from chesskey

```
┌──────────────────────────────────────┐
│  ●●○                         Skip    │
│ Bring your analysed games            │  headline
│ You already analysed games in        │
│ chesskey. Import them so you don't   │
│ wait for analysis again.             │
│ ┌──────────────────────────────────┐ │
│ │ ◉ chesskey on this phone         │ │  radio card; disabled if not detected
│ │   Found 312 games                │ │
│ └──────────────────────────────────┘ │
│ ┌──────────────────────────────────┐ │
│ │ ○ A file from your computer      │ │  radio card; opens system file picker
│ │   .zip or .db exported by chesskey│ │
│ └──────────────────────────────────┘ │
│ chesskey is not changed or deleted.  │  caption
│ [            Import              ]   │  primary
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| Headline | «أحضر مبارياتك المحلَّلة» / "Bring your analysed games" | — |
| Card 1 | «chesskey على هذا الهاتف» / "chesskey on this phone"; sub «وجدنا 312 مباراة» / "Found 312 games" | Selects it. Disabled with «لم نجده على هذا الهاتف» / "Not found on this phone" if not detected |
| Card 2 | «ملف من حاسوبك» / "A file from your computer"; sub «ملف ‎.zip أو ‎.db صدّره chesskey» | Selects it and opens the Storage Access Framework picker |
| Reassurance | «لن نغيّر chesskey أو نحذفه.» / "chesskey is not changed or deleted." | — |
| Import | «استورد» / "Import" | Starts the import (state below) |
| Skip | «تخطَّ — سأحلّل هنا» / "Skip — I'll analyse here" | → Today. If a username exists, Chess.com games sync and are analysed on the phone |

**Import progress** (same screen, content replaced):
```
│            (progress ring 120dp)      │  "120 / 312"
│ Importing your games…                │
│ You can leave this screen; it keeps  │
│ going.                               │
│ [ Continue to Today (secondary) ]    │
```
**Import result:**
```
│  ✓ 312 games imported                 │  success color
│    298 with analysis                  │
│    14 will be analysed on your phone  │
│  ⚠ 3 games couldn't be read  Details ›│  warning; Details → sheet listing them with reasons
│ [            Go to Today         ]    │  primary
```
Errors:
- File unreadable / not a chesskey export: «هذا الملف ليس تصديراً من chesskey.» / "This file isn't a chesskey export." plus "Choose another file".
- Unknown export version: «لا نستطيع قراءة هذه النسخة من chesskey بعد.» / "We can't read this chesskey version yet." plus Details (version string).
- Permission denied (phone source): explanation plus a "Use a file instead" ghost.

> The import mechanism is still being probed by Miro (PLAN-v2 §1), so this screen supports both a phone source and a file source. Q5.

---

## 2. Today «اليوم» (tab ①)

The purpose is to answer "what should I do now?" with **one** action built on his own games.

```
┌──────────────────────────────────────┐
│ Today                                │  large title (headline)
│ Saturday, 6 December                 │  bodySmall, textSecondary
│ ┌──────────────────────────────────┐ │
│ │ YOUR MOMENT · 1 of 3        ●○○  │ │  labelSmall accentText + dots
│ │ ┌──────────┐ vs Ahmed (712)      │ │
│ │ │  board   │ Rapid · 3 Dec       │ │  thumbnail 120dp, inset radius sm,
│ │ │ thumbnail│ Move 18             │ │  your colour at bottom, last-move tint
│ │ └──────────┘                     │ │
│ │ You lost a knight here. Can you  │ │  body (one sentence, no spoiler)
│ │ find the safe move?              │ │
│ │ [            Try it            ] │ │  PRIMARY (the only one on screen)
│ └──────────────────────────────────┘ │
│                                      │
│ Then                                 │  section title (titleSmall)
│ ┌ 🧩 Puzzle: same idea          › ┐  │  list cards
│ ┌ ↺  Continue review: vs Sara   › ┐  │  (only if an unfinished review exists)
│ ┌ ♞  Practice game vs engine    › ┐  │
│                                      │
│ This week                            │
│ ┌──────────────────────────────────┐ │
│ │ (ring 72)  Hanging pieces        │ │  ring = moments solved this week
│ │   5/9      1.4 per game ↓ from 2.1│ │  trend arrow + text, never colour only
│ └──────────────────────────────────┘ │
├──────────────────────────────────────┤
│ ☀ Today | My games | Coach | Me      │
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| Title / date | «اليوم» / "Today"; date in locale format, Western digits | — |
| Hero eyebrow | «لحظتك · 1 من 3» / "Your moment · 1 of 3" | — |
| Hero thumbnail | (board) | Same as Try it |
| Hero context | «ضد Ahmed (712)» / "vs Ahmed (712)", «سريع · 3 ديسمبر» / "Rapid · 3 Dec", «النقلة 18» / "Move 18" | — |
| Hero prompt | Generated per moment type, e.g. «خسرت حصاناً هنا. هل تجد النقلة الآمنة؟» / "You lost a knight here. Can you find the safe move?" | — |
| Try it | «جرّب» / "Try it" | → T1 at this moment |
| Puzzle card | «لغز على نفس الفكرة» / "Puzzle: same idea" | → T3 (theme of the current moment) |
| Continue review | «تابع المراجعة: ضد Sara» / "Continue review: vs Sara" | → R1 at the saved ply |
| Practice game | «مباراة تدريب ضد المحرّك» / "Practice game vs engine" | → P1 sheet |
| Week card | «هذا الأسبوع» / "This week"; «قطع معلّقة: 1.4 لكل مباراة، أقل من 2.1» / "Hanging pieces: 1.4 per game, down from 2.1" | → Me, scrolled to patterns |

**States**
- **No games yet** (skipped import and username): the hero becomes an empty state with the crown-dots circle, «لحظاتك تأتي من مبارياتك» / "Your moments come from your games", body «اربط Chess.com أو استورد من chesskey.» / "Link Chess.com or import from chesskey.", primary «أضف مبارياتي» / "Add my games" → O2/O3 flow (in a sheet), and ghost «العب مباراة تدريب» / "Play a practice game".
- **Preparing** (games present, analysis running): hero skeleton plus the line «نجهّز لحظات اليوم من مبارياتك… (3 من 10 مباريات)» / "Preparing today's moments from your games… (3 of 10 games)" and a linear progress bar. The cards below stay usable.
- **Done for today:** the hero turns into a celebration card: a saffron ring complete, «أنهيت لحظات اليوم! وجدت 2 من 3.» / "Done for today! You found 2 of 3.", and the primary becomes «لغز على نفس الفكرة» / "Puzzle: same idea". The "Then" list drops the puzzle row. It shows confetti-free motion: the ring fills once (reduce motion: static).
- **No moments found** (games analysed, nothing suitable): «لم نجد لحظات جديدة في آخر مبارياتك.» / "No new moments in your recent games." Primary «راجع آخر مباراة» / "Review your latest game".
- **Error** (analysis failed): error state «تعذّر تجهيز لحظات اليوم» / "Couldn't prepare today's moments", body «مبارياتك محفوظة. حاول مرة أخرى.» / "Your games are safe. Try again.", button «حاول مرة أخرى» / "Try again".
- **Offline:** works fully (moments come from local analyses). Only the puzzle card may show «يحتاج إنترنت» / "Needs internet" if the puzzle set isn't cached (Q6).

### T1 Moment trainer (full screen)

```
┌──────────────────────────────────────┐
│ ✕      Moment 1 of 3      ●○○     ⋮  │  close · title · dots · overflow
│ vs Ahmed (712) · Rapid · move 18     │  caption, textSecondary
│ ┌──────────────────────────────────┐ │
│ │                                  │ │
│ │          BOARD (your side down)  │ │  interactive (BOARD §7.3 "Moment")
│ │                                  │ │
│ └──────────────────────────────────┘ │
│ ┌ (◎) ─────────────────────────────┐ │  coach card (surface, e0)
│ │ White to move. In the game you   │ │  body
│ │ played Bd3 and lost the knight.  │ │
│ │ Find a better move.              │ │
│ └──────────────────────────────────┘ │
│                                      │
│ [   Hint   ]          Show answer    │  secondary (start) · ghost (end)
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| ✕ | contentDescription «إغلاق» / "Close" | Back to Today (progress kept) |
| ⋮ | «اقلب الرقعة»، «أدخل نقلة»، «أبلغ عن مشكلة» / "Flip board", "Enter move", "Report a problem" | — |
| Prompt | «دور الأبيض. في المباراة لعبت Bd3 وخسرت الحصان. ابحث عن نقلة أفضل.» / "White to move. In the game you played Bd3 and lost the knight. Find a better move." | — |
| Hint (step 1) | «تلميح» / "Hint" | Shows the **threat**: a dashed threat arrow + «ماذا يهدد الأسود؟» / "What is Black threatening?". The button label becomes «تلميح آخر» / "Another hint" |
| Hint (step 2) | «تلميح آخر» | Hint ring on the piece to move + «حرّك هذه القطعة.» / "Move this piece." |
| Show answer | «أرني الحل» / "Show answer" | Plays the best move (220ms), then the explanation. The moment is marked "revisit" |

**Answer states** (the coach card changes; the board stays):
- **Wrong move:** the piece slides back after 600ms with `snd_try_again`. The card shows the refutation from the engine: «ليست هذه. بعد Nxe5 يلعب الأسود Qd4+ ويكسب الفيل.» / "Not this one. After Nxe5, Black plays Qd4+ and wins the bishop." plus ghost «أرني لماذا» / "Show me why" (animates the refutation line on the board, then returns). After 2 wrong tries the Hint button pulses once.
- **Correct:** the card switches to `successContainer`, shows the "best" badge and `snd_correct`: «تماماً! Nc3 يحمي الحصان ويُبقي التثبيت.» / "Exactly! Nc3 defends the knight and keeps the pin." Buttons: primary «اللحظة التالية» / "Next moment", ghost «لماذا هذه أفضل؟» / "Why is this better?" (expands 1–2 more sentences with best/threat arrows), ghost «اسأل المدرّب» / "Ask the coach" (→ C1 with the position attached).
- **Another good move** (engine says within 0.3 of the best, i.e. "excellent"): «نقلة جيدة أيضاً! الأفضل كانت Nc3 لأن…» / "Good move too! The best was Nc3 because…". It counts as solved.
- **Loading** (engine checking a move, rare > 300ms): the card says «أتحقّق…» / "Checking…" with a spinner, and the board is locked.
- **Error** (engine failure): the card shows «تعذّر التحقق من نقلتك.» / "Couldn't check your move." with "Try again". The move is undone.

### T2 Moments done
A full-screen summary: a 120dp ring «2 من 3», the title «أحسنت!» / "Well done!" (or «بداية جيدة» / "Good start" for 0–1). Then a list of the 3 moments with result icons (✓ found / ↺ revisit, both with text). Primary «لغز على نفس الفكرة» / "Puzzle: same idea", ghost «رجوع لليوم» / "Back to Today".

### T3 Theme puzzle
Same layout as T1. The context line says «لغز · Lichess · تقييم 900 · الفكرة: قطعة معلّقة» / "Puzzle · Lichess · rating 900 · idea: hanging piece". Multi-move puzzles: the opponent's replies animate at 220ms, and the prompt updates «أكمل!» / "Keep going!". After solving: primary «لغز آخر» / "Another puzzle" (max 5 per session, then «يكفي لليوم، أحسنت» / "That's enough for today, well done") and ghost «انتهيت» / "Done".
States: loading (board skeleton + «نجلب لغزاً…» / "Fetching a puzzle…"), offline (if not cached: empty state «الألغاز تحتاج إنترنت» / "Puzzles need internet" + "Try again"), error (generic, "Try again").

---

## 3. Play vs engine

### P1 Setup (bottom sheet, from Today or the My games FAB)

```
┌──────────────────────────────────────┐
│                 ───                  │
│ New game vs engine                   │  title
│                                      │
│ Level                       Level 4  │
│ ●━━━━━━━━○──────────────────────     │  discrete slider 1–10
│ About 1000 · suggested for you       │  caption
│                                      │
│ You play                             │
│ [ ♔ White | ⚄ Random | ♚ Black ]     │  segmented (piece icons from our set)
│                                      │
│ Clock                                │
│ (No clock) (10+5) (15+10) (30+0)     │  filter chips, single select
│                                      │
│ ▸ Options                            │  expandable row
│   Takebacks            [on ]         │
│   Hints                [off]         │
│   Show evaluation      [off]         │
│   Premoves             [off]         │
│                                      │
│ [          Start game            ]   │  primary, large
└──────────────────────────────────────┘
```

| Element | AR / EN | Action / rule |
|---|---|---|
| Title | «مباراة جديدة ضد المحرّك» / "New game vs engine" | — |
| Level slider | «المستوى» / "Level"; value «المستوى 4» / "Level 4"; caption «حوالي 1000 · مقترح لك» / "About 1000 · suggested for you" | Levels 1–10 ≈ 400, 600, 800, 1000, 1200, 1400, 1600, 1800, 2000, 2400+. "Suggested" = the first level above his Chess.com rapid rating (else 4). The engineering mapping to Stockfish limits is not shown |
| Colour | «الأبيض / عشوائي / الأسود» / "White / Random / Black" | Default: Random |
| Clock | «بدون ساعة»، «10+5»، «15+10»، «30+0» / "No clock", … | Default: No clock. Times are LTR |
| Options | «خيارات» / "Options" (collapsed by default) | — |
| Takebacks | «التراجع عن النقلة» / "Takebacks" | default on |
| Hints | «تلميحات» / "Hints" | default off |
| Show evaluation | «إظهار التقييم» / "Show evaluation" | default off |
| Premoves | «نقلات مسبقة» / "Premoves" | default off |
| Start game | «ابدأ المباراة» / "Start game" | → P2. Last settings are remembered |

### P2 Game

```
┌──────────────────────────────────────┐
│ ←   Practice · Level 4           ⋮   │  small top bar
│ (⚙) Engine · ~1000   ♟♟ +2    9:42   │  opponent strip (clock only if timed)
│ ┌──────────────────────────────────┐ │
│ │                                  │ │
│ │              BOARD               │ │  edge-to-edge
│ │                                  │ │
│ └──────────────────────────────────┘ │
│ (A) player_01 · 690       ♞   10:00  │  your strip
│ 1.e4 e5 2.Nf3 Nc6 [3.Bc4]            │  move strip
│                                      │
│         Your move                    │  status line (bodySmall, centred)
│                                      │
│ [⚑ Resign] [½ Draw] [↶ Undo] [💡 Hint]│  action bar: 4 equal icon+label ghost buttons
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| ← | «رجوع» / "Back" | If the game is in progress: dialog «هل تغادر المباراة؟ ستُحفظ ويمكنك متابعتها من مبارياتي.» / "Leave the game? It's saved and you can continue it from My games." [«ابقَ» Stay] [«غادر» Leave] |
| ⋮ | «اقلب الرقعة»، «الأصوات»، «أدخل نقلة» / "Flip board", "Sounds", "Enter move" | — |
| Opponent strip | «المحرّك · حوالي 1000» / "Engine · ~1000" | While thinking, three pulsing crown dots after the name. TalkBack: «المحرّك يفكّر» |
| Status line | «دورك» / "Your move"; «المحرّك يفكّر…» / "Engine is thinking…"; «كش!» / "Check!" | — |
| Resign | «استسلام» / "Resign" | Dialog «هل تريد الاستسلام؟» [«إلغاء» Cancel] [«استسلم» Resign (destructive)] |
| Draw | «تعادل» / "Draw" | Offers a draw. The engine accepts per eval. Snackbar «رفض المحرّك التعادل» / "The engine declined the draw" or → P3 |
| Undo | «تراجع» / "Undo" | Undoes your last move + the engine reply. Hidden if Takebacks is off. Disabled on move 1 |
| Hint | «تلميح» / "Hint" | 1st tap: hint ring on a piece. 2nd tap: best arrow. Hidden if Hints is off. Hints used are recorded for the review |

States:
- **Starting engine:** the board is shown but locked. The opponent strip says «يستعد…» / "Getting ready…". If it isn't ready in 10s, show the error below.
- **Engine error:** full-screen error state «تعذّر تشغيل المحرّك» / "The engine couldn't start", body «أعد فتح التطبيق. إذا تكرر، أبلغنا.» / "Restart the app. If it keeps happening, tell us.", buttons «حاول مرة أخرى» / "Try again" and ghost «أبلغ عن مشكلة» / "Report a problem".
- **Resumed game:** a snackbar «تابعنا مباراتك من حيث توقفت» / "Picked up where you left off".
- **Low time:** see the player strip (DESIGN-SYSTEM §8.15).
- **Promotion:** picker per DESIGN-SYSTEM §8.12.

### P3 Result (bottom sheet, non-dismissible by swipe; ✕ at top-end)

```
│                 ───                ✕ │
│              You won!                │  display
│          by checkmate · 34 moves     │  bodySmall
│   (A) player_01   1 – 0   Engine L4  │  scores in notation style
│ [       Review this game         ]   │  primary
│ [          Rematch               ]   │  secondary
│          New settings                │  ghost
```

| Element | AR / EN | Action |
|---|---|---|
| Title | «فزت!» / "You won!"; «فاز المحرّك» / "The engine won"; «تعادل» / "Draw" | — |
| Reason | «بكش مات»، «بالاستسلام»، «بنفاد الوقت»، «بالتكرار»، «بنقص القطع»، «باتفاق» / "by checkmate", "by resignation", "on time", "by repetition", "insufficient material", "by agreement"; «· 34 نقلة» | — |
| Review this game | «راجع المباراة» / "Review this game" | → R1 (Summary). Analysis starts immediately |
| Rematch | «مباراة أخرى» / "Rematch" | Same settings; with Random colour it re-rolls |
| New settings | «إعدادات جديدة» / "New settings" | → P1 |

Played games are saved to My games with the source «شاه» / "Shah".

---

## 4. Game review «مراجعة المباراة» (R1)

The goal: understand the **2–3 moments that decided the game**, and retry them, not read 80 comments.

The top bar is shared by both tabs:
```
│ ←  vs Ahmed (712) · Lost         ⋮   │  title: opponent + result word
│    Rapid 10+5 · 3 Dec 2026           │  subtitle
│ [     Summary     |     Moves     ]  │  segmented, full width
```
Overflow ⋮: «كل النقلات» / "All moves" (move table sheet), «اقلب الرقعة» / "Flip board", «انسخ PGN» / "Copy PGN", «انسخ الموقف (FEN)» / "Copy position (FEN)", «افتح في Chess.com» / "Open on Chess.com" (only for Chess.com games; opens the game URL in the browser), «احذف المباراة» / "Delete game" (Shah games only, with a dialog).

The screen opens on **Summary** the first time, and later on **Moves** at the last viewed move.

### R1a Summary

```
┌──────────────────────────────────────┐
│ (top bar + segmented as above)       │
│ ┌ (◎) ─────────────────────────────┐ │  coach summary card (coachBubble style)
│ │ You were better until move 18.   │ │
│ │ One undefended knight decided    │ │
│ │ the game.                        │ │
│ └──────────────────────────────────┘ │
│     You (A)              Ahmed (H)   │
│      71                   78         │  number style; label "Accuracy"
│   Accuracy              Accuracy     │
│ ┌──────────────────────────────────┐ │
│ │ ‾‾‾‾‾\__  ◆      ◆    _/‾‾       │ │  eval graph 120dp, white-area/black-area,
│ │       ‾‾\_____/‾‾‾‾‾‾            │ │  key-moment diamonds; tap = jump to Moves
│ └──────────────────────────────────┘ │
│ Key moments                          │  section title
│ ◆ 18. Bd3   [??] Lost a knight    ›  │  list rows (72dp); badge + one-line reason
│ ◆ 24...Qe7  [miss] Missed mate in 2 › │
│ ◆ 31. Rf1   [?] Let the pawn run   › │
│ ▸ All move types                     │  expandable: grid of counts (both sides)
│                                      │
│ [         Start review           ]   │  primary, sticky at bottom
│        Retry key moments             │  ghost
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| Coach summary | 1–2 template sentences grounded in engine facts, e.g. «كنت أفضل حتى النقلة 18. حصان بلا حماية حسم المباراة.» | Tap → C1 with the game attached («اسأل المدرّب عن هذه المباراة») |
| Accuracy | «الدقّة» / "Accuracy" | Tap → an info sheet explaining what accuracy means in one paragraph |
| Eval graph | x = moves (follows reading direction), y = advantage (top = White). The area under the curve is `evalWhite`/`evalBlack`, with a 1dp `outlineStrong` midline. Key moments are diamonds in their badge colour. The curve has a 2dp `outlineStrong` contour and the graph a 1dp frame, so it stays visible where White's share is ~100% (the fill is then the page colour in light). **Unmeasured positions are never filled in with numbers** (the engine stops on a forced mate): the graph always spans the whole game; before the first measurement nothing is drawn; between two measurements a dashed straight line joins them; after the last measurement a dashed line holds flat at the last measured value. An end-cap marks where the measurements stop, with the label "Mate found · analysis stopped" (last measurement was a mate) or "Not analysed from here"; no label while the analysis is still running | Tap/drag scrubs and opens Moves at that ply. TalkBack: a summary sentence + "Open moves" |
| Key moment row | «لحظة مهمّة» / "Key moment"; reason text per type | → Moves at that ply |
| All move types | «كل أنواع النقلات» / "All move types" | Expands a 10-row table: badge, name, You count, Opponent count |
| Start review | «ابدأ المراجعة» / "Start review" | → Moves at the first key moment |
| Retry key moments | «أعد تجربة اللحظات المهمّة» / "Retry key moments" | → T1-style trainer over this game's key moments (his mistakes only) |

### R1b Moves

```
┌──────────────────────────────────────┐
│ (top bar + segmented)                │
│ (H) Ahmed · 712            ♟ +1      │  opponent strip (no clocks; clock-at-move shown as caption if known)
│┃┌─────────────────────────────────┐  │
│┃│                                 │  │  eval bar at inline-start (10dp)
│┃│            BOARD                │  │  badge on destination square
│┃│                                 │  │
│┃└─────────────────────────────────┘  │
│ (A) player_01 · 690                  │
│ …17.Nf3 Qe7 [18.Bd3 ??] Nxe5 19.…    │  move strip, current centred
│ ┌──────────────────────────────────┐ │
│ │ [??] Blunder · 18. Bd3           │ │  coach line card
│ │ The knight on e5 is no longer    │ │  body: max 2 sentences
│ │ protected. Black takes it.       │ │
│ │ (Show best) (Try again) (Ask ›)  │ │  suggestion chips (max 3)
│ └──────────────────────────────────┘ │
│  ⏮     ◀      ◆      ▶      ⏭       │  transport bar 64dp, e2 on surface
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| Coach line: header | badge + «خطأ فادح · 18. Bd3» / "Blunder · 18. Bd3" | — |
| Coach line: body | From the template coach (no AI needed). It always names the concrete consequence: «الحصان في e5 لم يعد محمياً. الأسود يأخذه مجاناً.» | Tapping a move chip previews that position |
| Show best | «أرني الأفضل» / "Show best" | Draws the best arrow, then **plays** the best move + 2 replies at 220ms each on the board (preview mode; the strip shows a «معاينة» / "Preview" chip with «رجوع» / "Back"). Text: «الأفضل: Nc3، يحمي e5.» |
| Try again | «جرّب مرة أخرى» / "Try again" | Goes to the position before the move. The coach line becomes the T1 prompt («ابحث عن نقلة أفضل»), with the same hint ladder and answer states as T1 |
| Ask | «اسأل المدرّب» / "Ask the coach" | → C1 (pushed) with the position + game attached |
| Good-move line | e.g. «[✓] الأفضل · 12. O-O — يُبعد الملك عن الوسط ويربط القلعتين.» | Chips: Ask only |
| Book line | «[book] افتتاح معروف · الافتتاح الإيطالي» / "Book · Italian Game" | — |
| ⏮ / ⏭ | «البداية» / "Start", «النهاية» / "End" | Jump |
| ◀ / ▶ | «السابقة» / "Previous", «التالية» / "Next" | Step. Long-press auto-repeats every 120ms with no animation |
| ◆ | «اللحظة المهمّة التالية» / "Next key moment" | Cycles key moments in order |
| Board move | — | Starts a **variation** (glossary term: «تنويع», never «تفرّع»): the strip shows «تنويع · رجوع للمباراة» / "Variation · Back to game". The engine judges the variation move (≤ 1s) and the coach line comments on it |
| Swipe on board | none | (No swipe gestures on the board. They conflict with drag) |

States:
- **Not analysed yet** (imported without analysis, or just played): an info banner under the segmented control: «نحلّل مباراتك… 34%» / "Analysing your game… 34%" with a linear progress. Badges and the coach line fill in as plies finish. Summary shows skeletons for accuracy/graph/key moments. Board navigation works from the start.
- **Analysis failed:** error banner «تعذّر تحليل المباراة» / "Couldn't analyse this game" + «حاول مرة أخرى» / "Try again". The board and moves still work.
- **Corrupt game** (PGN can't be parsed): full error state «لا نستطيع فتح هذه المباراة» / "We can't open this game" + «انسخ PGN للإبلاغ» / "Copy PGN to report".
- **Loading** (opening the screen): board skeleton + strip skeleton for ≤ 300ms. Beyond that, show a skeleton for the coach line.

### R1c All moves (sheet)
A move table (DESIGN-SYSTEM §8.6b), 90% height, title «كل النقلات» / "All moves". Tapping a move closes the sheet and jumps there.

---

## 5. My games «مبارياتي» (tab ②, G1)

```
┌──────────────────────────────────────┐
│ My games                     🔍   ⟳  │  large title; search; sync
│ (All)(Wins)(Losses)(Draws) (Rapid ▾) │  filter chips, scrolls horizontally
│ December 2026                        │  sticky month header (labelSmall)
│ ┌──────────────────────────────────┐ │
│ │▌[L] vs Ahmed · 712       3 Dec  ›│ │  4dp result stripe at inline-start
│ │▌    Rapid 10+5 · Italian Game     │ │
│ │▌    Accuracy 71 · [??]1 [?]2      │ │  mini badges with counts
│ └──────────────────────────────────┘ │
│ ┌──────────────────────────────────┐ │
│ │▌[W] vs Engine L4         2 Dec  ›│ │  source "Shah"
│ │▌    No clock · Analysing… 40%     │ │  analysis status replaces accuracy
│ └──────────────────────────────────┘ │
│                     [ ＋ New game ]   │  extended FAB, bottom-end
├──────────────────────────────────────┤
│ Today | ▣ My games | Coach | Me      │
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| Search | «ابحث» / "Search" | Expands to a search field in the top bar: opponent name, opening |
| Sync ⟳ | «حدّث من Chess.com» / "Sync from Chess.com" | Fetches new games. Icon spins. Snackbar «أُضيفت 3 مباريات جديدة» / "3 new games added" or «لا مباريات جديدة» / "No new games" |
| Filter chips | «الكل»، «فوز»، «خسارة»، «تعادل» / "All", "Wins", "Losses", "Draws"; time chip «سريع ▾» opens a sheet: «الكل، سريع، خاطف، رصاصي، يومي، بلا ساعة» / "All, Rapid, Blitz, Bullet, Daily, No clock" | Filter (multi-select within each group) |
| Result marker | Letter badge «ف» / "W" (success), «خ» / "L" (danger), «ت» / "D" (textSecondary) + stripe of the same colour; TalkBack «خسارة» | — |
| Row | «ضد Ahmed · 712», «سريع 10+5 · الافتتاح الإيطالي», «الدقّة 71» | → R1. Long-press → sheet: «افتح»، «اسأل المدرّب عن هذه المباراة»، «انسخ PGN»، «احذف» (Shah games only) |
| Source | Caption at the end of line 2: «Chess.com» / «chesskey» / «شاه» (text only, no logos) | — |
| FAB | «مباراة جديدة» / "New game" | → P1. Collapses to an icon on scroll down and expands on scroll up |

States:
- **Empty:** icon circle (board), «لا مباريات بعد» / "No games yet", «استورد من chesskey أو اربط Chess.com.» / "Import from chesskey or link Chess.com.", primary «أضف مبارياتي» / "Add my games", ghost «العب مباراة تدريب» / "Play a practice game".
- **Loading:** 5 skeleton rows.
- **Filtered empty:** «لا خسارات في السريع. رائع!» / "No losses in Rapid. Nice!" (copy adapts per filter) + ghost «امسح الفلاتر» / "Clear filters".
- **Sync error:** warning banner over the cached list: «تعذّر التحديث من Chess.com. مبارياتك المحفوظة هنا.» / "Couldn't sync from Chess.com. Your saved games are here." + «حاول مرة أخرى».
- **No username linked + sync tapped:** sheet with the O2 content.

---

## 6. Coach «المدرّب» (tab ③, C1)

```
┌──────────────────────────────────────┐
│ Coach                 (Basic ▾)   ⋮  │  title; coach-mode chip; overflow
│ ┌ ⓘ You're using the basic coach.  ┐ │  info banner (only without a key),
│ │   Add an AI key for conversation. │ │  dismissible, returns weekly
│ │                         Set up ›  │ │
│ └──────────────────────────────────┘ │
│ (◎) Hi! I looked at your last 20     │  coach bubble
│     games. Hanging pieces cost you 6 │
│     of them. Want to work on that?   │
│     (Yes, show me) (Explain my last  │  suggestion chips
│      game) (What should I study?)    │
│                   ┌───────────────┐  │
│                   │ Why was Bd3 bad?│ │  user bubble
│                   └───────────────┘  │
│ (◎) ┌─────────────┐                  │
│     │ mini board  │ arrows drawn     │  mini-board embed (tap opens board)
│     └─────────────┘                  │
│     After Bd3 the knight on e5 has   │
│     no defender…                     │
│     ✓ Checked by the engine          │  evidence line
├──────────────────────────────────────┤
│ ┌ ▦ Position: vs Ahmed, move 18  ✕ ┐ │  attached-context chip (if any)
│ [＋]  Ask about chess…          [➤]  │  composer: attach · field · send
├──────────────────────────────────────┤
│ Today | My games | ◎ Coach | Me      │
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| Coach-mode chip | «أساسي» / "Basic"; or «Claude · متوسط» / "Claude · Medium"; or «GPT · عالٍ» | Opens a small sheet: current provider/model/effort + «إعدادات المدرّب» / "Coach settings" → S2 |
| ⋮ | «محادثة جديدة» / "New chat", «المحادثات السابقة» / "Previous chats", «إعدادات المدرّب» | — |
| Info banner | «تستخدم المدرّب الأساسي. أضف مفتاح AI لمحادثة حقيقية.» / "You're using the basic coach. Add an AI key for real conversation." + «إعداد» / "Set up" | → S2 |
| Suggestion chips | «نعم، أرني»، «اشرح آخر مباراة»، «ماذا أدرس؟» / "Yes, show me", "Explain my last game", "What should I study?" | Sends that text |
| Mini-board | — | Tap → a full board screen (R1b layout, single position, variation allowed) |
| Move chip | SAN | Shows that move on the nearest mini-board |
| Evidence line | «تم التحقّق بالمحرّك» / "Checked by the engine" | Tap → a sheet with the engine line in SAN + eval (Advanced wording allowed here) |
| Attach ＋ | «أرفق موقفاً» / "Attach a position" | Sheet: «آخر موقف شاهدته»، «اختر مباراة…»، «الصق FEN أو PGN» / "Last position I viewed", "Choose a game…", "Paste FEN or PGN" |
| Field | placeholder «اسأل عن الشطرنج…» / "Ask about chess…" | Multi-line up to 5 lines. Direction = content (TextDirection.Content) |
| Send ➤ | «أرسل» / "Send" (auto-mirrored) | Disabled when empty. While streaming it becomes ■ «إيقاف» / "Stop" |

States:
- **First open (empty):** the coach intro bubble (personalised from the profile if games exist; otherwise «أهلاً! أنا مدرّبك. أستطيع شرح مبارياتك وتمارينك.» / "Hi! I'm your coach. I can explain your games and exercises.") + 3 starter chips.
- **Thinking:** a bubble with three pulsing crown dots + «يفكّر…» / "Thinking…".
- **Using tools:** one line with a spinner: «أراجع مباراتك ضد Ahmed…» / "Looking at your game vs Ahmed…", «أسأل المحرّك…» / "Asking the engine…".
- **Streaming:** text appears with a caret, and Stop is available.
- **Basic coach, unsupported question:** never a dead end. «أستطيع الإجابة على هذا بشكل أفضل مع مفتاح AI. ما أعرفه الآن: …» / "I can answer this better with an AI key. Here's what I know now: …" + chip «إعداد المفتاح» / "Set up key".
- **Errors** (as an error bubble with one action):

| Cause | AR / EN | Action |
|---|---|---|
| Invalid key (401/403) | «رُفض مفتاح AI. تحقّق منه في الإعدادات.» / "Your AI key was rejected. Check it in Settings." | «افتح الإعدادات» → S2 |
| Rate limit / quota (429) | «المزوّد مشغول أو وصلت للحد. حاول بعد دقيقة.» / "The provider is busy or your limit was reached. Try again in a minute." | «حاول مرة أخرى» |
| Network | «لا يوجد إنترنت. المدرّب الأساسي ما زال يساعدك.» / "No internet. The basic coach can still help." | «حاول مرة أخرى» / «استخدم الأساسي» |
| Provider 5xx / timeout | «المزوّد يواجه مشكلة الآن.» / "The provider is having trouble right now." | «حاول مرة أخرى» |
| Context too long | «المحادثة طويلة. ابدأ محادثة جديدة لإجابات أدق.» / "This chat is long. Start a new chat for sharper answers." | «محادثة جديدة» |

- **Live-game guard (hard rule 2):** if the user says they're playing now, or attaches a position from a game in progress on Chess.com (when detectable), the coach replies: «لا أساعد أثناء مباراة جارية. أرسلها لي بعد أن تنتهي وسنراجعها معاً.» / "I don't help during a live game. Send it after it ends and we'll review it together."

---

## 7. Me «أنا» (tab ④, M1)

```
┌──────────────────────────────────────┐
│ Me                               ⚙   │
│ (A)  player_01                       │  56dp initial avatar; username LTR
│      Chess.com Rapid                 │  caption
│      690   ▁▂▃▅▃▂ 30 days            │  number + sparkline (reading direction)
│                                      │
│ Your top patterns                    │  section title
│ from 312 analysed games              │  caption
│ 1  Hanging pieces    ██████  1.4/game │  bar = share; value in text
│    Train this ›                       │  ghost (→ T3 with this theme)
│ 2  Missed threats    ████    0.9/game │
│ 3  2-move tactics    ███     0.6/game │
│                                      │
│ This month                           │
│ (ring) 72      (ring) 14/21  (ring) 23│  72dp rings: Avg accuracy · Moments
│ Accuracy       Moments       Games    │  found · Games analysed
│                                      │
│ Results by colour                    │
│ White  ███████░░░ 52% wins            │
│ Black  █████░░░░░ 41% wins            │
│ Openings you play most          ›    │  → sheet: top 5 openings with W/D/L
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| ⚙ | «الإعدادات» / "Settings" | → S1 |
| Rating | «تقييم Chess.com السريع» / "Chess.com Rapid" | Tap → a sheet with all time controls |
| Patterns | «أكثر أخطائك تكراراً» / "Your top patterns"; «قطع معلّقة»، «تهديدات لم تُرَ»، «تكتيك بنقلتين» / "Hanging pieces", "Missed threats", "2-move tactics"; «1.4 لكل مباراة» | Row → filtered list of key moments of that type (G1 style); «درّب هذا» → T3 |
| Rings | «الدقّة»، «اللحظات»، «المباريات» / "Accuracy", "Moments", "Games" | — |
| Results by colour | «بالأبيض / بالأسود» / "With White / With Black" | — |
| Openings | «افتتاحاتك الأكثر لعباً» / "Openings you play most" | Sheet |

States:
- **No games:** empty state «إحصاءاتك تظهر بعد أول مبارياتك» / "Your stats appear after your first games" + «أضف مبارياتي».
- **Loading:** skeleton for the header, 3 bars, 3 rings.
- **Rating fetch failed:** show the cached value + caption «آخر تحديث قبل 3 أيام» / "Updated 3 days ago" + a small retry icon.
- **Few games (< 10 analysed):** patterns show «نحتاج 10 مباريات محلَّلة على الأقل لنرى الأنماط (لديك 4).» / "We need at least 10 analysed games to see patterns (you have 4)." with a progress bar.

---

## 8. Settings «الإعدادات» (S1–S3)

### S1 Settings root (pushed from Me)

```
┌──────────────────────────────────────┐
│ ←  Settings                          │
│ ACCOUNT                              │  group header (labelSmall, primary)
│ 👤 Chess.com username   player_01  › │
│ ⟳  Sync games         2 min ago   › │
│ ⇩  Import from chesskey            › │
│ COACH                                │
│ ◎  AI coach            Basic       › │  → S2
│ APPEARANCE                           │
│ 🌐 Language             العربية    › │  sheet: العربية / English / System
│ ◐  Theme                System     › │  sheet with segmented
│ ▦  Board and pieces    Lapis · cburnett › │  → S3
│ SOUND AND VIBRATION                  │
│ ♪  Sounds                     [on ]  │
│ 〰 Vibration                  [on ]  │
│ 🔔 Coach reply sound          [off]  │
│ ACCESSIBILITY                        │
│ ⇋  Reduce motion              [off]  │
│ UPDATES                              │
│ ⬆  Check for updates   v0.1.0      › │  → U2 states inline
│ ⟳  Check automatically        [on ]  │
│ ABOUT                                │
│ ⓘ  About Shah                     › │  version, GPL notice, source link
│ 📄 Licences                        › │  fonts, pieces, Stockfish, libraries
│ 🔒 Privacy                         › │  what stays on the phone
│ ✉  Report a problem               › │  copies diagnostics (no keys) + opens share sheet
│ ADVANCED                             │
│ ⚙  Analysis quality  Balanced      › │  Fast / Balanced / Deep (technical words allowed here)
│ 🗑 Clear analysis cache            › │  dialog
└──────────────────────────────────────┘
```

Row copy (AR / EN): «اسم المستخدم في Chess.com» / "Chess.com username"; «مزامنة المباريات» / "Sync games" (summary «منذ دقيقتين» / "2 min ago"); «استيراد من chesskey» / "Import from chesskey" (→ O3 as a pushed screen); «المدرّب الذكي» / "AI coach" (summary «أساسي» / "Basic", or «Claude · متوسط»); «اللغة» / "Language"; «المظهر» / "Theme" («النظام / فاتح / داكن» / "System / Light / Dark"); «الرقعة والقطع» / "Board and pieces"; «الأصوات» / "Sounds"; «الاهتزاز» / "Vibration"; «صوت رد المدرّب» / "Coach reply sound"; «تقليل الحركة» / "Reduce motion"; «البحث عن تحديث» / "Check for updates"; «فحص تلقائي» / "Check automatically"; «عن شاه» / "About Shah"; «التراخيص» / "Licences"; «الخصوصية» / "Privacy"; «أبلغ عن مشكلة» / "Report a problem"; «متقدّم» / "Advanced"; «جودة التحليل» / "Analysis quality" («سريع / متوازن / عميق»); «مسح ذاكرة التحليل» / "Clear analysis cache".

### S2 AI coach «المدرّب الذكي»

```
┌──────────────────────────────────────┐
│ ←  AI coach                          │
│ ┌──────────────────────────────────┐ │  info card (primaryContainer)
│ │ Shah works fully without AI. Add │ │
│ │ your own key from Anthropic or   │ │
│ │ OpenAI for real conversations.   │ │
│ │ You pay the provider directly.   │ │
│ │ Your key stays on this phone,    │ │
│ │ encrypted.                       │ │
│ └──────────────────────────────────┘ │
│ PROVIDER                             │
│ ◉ None — basic coach                 │  radio rows (56dp)
│ ○ Anthropic (Claude)                 │
│ ○ OpenAI (GPT)                       │
│ ─── shown when a provider is chosen ─│
│ API KEY                              │
│ ┌──────────────────────────────┐[Paste]│  secret field (§8.13)
│ │ ••••••••••••••••3f9A          │      │
│ └──────────────────────────────┘      │
│ Saved on this phone, encrypted.       │  caption (success icon)
│ Where do I get a key? ›               │  ghost link → provider console in browser
│ MODEL                                │
│ [ Claude …                      ▾ ]  │  dropdown (exposed menu)
│ THINKING EFFORT                      │
│ [ Low | Medium | High ]              │  segmented
│ Higher = smarter answers, slower and │  caption
│ costs more.                          │
│ ANSWER LENGTH                        │
│ [ Short | Normal | Long ]            │  segmented
│ ▸ Advanced                           │  creativity slider; custom endpoint URL
│ [        Test connection         ]   │  primary
│ ✓ Connected · replied in 1.2 s       │  result row
│            Remove key                │  ghost, danger text
└──────────────────────────────────────┘
```

| Element | AR / EN | Action / rule |
|---|---|---|
| Provider | «بلا — المدرّب الأساسي»، «Anthropic (Claude)»، «OpenAI (GPT)» / "None — basic coach", … | Changing provider keeps each provider's key separately |
| API key | «مفتاح API» / "API key"; placeholder «الصق المفتاح هنا» / "Paste your key here"; button «لصق» / "Paste" | Saved on Done/blur, encrypted with Android Keystore (AES-GCM). Only the last 4 characters are ever shown. Shah never logs it, never sends it anywhere except the chosen provider, and never puts it in diagnostics |
| Saved caption | «محفوظ على هذا الهاتف ومشفّر.» / "Saved on this phone, encrypted." | — |
| Get a key | «من أين أحصل على مفتاح؟» / "Where do I get a key?" | Opens the provider's console URL in the browser |
| Model | «النموذج» / "Model" | The list is fetched from the provider's models endpoint after a valid key. Before that it shows the curated presets from `:core:coach`. A default is pre-selected (Q7) |
| Thinking effort | «مستوى التفكير» / "Thinking effort": «منخفض / متوسط / عالٍ» / "Low / Medium / High" | Mapped per provider/model in `:core:coach` (Anthropic effort/thinking; OpenAI reasoning effort). If the model doesn't support it: disabled + caption «هذا النموذج لا يدعم مستوى التفكير» / "This model doesn't support thinking effort" |
| Answer length | «طول الإجابة» / "Answer length": «قصيرة / عادية / طويلة» / "Short / Normal / Long" | Maps to a max-output setting (engineering). The word "token" is not shown |
| Advanced › Creativity | «الإبداع» / "Creativity" slider 0–1 (default 0.3) | Disabled with a caption when the provider rejects temperature together with thinking |
| Advanced › Endpoint | «عنوان مخصص (اختياري)» / "Custom endpoint (optional)" | URL field, LTR |
| Test connection | «اختبر الاتصال» / "Test connection" | Sends one tiny request. The button shows a loading state |
| Result row | ✓ «متصل · ردّ خلال 1.2 ث» / "Connected · replied in 1.2 s" | — |
| Remove key | «احذف المفتاح» / "Remove key" | Dialog «حذف المفتاح من هذا الهاتف؟ سيعود المدرّب للوضع الأساسي.» / "Remove the key from this phone? The coach goes back to basic." [«إلغاء»] [«احذف» destructive] |

Test results (row under the button, with an icon + text):

| Result | AR / EN |
|---|---|
| OK | «متصل · ردّ خلال 1.2 ث» / "Connected · replied in 1.2 s" |
| 401/403 | «المفتاح غير صحيح أو منتهي.» / "The key is wrong or expired." |
| Model not available | «هذا النموذج غير متاح لحسابك. اختر نموذجاً آخر.» / "This model isn't available on your account. Pick another." |
| 429 | «وصلت للحد أو المزوّد مشغول. حاول لاحقاً.» / "Limit reached or provider busy. Try later." |
| Network | «لا يوجد اتصال بالإنترنت.» / "No internet connection." |
| Other | «حدث خطأ غير متوقع.» / "Something unexpected happened." + «التفاصيل» (status code, provider message; never the key) |

Privacy line at the bottom (caption): «يُرسل إلى المزوّد: سؤالك، والمواقف، وملخص مبارياتك. لا نملك كلمة سر Chess.com.» / "Sent to the provider: your question, positions, and a summary of your games. We never have your Chess.com password."

### S3 Board and pieces «الرقعة والقطع»
- **Live preview** at the top: a 240dp board in a fixed position (with a last move, a legal dot and one badge) that updates instantly.
- **Board theme:** a 2×2 grid of 4 swatch tiles (each a 2×2-square mini board), with the name below and the selected one ringed in `primary` 2dp.
- **Pieces:** 2 tiles, «cburnett» and «merida» (names as-is), each showing a king and a knight.
- **Coordinates:** «داخل الرقعة / بلا» / "Inside / Off" (segmented).
- **Switches:** «إظهار النقلات الممكنة» / "Show legal moves" (on), «إظهار رقم التقييم» / "Show evaluation number" (off), «نقلات مسبقة» / "Premoves" (off).
- **Notation:** «حروف (Nf3) / رموز (♘f3)» / "Letters (Nf3) / Figurines (♘f3)" (default Letters).

---

## 9. Updates (U1 sheet, U2 settings states)

### U1 Update available (bottom sheet)
Shown at launch (checked at most every 24h) **only when the user is at a tab root**, never over T1/P2/R1/C1 streaming. If it is dismissed, it isn't shown again for this version for 3 days. A small dot appears on Me › ⚙ › Check for updates meanwhile.

```
│                 ───                  │
│ • • •                                │  crown dots
│ New version 0.2.0                    │  title
│ 14.2 MB · 12 Dec 2026                │  caption
│ What's new                           │  titleSmall
│ • The coach remembers your mistakes  │  from the manifest, localized (AR/EN)
│ • Faster game review                 │
│ [          Update now            ]   │  primary
│               Later                  │  ghost
```

| Element | AR / EN | Action |
|---|---|---|
| Title | «نسخة جديدة 0.2.0» / "New version 0.2.0" | — |
| What's new | «ما الجديد» / "What's new" | Manifest `notes.ar` / `notes.en`, max 5 bullets |
| Update now | «حدّث الآن» / "Update now" | Starts the download (states below) |
| Later | «لاحقاً» / "Later" | Dismiss |

**Flow states (same sheet; swipe-dismiss disabled while working):**

| State | UI | AR / EN |
|---|---|---|
| Downloading | Linear progress + «6.1 من 14.2 MB» + ghost «إلغاء» / "Cancel" + ghost «أكمل في الخلفية» / "Continue in background" (download continues with a system notification) | «جارٍ التنزيل…» / "Downloading…" |
| Verifying | Indeterminate progress | «نتحقّق من الملف…» / "Checking the file…" (SHA-256 + signer match) |
| Ready | Primary «ثبّت» / "Install" | «جاهز للتثبيت» / "Ready to install" |
| Needs permission (first time) | Explainer with 2 numbered steps + primary «افتح الإعدادات» / "Open settings" (ACTION_MANAGE_UNKNOWN_APP_SOURCES). On return, it continues automatically | «اسمح لشاه بتثبيت التحديثات» / "Allow Shah to install updates"; «هذا مطلوب مرة واحدة فقط.» / "You only need to do this once." |
| Installing | Hands over to the system installer | — |
| Error: network | Error row + «حاول مرة أخرى» | «توقّف التنزيل. تحقّق من الإنترنت.» / "Download stopped. Check your internet." |
| Error: checksum/signature | Error row + «حاول لاحقاً» | «الملف لم يجتز فحص الأمان، لذلك لن نثبّته.» / "The file didn't pass our safety check, so we won't install it." |
| Error: storage | Error row | «لا توجد مساحة كافية. حرّر 30 MB وحاول مرة أخرى.» / "Not enough space. Free 30 MB and try again." |
| Required update (manifest `minSupported` > current) | Same sheet, no "Later", not dismissible | «هذا التحديث مطلوب لمتابعة الاستخدام.» / "This update is required to keep using Shah." |

### U2 Settings › Check for updates (row states)
- Idle: summary «الإصدار 0.1.0» / "Version 0.1.0".
- Checking: a trailing spinner, summary «جارٍ البحث…» / "Checking…".
- Up to date: summary «لديك أحدث إصدار» / "You're up to date" (for 5s).
- Available: summary «يتوفّر 0.2.0» in `primary` with a dot. Tap → U1.
- Error: summary «تعذّر البحث عن تحديث» / "Couldn't check for updates" in `danger`. Tap retries.

After a successful update, Today shows a one-time dismissible card: «الجديد في 0.2.0» / "What's new in 0.2.0" with the same bullets.

---

## 10. Global states and copy

| Situation | Pattern | AR / EN |
|---|---|---|
| Offline (any tab) | Info banner, once per session, dismissible | «أنت غير متصل. مبارياتك والمحرّك يعملون.» / "You're offline. Your games and the engine still work." |
| Back online after sync failed | Snackbar | «عاد الاتصال» / "Back online" + «حدّث» / "Sync" |
| Copied | Snackbar | «نُسخ» / "Copied" |
| Generic error fallback | Error state | «حدث خطأ غير متوقع.» / "Something went wrong." + «حاول مرة أخرى» |
| Destructive confirm | Dialog | Title names the action; buttons «إلغاء» + verb |

## 11. Hand-off checklist (per screen, before لمسة's review)
1. All four previews: AR-RTL light, AR-RTL dark, EN-LTR light, EN at 200% font.
2. Empty, loading and error states reachable via a debug menu or previews.
3. No hard-coded colors/sizes (grep for `Color(0x` and `.dp` literals outside `:core:designsystem`).
4. All strings in `values/` and `values-ar/`. No banned words on main screens.
5. TalkBack pass: every control labelled, board squares announced, focus order correct.
6. Screenshots from a real device (Galaxy S25 Ultra) or an emulator at 412×915dp attached to the review request.
