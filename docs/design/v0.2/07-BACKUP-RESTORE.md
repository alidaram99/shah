# B1 Learning backup and restore «نسخة احتياطية للتعلّم»

_Settings › Data «البيانات» › Learning backup. The player saves a file himself and can restore it on this or a new phone. Shah never uploads it anywhere._
_Components: list rows (§8.17), radio cards (O3 style), Primary/Ghost/Destructive buttons, dialog (§8.11), bottom sheet (§8.10), progress (linear), banners, snackbar._

## B0 What is in the file (and what never is)

Existing product rules shape this: Android backup is off for Shah, keys/tokens are never backed up, and "backing up your Chess.com data off this phone" is listed as *never allowed* (`sources_never_body`, `privacy_never_body` in `strings_trust.xml`). So the learning backup is **his learning record only**.

| Included | Not included |
|---|---|
| Review positions: the position (FEN), the correct move(s), the pattern, and the schedule (next date, history of grades) | Games, PGNs, opponent names, usernames, ratings, game URLs |
| Coach memory corrections: hidden patterns, excluded instances, "mastered" marks, his notes, S1c answers | Analyses (they are re-made from the games) |
| Session history (which steps were done each day) and the streak | AI keys, Lichess token, anything from secure storage |
| Study reminder and session preferences | Chess.com data of any kind beyond the single position each review needs (see Q-B1) |

Positions that came from his games keep a **game reference** that is an opaque hash, so on restore they re-link to the game if that game is on the phone (after sync or import), without the file containing the game.

File: `shah-learning-2026-12-06.json`, `application/json`, typically 10–100 KB.

## B1 Screen

