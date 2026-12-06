> **Superseded by «المجلس» (v1.1)** — rejected on 6 Dec; kept for history. See DESIGN-SYSTEM.md "v1.1 «المجلس» deltas".

# H1 Today: the session hub

_v0.2 replaces the v0.1 "Your moment" hero (SCREENS §2) with a session card. The rest of Today keeps its v0.1 role: one answer to "what should I do now?"._
_Components: Hero card (§8.2), Primary button (§8.1), **SessionStepper** (new, [08 §1](08-COMPONENTS-AND-TOKENS.md)), **StreakChip** (new, 08 §3), list cards, skeletons (§8.16), banners (§8.14)._

## 1.1 Layout: session not started (the normal morning)

```
┌──────────────────────────────────────┐
│ Today                                │  large title (headline)
│ Sunday, 6 December                   │  bodySmall, textSecondary (ar-IQ: «الأحد، 6 كانون الأول»)
│ Good morning               [•• 5 ]   │  titleSmall · StreakChip at inline-end
│ ┌──────────────────────────────────┐ │
│ │ TODAY'S SESSION · ABOUT 10 MIN   │ │  labelSmall, accentText (eyebrow)
│ │ Hanging pieces                   │ │  title: today's focus
│ │ You left a piece undefended in   │ │  body, 2 lines max: the coach's reason
│ │ 3 of your last 5 games.          │ │
│ │                                  │ │
│ │  (1)──────(2)──────(3)──────(4)  │ │  SessionStepper, 72dp
│ │  Fix     Learn    Review   Play  │ │
│ │  1 move  Forks    3 due    Rapid │ │  per-step caption (bodySmall, textSecondary)
│ │                                  │ │
│ │ [            Start             ] │ │  PRIMARY, large (the only filled button)
│ └──────────────────────────────────┘ │
│                                      │
│ Then                                 │  section title (titleSmall)
│ ┌ ◇ Did it repeat? vs Sara       › ┐ │  D1 compact card (only when a new game was analysed)
│ ┌ ↺ Continue game review: vs Ali › ┐ │  (only if an unfinished game review exists)
│ ┌ ♞ Practice game vs engine      › ┐ │
│ ┌ ⧉ Puzzles                      › ┐ │
│                                      │
│ ┌──────────────────────────────────┐ │
│ │ (◎) What the coach remembers   › │ │  Coach memory summary card (e0)
│ │ 3 patterns · Hanging pieces is   │ │
│ │ improving · 7 positions this week│ │
│ └──────────────────────────────────┘ │
├──────────────────────────────────────┤
│ ☀ Today | My games | Coach | Me      │
└──────────────────────────────────────┘
```

**Spacing.** screenPadding 16. Title block → greeting 8. Greeting → hero 16. Hero padding 16 (`cardPadding`), eyebrow → title 4, title → reason 4, reason → stepper 16, stepper → button 16. Hero → "Then" `sectionGap` 24. List cards `itemGap` 12. Elevation: hero e1, everything else e0 (max 2 levels, §5).

### Element table

