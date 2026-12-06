# M1–M4 Coach memory «ما يتذكّره المدرّب» (under Me)

_The one place where everything the coach "knows" about him is visible, explained in plain words, and correctable. It replaces Me's v0.1 "Your top patterns" section (SCREENS §7) with a summary card that opens M1._
_Components: list rows (§8.17), cards (§8.2), **PatternCard** (new, [08 §7](08-COMPONENTS-AND-TOKENS.md)), **TrendChip** (new, 08 §7.2), **RepeatTimeline** (new, 08 §9), **Sparkline** (existing rating sparkline style, SCREENS §7), Progress ring 72dp (§8.9), bottom sheet (§8.10), snackbar (§8.14), empty/error patterns (§8.16)._

## M0 Entry on Me

Me keeps its header (avatar, username, rating sparkline). The first section under it becomes:

```
│ ┌──────────────────────────────────┐ │
│ │ (◎) What the coach remembers   › │ │  card, e0; whole card tappable
│ │ Working on: Hanging pieces       │ │  titleSmall
│ │ [↗ improving]  · 7 positions due │ │  TrendChip + bodySmall
│ │ this week                        │ │
│ └──────────────────────────────────┘ │
```

AR: «ما يتذكّره المدرّب» · «نعمل على: القطع المعلّقة» · TrendChip «يتحسّن» · «7 مواقف هذا الأسبوع». Tap → M1 (1 tap from Me, 1 tap from Today's memory card).

---

## M1 Coach memory (pushed screen)

```
┌──────────────────────────────────────┐
│ ←  What the coach remembers      ⓘ   │  top bar; ⓘ → M4 "How the coach decides"
│ ┌ (◎) ─────────────────────────────┐ │  coach card (coachBubble style)
│ │ I've studied 42 of your games.   │ │
│ │ Here's what I've noticed, and    │ │
│ │ what we're working on.           │ │
│ │ Updated today, after vs Sara.    │ │  caption
│ └──────────────────────────────────┘ │
│                                      │
│ WORKING ON                           │  section header (labelSmall, primary)
│ ┌──────────────────────────────────┐ │  PatternCard ×≤3, ordered by impact
│ │ Hanging pieces        [↗ improving]│ │
│ │ You leave a piece where it can be│ │  plain explanation (bodySmall, 2 lines)
│ │ taken for free.                  │ │
│ │ Was 1.4 per game, now 0.8        │ │  numbers LTR-isolated, words around them
│ │ Last 10 games  ◆ ✓ ✓ · ◆ ✓ ✓ ✓ · ✓│ │  RepeatTimeline (compact)
│ │ Repeated 2 · Avoided 6 · Didn't  │ │  legend counts (bodySmall), always as text
│ │ come up 2                        │ │
│ │ [ Practise ]               ⋮     │ │  secondary small · overflow
│ └──────────────────────────────────┘ │
│ ┌ Missed threats    [→ steady]    ┐ │
│ ┌ Two-move tactics  [too early]   ┐ │
│                                      │
│ DUE FOR REVIEW                       │
│ ┌──────────────────────────────────┐ │
│ │ (ring 72) 3 today                │ │  ring = due today vs reviewed today
│ │  3/3     4 more this week        │ │
│ │          Next: tomorrow (2)      │ │
│ │          27 positions in memory  │ │
│ │ [ Review now ]                   │ │  secondary; hidden when today's are done
│ └──────────────────────────────────┘ │
│                                      │
│ MASTERED                             │
│ ✦ Mate in one          since 2 Dec › │  list rows (56dp)
│ ✦ Back-rank checks    since 28 Nov › │
│                                      │
│ ▸ Hidden patterns (1)                │  expandable row, collapsed by default
│                                      │
│ 🔒 This stays on your phone.         │  caption + link
│    Back it up ›                      │  → B1
└──────────────────────────────────────┘
```

This screen has **no filled primary button**: it is a place to understand, not a step. "Practise" and "Review now" are secondary (tonal, small), one per card.

### M1 element table

| Element | AR / EN | Action |
|---|---|---|
| Title | «ما يتذكّره المدرّب» / "What the coach remembers" | — |
| ⓘ | «كيف يقرّر المدرّب؟» / "How does the coach decide?" | → M4 sheet |
| Intro | «درستُ 42 من مبارياتك. هذا ما لاحظته، وما نعمل عليه.» / "I've studied 42 of your games. Here's what I've noticed, and what we're working on." Caption «حُدِّثت اليوم بعد مباراتك ضد Sara» / "Updated today, after your game vs Sara" | — |
| Section headers | «نعمل عليه» / "Working on"; «حان وقت مراجعته» / "Due for review"; «أتقنته» / "Mastered"; «أنماط مخفية» / "Hidden patterns" | — |
| PatternCard title | pattern name (existing `me_*` strings; see §M5) | Card tap → M2 |
| Explanation | §M5 table | — |
| Rate line | «كانت 1.4 لكل مباراة، والآن 0.8» / "Was 1.4 per game, now 0.8". Built from words and LTR-isolated numbers, never an arrow between numbers (an arrow would point the wrong way in RTL) | — |
| TrendChip | «يتحسّن» / "Improving"; «ثابت» / "Steady"; «يحتاج انتباهاً» / "Needs attention"; «من المبكر الحكم» / "Too early to tell" | Tap → M4 scrolled to "trend" |
| Timeline label | «آخر 10 مباريات» / "Last 10 games" | Timeline tap → M2 scrolled to D2 |
| Timeline counts | «تكرّر 2 · تجنّبته 6 · لم يظهر 2» / "Repeated 2 · Avoided 6 · Didn't come up 2" | — |
| Practise | «تدرّب» / "Practise" | → T3 themed puzzles for this pattern (outside the session; doesn't change today's steps) |
| ⋮ | «ليس صحيحاً؟» / "Not right?"; «أخفِ هذا النمط» / "Hide this pattern" | → M3 sheet / hide immediately (snackbar with Undo) |
| Due ring | centre «3/3» (reviewed/due today); TalkBack «راجعت 3 من 3 اليوم» | — |
| Due lines | «3 اليوم» / "3 today"; «4 أخرى هذا الأسبوع» / "4 more this week"; «التالي: غداً (2)» / "Next: tomorrow (2)"; «27 موقفاً في الذاكرة» / "27 positions in memory" | — |
| Review now | «راجع الآن» / "Review now" | → S3 (as the session's step if not done; else as extra review) |
| Mastered row | «كش مات بنقلة» + «منذ 2 كانون الأول» / "Mate in one" + "since 2 Dec" | → M2 (mastered variant) |
| Hidden | «أنماط مخفية (1)» / "Hidden patterns (1)" | Expands rows with «أظهِر» / "Show" ghost each |
| Footer | «تبقى هذه الذاكرة على هاتفك.» / "This stays on your phone." + «احفظ نسخة احتياطية ›» / "Back it up ›" | → B1 |

### M1 states

| State | What he sees |
|---|---|
| Loading | Skeletons: intro card, 3 pattern cards (title bar, 2 text bars, 10 timeline dots), due card |
| **Empty: no games** | Empty state (§8.16) with crown-dots circle: «المدرّب يتذكّر ما يراه في مبارياتك» / "The coach remembers what it sees in your games"; body «أضف مبارياتك وسأبدأ بملاحظة ما يتكرّر.» / "Add your games and I'll start noticing what repeats."; primary «أضف مبارياتي» / "Add my games" |
| **Few games (< 5 analysed)** | Intro: «رأيت 3 مباريات فقط. أحتاج 5 على الأقل لأرى ما يتكرّر.» / "I've only seen 3 games. I need at least 5 to see what repeats." + linear progress 3/5. Due and Mastered still show if they exist |
| **Nothing working on** (all mastered or none detected) | Section text: «لا أنماط مقلقة الآن. سأخبرك إن ظهر شيء.» / "No worrying patterns right now. I'll tell you if something shows up." |
| **Nothing due** | Due card: «لا شيء اليوم. التالي: الثلاثاء (3).» / "Nothing today. Next: Tuesday (3)." No button |
| **First day** | Due card: «لم نبدأ بعد. ما تصحّحه في جلسة اليوم يظهر هنا.» / "Nothing yet. What you fix in today's session appears here." |
| Error | Error state «تعذّر فتح ذاكرة المدرّب» / "Couldn't open the coach's memory"; «بياناتك محفوظة. حاول مرة أخرى.» + «حاول مرة أخرى» |
| Offline | Works fully (local) |
| Analysing new games | Info banner «أحلّل مباراتين جديدتين. ستتحدّث الذاكرة بعدها.» / "Analysing 2 new games. The memory will update after." |

---

## M2 Pattern detail (pushed)

```
┌──────────────────────────────────────┐
│ ←  Hanging pieces                ⋮   │
│ [↗ Improving]                        │  TrendChip (large variant)
│ You leave a piece where it can be    │  body: explanation (§M5)
│ taken for free. At your level this   │
│ decides more games than anything.    │
│                                      │
│ WHAT IT LOOKS LIKE                   │
│ ┌──────────────┐ From your game vs   │  mini board 160dp (inset, radius sm)
│ │  mini board  │ Ahmed, move 18:     │  played arrow + best arrow (+ legend)
│ │              │ Bd3 left the knight │
│ └──────────────┘ on e5 alone.     ›  │  → R1 at that ply
│                                      │
│ HOW OFTEN                            │
│ ┌──────────────────────────────────┐ │
│ │  per game, last 20 games         │ │  Sparkline 64dp (reading direction)
│ │  ‾‾\_‾\__/‾\___                  │ │
│ │  Was 1.4 · now 0.8               │ │
│ └──────────────────────────────────┘ │
│                                      │
│ WHY IT HAPPENS (from your answers)   │  only if S1c answers exist
│ "I didn't see the threat" · 3 times  │
│ "I was rushing" · 1 time             │
│                                      │
│ DID IT REPEAT?                       │  D2 full timeline (05-DID-IT-REPEAT §D2)
│ 6 Dec  vs Sara    ✓ Avoided   (2) ›  │  list rows, newest first
│ 5 Dec  vs Karim   ◆ Repeated  23.Nxe5›│
│ 4 Dec  vs Omar    · Didn't come up   │  (not tappable)
│ …  Show all 20                       │
│                                      │
│ IN YOUR MEMORY                       │
│ 5 positions · next: tomorrow (1)     │
│ [ Practise this pattern ]            │  secondary
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| Section titles | «كيف يبدو» / "What it looks like"; «كم مرة» / "How often"; «لماذا يحدث (من إجاباتك)» / "Why it happens (from your answers)"; «هل تكرّر؟» / "Did it repeat?"; «في ذاكرتك» / "In your memory" | — |
| Example caption | «من مباراتك ضد Ahmed، النقلة 18: تركت Bd3 الحصان في e5 وحيداً.» / "From your game vs Ahmed, move 18: Bd3 left the knight on e5 alone." | Board or row tap → R1 at that ply (1 tap) |
| Sparkline caption | «لكل مباراة، آخر 20 مباراة» / "Per game, last 20 games"; «كانت 1.4 · الآن 0.8» | TalkBack: «انخفض من 1.4 إلى 0.8 لكل مباراة خلال آخر 20 مباراة.» |
| Timeline rows | «6 كانون الأول · ضد Sara · تجنّبته (2)» / "6 Dec · vs Sara · Avoided (2)"; «تكرّر · 23.Nxe5» | Repeated/avoided rows → R1 at that ply |
| Show all | «اعرض الكل (20)» / "Show all 20" | Expands in place |
| In your memory | «5 مواقف · التالي: غداً (1)» / "5 positions · next: tomorrow (1)" | — |
| Practise | «تدرّب على هذا النمط» / "Practise this pattern" | → T3 |
| ⋮ | «ليس صحيحاً؟»، «أخفِ هذا النمط» | → M3 / hide |

**Mastered variant:** the TrendChip is replaced by a «أتقنته منذ 2 كانون الأول» / "Mastered since 2 Dec" chip with the 8-point star glyph; a line explains: «لم يتكرّر في آخر 8 مباريات ظهر فيها. سأبقى أراقبه.» / "It hasn't repeated in the last 8 games where it came up. I'll keep an eye on it." If it comes back, the pattern returns to Working on with «عاد للظهور» / "Came back" (TrendChip `attention` variant) and no other drama.

**Long-press a timeline row** (Repeated or Avoided): sheet «هل هذا صحيح؟» / "Is this right?" with «هذه لم تكن خطأً» / "This wasn't a mistake" (Repeated) or «لم يكن هذا الموقف نفسه» / "This wasn't the same situation" (Avoided). This removes that one instance from the counts (snackbar with Undo). Also reachable as a TalkBack custom action «أبلغ أن هذا غير صحيح».

---

## M3 Correct or hide a pattern (bottom sheet)

Opened from «ليس صحيحاً؟» / "Not right?".

```
│                 ───                  │
│ What's not right about               │  title
│ "Hanging pieces"?                    │
│ ○ These weren't really mistakes      │  radio rows (56dp)
│ ○ I know this now                    │
│ ○ It's right, but I don't want it    │
│   in my sessions                     │
│ ○ Something else                     │  → opens a 1-line text field (stays on phone)
│ [            Send to coach        ]  │  primary, disabled until a choice
│                Cancel                │  ghost
```

| Choice | AR / EN | What happens | Confirmation copy |
|---|---|---|---|
| Not real mistakes | «لم تكن أخطاء حقيقية» / "These weren't really mistakes" | Opens M2's timeline in "select" mode: he ticks the instances that were wrong (multi-select, 48dp rows). Those instances are excluded; the pattern stays | «شكراً. لن أحسب هذه المرات بعد الآن.» / "Thanks. I won't count those any more." |
| I know this now | «أعرف هذا الآن» / "I know this now" | A short proof: 3 positions of this pattern from his memory, in a row (S3 layout without rating). 3/3 → marked Mastered now; otherwise stays, kindly | 3/3: «أثبتّها! نقلته إلى ما أتقنته.» / "Proved it! Moved to mastered." · less: «قريب. سنعيدها في جلساتك القادمة.» / "Close. It stays in your next sessions." |
| Hide | «صحيح، لكن لا أريده في جلساتي» / "It's right, but I don't want it in my sessions" | Pattern moves to Hidden. Its positions are **paused**, not deleted. It is not used for Fix, Learn, reminders or Today's reason line | Snackbar «أُخفي النمط. مواقفه متوقفة.» / "Pattern hidden. Its positions are paused." + «تراجع» / "Undo" (8s) |
| Something else | «شيء آخر» / "Something else" | Free text, stored locally as a note on the pattern (shown in M2 under "Your note"). Never sent anywhere unless the AI coach is on and AI sharing allows it (existing trust settings) | «حُفظت ملاحظتك.» / "Your note is saved." |

Direct «أخفِ هذا النمط» from the ⋮ menu skips the sheet (2 taps from M1 or M2, with Undo instead of a dialog).

**Restoring:** M1 › Hidden patterns › «أظهِر» / "Show" → the pattern returns, its positions resume with their old schedule (positions overdue by then are spread over the next 3 days, so he doesn't get a wall of 20).

---

## M4 How the coach decides (bottom sheet, 90% height)

Plain-language, short paragraphs with section headings. Copy (AR first):

- «**من أين تأتي الأنماط؟** أحلّل كل مباراة على هاتفك بالمحرّك. عندما يجد خطأً، أبحث عن سببه: قطعة تُركت بلا حماية، أو تهديد لم تردّ عليه، أو تكتيك فاتك.» / "**Where do patterns come from?** I analyse each game on your phone with the engine. When it finds a mistake, I look for the cause: a piece left undefended, a threat you didn't answer, or a tactic you missed."
- «**ماذا يعني «يتحسّن»؟** أقارن آخر 10 مباريات بالـ10 التي قبلها. إن كانت المباريات أقل من ذلك، أقول «من المبكر الحكم».» / "**What does 'improving' mean?** I compare your last 10 games with the 10 before. With fewer games, I say 'too early to tell'."
- «**ماذا يعني «تجنّبته»؟** ظهر الموقف نفسه، مثل تهديد على قطعتك، وتعاملت معه جيداً.» / "**What does 'avoided' mean?** The same kind of situation came up, like a threat to your piece, and you handled it."
- «**متى يعود الموقف إليك؟** كل موقف صحّحته يعود: غداً، ثم بعد أيام، ثم بعد أسابيع. كلما عرفته، تأخّر موعده. وإن نسيته، يعود قريباً.» / "**When does a position come back?** Every position you fix comes back: tomorrow, then in a few days, then in weeks. The better you know it, the later it returns. If you forget it, it comes back soon."
- «**متى أعتبره «أتقنته»؟** عندما لا يتكرّر في 8 مباريات ظهر فيها، وتعرف مواقفه جيداً.» / "**When is it 'mastered'?** When it hasn't repeated in 8 games where it came up, and you know its positions well."
- «**أين تُحفظ؟** على هاتفك فقط. لا نرسلها إلى أي مكان. يمكنك حفظ نسخة احتياطية بنفسك.» / "**Where is it kept?** On your phone only. We don't send it anywhere. You can save a backup yourself." + ghost «النسخة الاحتياطية» → B1.

Thresholds (10/10 games, 8 games, ≥ 5 games to show patterns) are design defaults; `:core:data` owns the numbers and this copy must be updated if they change (open question Q-M1).

---

## M5 Pattern names and plain explanations

Names reuse the existing `me_*` strings where they exist. Explanations are new (`memory_explain_*`). One sentence, second person, no notation.

| Code (from `:core:analysis`) | Name AR / EN | Explanation AR / EN |
|---|---|---|
| hanging piece (left undefended) | «قطع معلّقة» / "Hanging pieces" | «تترك قطعة يمكن أخذها مجاناً.» / "You leave a piece where it can be taken for free." |
| `MISSED_FREE_PIECE` | «قطعة مجانية فاتتك» / "Missed free pieces" | «كان بإمكانك أخذ قطعة مجاناً ولم تأخذها.» / "You could take a piece for free and didn't." |
| `MISSED_THREAT` | «تهديد فاتك» / "Missed threats" | «خصمك يهدّد شيئاً، ونقلتك لا تردّ عليه.» / "Your opponent threatens something and your move doesn't deal with it." |
| `MISSED_TACTIC` | «تكتيك فاتك» / "Missed tactics" | «كانت لديك شوكة أو تثبيت أو ضربة بنقلتين ولم تلعبها.» / "You had a fork, a pin or a two-move hit and didn't play it." |
| `MISSED_MATE` | «كش مات فاتك» / "Missed mates" | «كان لديك كش مات قريب ولم تره.» / "You had a quick checkmate and didn't see it." |
| allowed tactic (opponent's 2-move tactic) | «تكتيك سمحت به» / "Tactics you allowed" | «نقلتك سمحت لخصمك بشوكة أو ضربة بنقلتين.» / "Your move let your opponent fork you or hit you in two moves." |

The "Working on" order: by **cost** (how many games it decided), then frequency. Max 3 visible; the rest sit behind «اعرض كل الأنماط (5)» / "Show all patterns (5)".

## M6 Motion, RTL, accessibility

**Motion.** Cards enter with the screen (no stagger). The compact timeline's markers fade in left-to-right in reading direction at 30ms stagger, once per screen open; reduce motion = static. Hiding a pattern: the card collapses (`medium`) and the Hidden row count ticks. TrendChip has no animation.

**RTL.** Timelines and the sparkline run oldest → newest in reading direction (newest at the inline-end: left in RTL). The TrendChip arrow is **directional on that time axis**, so it mirrors: improving = ↗ in LTR, ↖ in RTL. The rate line is built from words + isolated numbers (never «1.4 → 0.8»). Section headers start-aligned.

**Accessibility.**
- PatternCard is one merged node: «القطع المعلّقة. يتحسّن. كانت 1.4 لكل مباراة، والآن 0.8. في آخر 10 مباريات: تكرّر مرتين، وتجنّبته 6 مرات، ولم يظهر مرتين. زر.» with custom actions «تدرّب»، «ليس صحيحاً؟»، «أخفِ هذا النمط».
- The compact timeline is not focusable on its own (its summary is in the card label). In M2 each timeline row is its own node.
- Trend never relies on colour: icon + word always.
- 200% font: PatternCard wraps; the compact timeline drops to the last 5 games with a «+5» text; counts stay as text. Due card: ring above the text instead of beside it.
- Headings: screen title, each section header.

## M7 Tap counts

| Task | Taps |
|---|---|
| Today → Coach memory | 1 |
| Me → Coach memory | 1 |
| See where a pattern repeated in a game | 2 (card → row) |
| Hide a pattern | 2 from M1 or M2 (⋮ → «أخفِ هذا النمط»), Undo in the snackbar |
| Mark instances as not mistakes | 4 + one tap per instance |
| Prove "I know this now" | 3 + 3 positions |
| Start extra reviews | 1 («راجع الآن») |