```
┌──────────────────────────────────────┐
│ ←  Learning backup                   │
│ ┌──────────────────────────────────┐ │  info card (primaryContainer)
│ │ Save what the coach remembers to │ │
│ │ a file: your review positions,   │ │
│ │ patterns and streak. Keep it in  │ │
│ │ your Drive or on a computer.     │ │
│ │ Your games aren't in it: they    │ │
│ │ come back when you link Chess.com│ │
│ │ What's included ›                │ │  ghost → B0 table as a sheet
│ └──────────────────────────────────┘ │
│ Last backup: 3 Dec 2026 (3 days ago) │  bodySmall
│ [      Save a backup file        ]   │  PRIMARY
│ ─────────────────────────────────────│
│ RESTORE                              │  group header
│ ⟲ Restore from a file             ›  │  list row → system file picker
│   Adds a backup to this phone.       │
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| Title | «نسخة احتياطية للتعلّم» / "Learning backup" | — |
| Info | «احفظ ما يتذكّره المدرّب في ملف: مواقف المراجعة، والأنماط، والسلسلة. احفظه في Drive أو على حاسوبك. مبارياتك ليست فيه: تعود عندما تربط Chess.com.» / (EN above) | — |
| What's included | «ما الذي يُحفظ؟» / "What's included?" | Sheet with the B0 table in plain words |
| Last backup | «آخر نسخة: 3 كانون الأول 2026 (قبل 3 أيام)» / "Last backup: 3 Dec 2026 (3 days ago)"; never: «لم تحفظ نسخة بعد» / "No backup yet" | — |
| Save | «احفظ ملف النسخة» / "Save a backup file" | System "Create document" (SAF) with the file name prefilled |
| Restore row | «استرجع من ملف» / "Restore from a file"; summary «يضيف نسخة إلى هذا الهاتف.» / "Adds a backup to this phone." | System "Open document" (`application/json`) |

**Entry points:** Settings › Data (row «نسخة احتياطية للتعلّم», summary = last backup); M1 footer «احفظ نسخة احتياطية»; M4 sheet. **Gentle nudge (P1):** if ≥ 50 review positions and no backup in 30 days, M1's footer line becomes `warning` text «آخر نسخة قبل 45 يوماً» / "Last backup 45 days ago". No notification, no banner elsewhere.

## B2 Export flow

| Step | UI | AR / EN |
|---|---|---|
| Picker | System save dialog | — |
| Cancelled | Nothing happens (no snackbar) | — |
| Writing | Primary button loading state (width locked), ≤ 1s typically | — |
| Done | Success banner on B1 with the file name and size (no "open folder" action: the system picker owns the location): «حُفظ shah-learning-2026-12-06.json (24 KB). احتفظ به في مكان آمن.» / "Saved shah-learning-2026-12-06.json (24 KB). Keep it somewhere safe." The last-backup line updates | — |
| Error: write failed | Error banner «تعذّر حفظ الملف. جرّب مكاناً آخر.» / "Couldn't save the file. Try another place." + «حاول مرة أخرى» | — |
| Error: nothing to save | Primary disabled with caption «لا يوجد ما يُحفظ بعد. أنهِ جلسة أولاً.» / "Nothing to save yet. Finish a session first." | — |

Tap count: Me → ⚙ → Data → Learning backup → Save = **4 taps** + the system dialog's Save.

## B3 Restore flow

### B3a Checking the file
After the picker, a full-width sheet (non-dismissible while reading) shows «نقرأ الملف…» / "Reading the file…" with indeterminate progress. Then one of:

### B3b Preview and choice (bottom sheet)

```
│                 ───                  │
│ Restore this backup?                 │  title
│ Saved 3 Dec 2026 · Shah 0.2.0        │  bodySmall
│ ┌──────────────────────────────────┐ │
│ │ 128 review positions             │ │  summary list (bodySmall)
│ │ 6 patterns · 1 hidden            │ │
│ │ Streak 12 days · 40 sessions     │ │
│ └──────────────────────────────────┘ │
│ ◉ Merge (recommended)                │  radio card
│   Keeps everything on this phone and │
│   adds what's new from the file. If  │
│   a position is in both, we keep the │
│   one you reviewed most recently.    │
│ ○ Replace                            │  radio card
│   Deletes the learning record on     │
│   this phone and uses the file's.    │
│   Your games stay.                   │
│ What will change:                    │  titleSmall (updates with the choice)
│ + 34 new positions                   │
│ ↻ 12 updated from the file           │
│ = 82 already up to date              │
│ ⧗ 2 will link after you sync games   │
│ [            Restore             ]   │  primary
│               Cancel                 │  ghost
```

| Element | AR / EN |
|---|---|
| Title | «استرجاع هذه النسخة؟» / "Restore this backup?" |
| Meta | «حُفظت 3 كانون الأول 2026 · شاه 0.2.0» / "Saved 3 Dec 2026 · Shah 0.2.0" |
| Summary | «128 موقفاً للمراجعة» · «6 أنماط · 1 مخفي» · «سلسلة 12 يوماً · 40 جلسة» |
| Merge | «دمج (مُستحسن)» / "Merge (recommended)"; «يُبقي كل ما على هذا الهاتف ويضيف الجديد من الملف. إذا كان الموقف في الاثنين، نُبقي الذي راجعته مؤخراً.» |
| Replace | «استبدال» / "Replace"; «يحذف سجل التعلّم على هذا الهاتف ويستخدم ما في الملف. مبارياتك تبقى.» |
| Change preview (merge) | «+ 34 موقفاً جديداً» / "+ 34 new positions"; «↻ 12 تُحدَّث من الملف» / "↻ 12 updated from the file"; «= 82 محدّثة أصلاً» / "= 82 already up to date"; «⧗ 2 ترتبط بعد مزامنة مبارياتك» / "⧗ 2 will link after you sync games" |
| Change preview (replace) | «سيُحذف: 96 موقفاً، 4 أنماط، سلسلة 5 أيام» / "Will be removed: 96 positions, 4 patterns, 5-day streak" in `danger` text with icon; «سيُضاف: …» |
| Restore | «استرجع» / "Restore". With Replace selected, it opens a **dialog** first (destructive) |

**Replace dialog (§8.11):** «استبدال سجل التعلّم؟» / "Replace your learning record?"; body «سيُحذف ما على هذا الهاتف (96 موقفاً وسلسلة 5 أيام) ويُستبدل بما في الملف. لا يمكن التراجع.» / "What's on this phone (96 positions and a 5-day streak) will be deleted and replaced by the file. This can't be undone."; buttons «إلغاء» / «استبدل» (destructive).

Safety: before **any** restore, Shah writes an automatic local snapshot of the current learning record (kept on the phone, one only). After a restore, the result screen offers «تراجع عن الاسترجاع» / "Undo restore" for the rest of the day.

### B3c Merge rules (shown to him in plain words above; for engineers here)

| Data | Merge |
|---|---|
| Review position (key = normalised FEN + solution move) | Present on one side only → keep it. Both → keep the record with the **later last-review time**; grade histories are unioned and de-duplicated by (position, timestamp) |
| Position's game link | Re-link by opaque game hash to a local game; if absent, the position works by FEN and links later |
| Pattern counts and trends | **Never from the file**: always recomputed from local games |
| Hidden patterns, excluded instances, notes, S1c answers | Union; for the same item, the newer edit wins |
| Mastered marks | Union, earliest date kept |
| Session days (streak) | Union of days; streak recomputed |
| Reminder and session settings | Merge: keep the phone's. Replace: take the file's |

### B3d Result

```
│            ✓                          │  success icon 48dp
│ Restored                              │  title
│ 34 new positions · 12 updated ·       │  body
│ streak 12 days                        │
│ 2 positions will link to their games  │  bodySmall, textSecondary
│ after you sync.                       │
│ [        See what the coach          ]│  primary → M1
│ [        remembers                   ]│
│           Undo restore                │  ghost (rest of the day)
```

Copy: «تمّ الاسترجاع» / "Restored"; «34 موقفاً جديداً · 12 محدّثة · سلسلة 12 يوماً»; «موقفان سيرتبطان بمبارياتهما بعد المزامنة.»; «شاهد ما يتذكّره المدرّب» / "See what the coach remembers"; «تراجع عن الاسترجاع» / "Undo restore".

### B3e Restore errors (each as an error state in the sheet with one action)

| Cause | AR / EN | Action |
|---|---|---|
| Not a Shah learning file | «هذا الملف ليس نسخة احتياطية من شاه.» / "This file isn't a Shah backup." | «اختر ملفاً آخر» / "Choose another file" |
| Made by a newer Shah | «صُنعت هذه النسخة بإصدار أحدث من شاه. حدّث التطبيق أولاً.» / "This backup was made by a newer Shah. Update the app first." | «ابحث عن تحديث» / "Check for updates" (→ U2) |
| Damaged / unreadable | «الملف تالف أو ناقص.» / "The file is damaged or incomplete." + «التفاصيل» (copyable) | «اختر ملفاً آخر» |
| Empty backup | «النسخة فارغة: لا مواقف ولا أنماط.» / "The backup is empty: no positions or patterns." | «إغلاق» |
| Same as phone | «كل ما في الملف موجود على هذا الهاتف.» / "Everything in the file is already on this phone." | «إغلاق» |
| Write failed mid-way | «تعذّر إكمال الاسترجاع. لم يتغيّر شيء.» / "Couldn't finish the restore. Nothing changed." (the restore is one transaction) | «حاول مرة أخرى» |

## B4 Format sketch (for `:core:data`; the owner finalises it)

```json
{
  "format": "shah.learning",
  "version": 1,
  "exportedAt": "2026-12-06T19:04:00+03:00",
  "app": "0.2.0",
  "positions": [
    { "id": "…", "fen": "…", "solution": ["c3d5"], "pattern": "MISSED_THREAT",
      "origin": { "kind": "own_game", "gameRef": "sha256:…", "ply": 35 },
      "schedule": { "due": "2026-12-09", "stability": 4.1, "difficulty": 5.2,
                    "reps": 3, "lapses": 1, "state": "review", "lastReview": "…" },
      "log": [ { "at": "…", "grade": 3, "hints": 0 } ] }
  ],
  "patterns": [ { "code": "HANGING_PIECE", "hidden": false, "masteredAt": null,
                  "excludedInstances": ["sha256:…#35"], "note": null, "reasons": {"didnt_see": 3} } ],
  "days": [ { "date": "2026-12-06", "steps": ["fix","learn","review"] } ],
  "settings": { "reminder": { "on": true, "time": "20:00", "days": [6,0,1,2,3,4,5] } }
}
```

No names, URLs, PGNs, ratings or secrets anywhere in the file. A unit test should assert this (grep the exported JSON for the linked username and the opponent names of all local games).

## RTL, accessibility
- File names and sizes LTR-isolated in Arabic sentences.
- Radio cards are one node each with their explanation: «دمج، مُستحسن، محدد. يُبقي كل ما على هذا الهاتف…».
- The change preview is a list; numbers are read with their words.
- 200% font: radio cards grow; the change preview scrolls inside the sheet; buttons stay pinned.