| Element | AR / EN | Action |
|---|---|---|
| Greeting | «صباح الخير» / «مساء الخير» / "Good morning" / "Good evening" (existing `today_` strings) | — |
| StreakChip | «5» with crown-dots glyph; TalkBack «سلسلة 5 أيام. افتح التفاصيل» / "5-day streak. Open details" | → Streak sheet (§1.6). Hidden when the streak is 0 (the greeting line then says «عشر دقائق اليوم تبدأ سلسلتك.», existing `today_streak_start`) |
| Eyebrow | «جلسة اليوم · حوالي 10 دقائق» / "Today's session · about 10 min" | — |
| Focus title | Pattern name, e.g. «القطع المعلّقة» / "Hanging pieces" | — |
| Reason | Template from evidence, e.g. «تركت قطعة بلا حماية في 3 من آخر 5 مباريات.» / "You left a piece undefended in 3 of your last 5 games." | Tap → M2 for that pattern |
| Step ① caption | «نقلة واحدة» / "1 move" | Tap the step → step sheet (§1.5) |
| Step ② caption | Idea name, e.g. «الشوكة» / "Forks" | same |
| Step ③ caption | «3 حان وقتها» / "3 due"; first day «تبدأ غداً» / "Starts tomorrow"; none due «لا شيء اليوم» / "Nothing today" | same |
| Step ④ caption | «سريع» / "Rapid" | same |
| Start | «ابدأ» / "Start" | → S1 Fix (or the first available step) with the board ready. **1 tap** |
| Did-it-repeat card | «هل تكرّر؟ ضد Sara» / "Did it repeat? vs Sara" + one-line result («تجنّبته مرتين» / "Avoided twice") | → R1 Summary with D1 in view |
| Continue game review | «تابع مراجعة المباراة: ضد Ali» / "Continue game review: vs Ali" | → R1 at the saved ply |
| Practice game | «مباراة تدريب ضد المحرّك» / "Practice game vs engine" | → P1 sheet |
| Puzzles | «ألغاز» / "Puzzles" | → T3 free browsing |
| Coach memory card | Title «ما يتذكّره المدرّب» / "What the coach remembers"; body built from M1: «3 أنماط · القطع المعلّقة تتحسّن · 7 مواقف هذا الأسبوع» / "3 patterns · Hanging pieces is improving · 7 positions this week" | → M1. **1 tap** |

The "This week" card from v0.1 is absorbed by the Coach memory card (one place for "how am I doing").

## 1.2 Hub states (exactly one filled button while something is left; none when all is done)

| State | When | Hero content | Primary |
|---|---|---|---|
| **Loading** | Opening Today, data not read yet (≤ 300ms normally) | Skeleton: eyebrow bar, title bar, 2 text bars, 4 stepper circles, button block | none (skeleton) |
| **Preparing** | Games present, analysis still running, no Fix candidate yet | Title «نجهّز جلستك…» / "Preparing your session…"; body «نحلّل آخر مبارياتك (3 من 10).» / "Analysing your latest games (3 of 10)."; linear progress under the body; stepper shows ① as `preparing` (spinner in the node) and ②–④ ready | «ابدأ بالتعلّم» / "Start with Learn" (Learn doesn't need his games) |
| **Ready** (§1.1) | Session generated, nothing done | as §1.1 | «ابدأ» / "Start" |
| **In progress / resume** | ≥ 1 step done or a step started | Eyebrow «جلسة اليوم · بقي حوالي 6 دقائق» / "Today's session · about 6 min left". Done steps show a check; the current one shows its inner progress ring | «تابع: تعلّم (1 من 3)» / "Continue: Learn (1 of 3)". **1 tap** to the exact position he left |
| **Training done, Play open** | Fix/Learn/Review done | Hero turns into the compact done card (§1.4) | «العب مباراة سريعة» / "Play a Rapid game" |
| **All done** | All 4 done (or Play skipped) | Compact done card, step ④ checked | No filled button. «لغز إضافي» / "One more puzzle" as **secondary** (tonal). The day is finished and the screen says so calmly |
| **First day** | No review positions exist yet (fresh install or after import) | Step ③ in `rest` style, caption «تبدأ غداً» / "Starts tomorrow"; a one-time line under the reason: «اليوم نبدأ ذاكرتك. ما تصحّحه اليوم يعود إليك غداً.» / "Today we start your memory. What you fix today comes back tomorrow." | «ابدأ» |
| **Nothing due** | Reviews exist, none due today | Step ③ `rest` style, caption «لا شيء اليوم» / "Nothing today"; step sheet says «ذاكرتك بخير. أقرب موعد: الثلاثاء.» / "Your memory is fresh. Next one: Tuesday." | «ابدأ» |
| **No new mistake** | Games analysed, no unused Fix candidate | Step ① uses the oldest not-yet-mastered position from his games instead and its caption says «من مباراة سابقة» / "From an earlier game". If none exist at all, ① is `rest` with «لا أخطاء جديدة» / "No new mistakes" | «ابدأ» |
| **No games at all** | Skipped import and linking | Reason: «الجلسة تصبح أذكى عندما نرى مبارياتك.» / "The session gets smarter once we see your games."; step ① shows `rest` «يحتاج مبارياتك» / "Needs your games"; ②④ available; ③ `rest` | «ابدأ بالتعلّم» / "Start with Learn"; ghost under the stepper «أضف مبارياتي» / "Add my games" → O2/O3 sheet |
| **Error** | Session generation failed | Error state inside the hero (§8.16): «تعذّر تجهيز جلسة اليوم» / "Couldn't prepare today's session"; «مبارياتك وتقدّمك محفوظة.» / "Your games and progress are safe." | «حاول مرة أخرى» / "Try again" |
| **Offline** | No network | Session works fully (Fix/Review are local; Learn uses the bundled pack). Global offline banner once per session (SCREENS §10). Step ④ caption becomes «يحتاج إنترنت لـChess.com» / "Chess.com needs internet" | unchanged |
| **New day, yesterday unfinished** | Day rolled over | A fresh session. Yesterday's unfinished Fix carries over silently as today's Fix. **No copy mentions yesterday** | «ابدأ» |

**Never** show: "You missed yesterday", "Your streak is in danger", red accents, or a count of skipped days.

## 1.3 Mirroring example (Arabic, Ready state)

```
┌──────────────────────────────────────┐
│                                 اليوم│
│                  الأحد، 6 كانون الأول │
│ [ 5 ••]                   صباح الخير │  StreakChip at the inline-end = left
│ ┌──────────────────────────────────┐ │
│ │       جلسة اليوم · حوالي 10 دقائق │ │
│ │                    القطع المعلّقة │ │
│ │  تركت قطعة بلا حماية في 3 من آخر │ │
│ │                        5 مباريات. │ │
│ │  (4)──────(3)──────(2)──────(1)  │ │  stepper flows right → left
│ │  العب     راجع     تعلّم     صحّح │ │  ① «صحّح» at the far right
│ │  سريع  3 حان وقتها  الشوكة نقلة واحدة│ │
│ │ [              ابدأ              ] │ │
│ └──────────────────────────────────┘ │
│ ‹  هل تكرّر؟ ضد Sara                  │  chevrons point left
└──────────────────────────────────────┘
```

Numbers stay Western and LTR-isolated («3 من آخر 5»). The step numbers inside the nodes are Western digits and do not mirror; only their order does.

## 1.4 Compact done card (training done)

```
│ ┌──────────────────────────────────┐ │
│ │ ✓ Today's training is done       │ │  title, success icon + text
│ │ 1 fixed · 3 of 3 puzzles ·       │ │  bodySmall
│ │ 3 reviewed                       │ │
│ │  (✓)──────(✓)──────(✓)──────(4)  │ │  stepper, ④ current
│ │ Last step: one Rapid game. Its   │ │  body
│ │ review starts tomorrow's session.│ │
│ │ [      Play a Rapid game       ] │ │  PRIMARY
│ │          See today's recap       │ │  ghost → R (Recap) again, without the animation
│ └──────────────────────────────────┘ │
```

Copy: «انتهى تدريب اليوم» / "Today's training is done"; «صحّحت 1 · 3 من 3 ألغاز · راجعت 3» / "1 fixed · 3 of 3 puzzles · 3 reviewed"; «الخطوة الأخيرة: مباراة سريعة واحدة. مراجعتها تبدأ جلسة الغد.» / "Last step: one Rapid game. Its review starts tomorrow's session."; «شاهد ملخّص اليوم» / "See today's recap".

When ④ is also done: title «انتهت جلسة اليوم. أراك غداً.» / "Today's session is done. See you tomorrow.", and the Play line becomes «مباراتك ضد X ستُراجَع وتظهر هنا.» / "Your game vs X will be reviewed and appear here." (only if a game was detected).

## 1.5 Step sheet (tap a step in the stepper)

A bottom sheet (§8.10), so he can see why a step was chosen and do steps out of order.

```
│                 ───                  │
│ ② Learn · Forks                      │  title
│ Why this: a fork would have won a    │  body: the reason
│ piece in your game vs Ahmed (move 22)│
│ 1 idea · 3 puzzles · about 3 min     │  bodySmall, textSecondary
│ [          Start this step        ]  │  primary (full width)
│               Not now                │  ghost
```

| Element | AR / EN |
|---|---|
| Title | «الخطوة 2 · تعلّم · الشوكة» / "Step 2 · Learn · Forks" |
| Reason line prefix | «لماذا هذه:» / "Why this:" |
| Meta | «فكرة واحدة · 3 ألغاز · حوالي 3 دقائق» / "1 idea · 3 puzzles · about 3 min" |
| Start | «ابدأ هذه الخطوة» / "Start this step"; for a done step «أعدها» / "Do it again" (does not change today's record); for a `rest` step the button is absent and the body explains why (first day / nothing due / needs games) |
| Not now | «ليس الآن» / "Not now" |

## 1.6 Streak sheet (from the StreakChip)

```
│                 ───                  │
│        •••                           │  crown dots, accent, 32dp (decorative)
│        5 days                        │  display (number + word)
│ Your longest: 12 days                │  bodySmall
│  S   M   T   W   T   F   S           │  WeekStrip: labels in labelSmall
│  ●   ●   ◐   ○̸   ●   ●   ◯           │  full · partial · rest day · today (ring)
│ ● full session  ◐ some training      │  legend, caption + glyphs
│ ○̸ rest day (covered automatically)   │
│ A day counts when you finish at least│  body
│ one step. One rest day a week is     │
│ covered for you.                     │
│ [            Close               ]   │  secondary (no primary needed)
```

| Element | AR / EN |
|---|---|
| Number | «5 أيام» / "5 days" (plurals §5.1) |
| Longest | «أطول سلسلة: 12 يوماً» / "Your longest: 12 days" |
| Legend | «جلسة كاملة» / "Full session"; «بعض التدريب» / "Some training"; «يوم راحة (يُحتسب تلقائياً)» / "Rest day (covered automatically)" |
| Rule | «يُحتسب اليوم عندما تُنهي خطوة واحدة على الأقل. ويُحتسب لك يوم راحة واحد في الأسبوع.» / "A day counts when you finish at least one step. One rest day a week is covered for you." |
| Close | «إغلاق» / "Close" |

Week starts on **Saturday** in Arabic (Iraq) and on the locale's first day in English (`WeekFields.of(locale)`). Day letters: «س ح ن ث ر خ ج» are ambiguous to many readers, so Arabic uses short day names in `caption` («سبت، أحد، …») and wraps them to 2 lines at 200% font.

## 1.7 Motion

| Event | Motion |
|---|---|
| Hero appears (first open of the day) | Card fade + 8dp rise, `medium` enter easing. Stepper connectors draw from step ① toward ④ in reading direction, 300ms total, staggered 60ms |
| Returning from a step | The step that was just finished gets the check pop (badgePop spring, §7.2) and its connector fills toward the next node at `medium`. The primary label crossfades at `short` |
| Training done → compact card | Height animates at `long`; the content crossfades at `short` |
| StreakChip +1 (first step of the day) | Number counts up (old slides out upward, new slides in) at `medium`, once per day; saffron dots pulse once (scale 1 → 1.15 → 1, 450ms). Reduce motion: instant |
| Reduce motion (§7.2) | No stagger, no pulse, no count-up: final state immediately |

## 1.8 Accessibility

- Hero: one heading node «جلسة اليوم» / "Today's session". The reason is a separate text node.
- Stepper: each step is a `Role.Button` with a merged label, e.g. «الخطوة 2 من 4، تعلّم، الشوكة، جارية، 1 من 3 ألغاز. اضغط مرتين للتفاصيل.» / "Step 2 of 4, Learn, Forks, in progress, 1 of 3 puzzles. Double-tap for details." Rest steps say why: «…، الخطوة 3 من 4، راجع، تبدأ غداً».
- Primary button label already contains the step name, so TalkBack users hear where it goes.
- 200% font: the stepper switches to its **vertical layout** (08 §1.4) at `fontScale ≥ 1.5`; captions wrap; the hero grows (no truncation of the reason; title truncates after 2 lines).
- Focus order: title → date → greeting → streak → eyebrow → focus title → reason → steps ①→④ → primary → "Then" cards → memory card. Same order in RTL.

## 1.9 Tap counts

| From Today | Taps |
|---|---|
| To the first board of the session | 1 (Start) |
| Resume where he left off | 1 (Continue) |
| Read why a step was chosen | 1 (step) |
| Open the streak details | 1 |
| Open Coach memory | 1 |
