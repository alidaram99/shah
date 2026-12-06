> **Superseded by «المجلس» (v1.1)** — rejected on 6 Dec; kept for history. See DESIGN-SYSTEM.md "v1.1 «المجلس» deltas".

# R End-of-session recap «ملخّص الجلسة»

_Shown once when the last training step (Fix/Learn/Review, whichever exist) is finished. Reopened later from Today's compact card («شاهد ملخّص اليوم») without the animation._
_Components: **CrownCelebration** (new, [08 §8](08-COMPONENTS-AND-TOKENS.md)), Progress ring 120dp (§8.9), **StreakChip** (08 §3), list rows, Primary/Ghost buttons, **PermissionPrimer** (06 §N1, first recap only)._

## R.1 Layout

```
┌──────────────────────────────────────┐
│ ✕                                    │  close only (no title bar text)
│                                      │
│               • • •                  │  CrownCelebration (120dp): the 3 saffron dots
│              (king)                  │  settle above the king mark, ring completes
│                                      │
│          Session done!               │  display
│   You kept your streak: 6 days       │  body; streak number in `number` style
│                                      │
│  ✓ Fixed       Nc3 in your game      │  3 result rows (listRowTwoLine, no chevron
│                vs Ahmed              │  except the memory row)
│  ✓ Learned     The fork · 3 of 3     │
│  ✓ Reviewed    3 positions · next:   │
│                tomorrow (2)          │
│ ┌──────────────────────────────────┐ │
│ │ (◎) The coach updated your memory│ │  memory card (surface e0), tap → M1
│ │ Hanging pieces: improving.       │ │
│ │ 1 new position added.          › │ │
│ └──────────────────────────────────┘ │
│                                      │
│ [    Play a Rapid game  (step 4)   ] │  PRIMARY → S4
│             Back to Today            │  ghost
└──────────────────────────────────────┘
```

| Element | AR / EN | Action |
|---|---|---|
| Title | «انتهت الجلسة!» / "Session done!"; partial (a step skipped) «أحسنت اليوم» / "Good work today" | — |
| Streak line | Started today: «بدأت سلسلة جديدة: يوم واحد» / "You started a streak: 1 day"; continued: «حافظت على سلسلتك: 6 أيام» / "You kept your streak: 6 days"; new record: «أطول سلسلة لك: 13 يوماً!» / "Your longest streak yet: 13 days!" | Tap → Streak sheet (H1 §1.6) |
| Row: Fixed | «صحّحت» / "Fixed" + «Nc3 في مباراتك ضد Ahmed» / "Nc3 in your game vs Ahmed"; if the answer was shown: «رأيت الحل · يعود غداً» / "Saw the answer · back tomorrow" | — |
| Row: Learned | «تعلّمت» / "Learned" + «الشوكة · 3 من 3» / "The fork · 3 of 3" | — |
| Row: Reviewed | «راجعت» / "Reviewed" + «3 مواقف · الموعد التالي: غداً (2)» / "3 positions · next: tomorrow (2)" | — |
| Skipped/rest rows | «لم يكن هناك ما يُراجَع اليوم» / "Nothing was due today" (`textSecondary`, dash icon instead of ✓) | — |
| Memory card | Title «حدّث المدرّب ذاكرتك» / "The coach updated your memory". Body: 1–2 facts that changed today, e.g. «القطع المعلّقة: تتحسّن.» / "Hanging pieces: improving."; «أُضيف موقف جديد.» / "1 new position added."; «أتقنت: كش مات بنقلة!» / "Mastered: mate in one!" | → M1 |
| Primary | «العب مباراة سريعة» / "Play a Rapid game" (if ④ is open) | → S4 |
| Primary (④ done or skipped) | «رجوع إلى اليوم» / "Back to Today" becomes the primary and the ghost disappears | → Today |
| Ghost | «رجوع إلى اليوم» / "Back to Today" | → Today |

Icons in rows: ✓ `success` + text (never colour only). Rows are not tappable (except memory) so the screen reads as a calm summary.

## R.2 The delight moment

One moment per day, short, quiet and ours. No confetti (not our brand) and no shouting.

**Sequence (total ≈ 1.6s; starts 200ms after the screen settles):**

| t (ms) | What happens | Token |
|---|---|---|
| 0 | The 120dp progress ring (track only) is visible around the king mark; the three saffron dots float 24dp above their resting place at 0% opacity | — |
| 0–700 | The ring fills in reading direction (clockwise LTR, counter-clockwise RTL), `primary` colour, `progressRing` 700ms standard | `motion.progressRing` |
| 700–1100 | The ring turns `accent` (crossfade `short`). The three dots drop in one after another (80ms stagger) onto the crown positions, each with a soft spring (damping 0.55, stiffness 500) | `motion.celebration.dots` (new) |
| 1000 | `Confirm` haptic, once. `snd_session_complete` plays (new cue, 08 §10) | — |
| 1100–1550 | Streak number ticks from N−1 to N (if it changed today: digits slide up, `medium`); the title fades in 8dp rise `medium` | `motion.celebration.streakTick` (new) |
| 1550+ | Rows fade in, 40ms stagger, `short` | — |

**Rules**
- Plays once per day. Reopening the recap shows the end state.
- **Reduce motion / animator scale 0:** end state immediately; haptic and sound still play (they are not motion) unless sound/vibration are off.
- Sound follows Settings › Sounds and the ringer mode (DESIGN-SYSTEM §7.4).
- Saffron (`accent`) on the light theme is only **2.19:1** against `surface` (checked), so the dots and ring are decorative here. The meaning is carried by the title text and the ✓ rows. This keeps DESIGN-SYSTEM §2.2 ("colour is never the only signal").
- Saffron area stays ≤ 5% of the screen (DESIGN-SYSTEM §2.2): ring stroke + 3 dots only.

**Bigger moments (same animation, different copy and one extra beat)**
- New longest streak: the streak number gets a one-time saffron underline that draws in 300ms.
- A pattern mastered today: the memory card's line «أتقنت: …» has a small 8-point star (the brilliant badge shape, BOARD §5) before it, popping in with the badge spring.
- Milestones 7 / 30 / 100 days: title «7 أيام متتالية!» / "7 days in a row!". No share card in v0.2 (benchmark puts sharing at v0.6).

## R.3 States

| State | What he sees |
|---|---|
| Loading | ≤ 300ms: the ring and title render first (they don't need data); rows show skeletons |
| Partial session | Title «أحسنت اليوم»; skipped steps listed with a dash and plain reason; the celebration still plays (he trained) |
| Memory update failed | The memory card shows «لم نتمكن من تحديث الذاكرة الآن. سنحاول لاحقاً.» / "Couldn't update the memory right now. We'll try again later." with a warning icon; the rest of the recap is unchanged |
| First recap ever | The **PermissionPrimer** card (06 §N1) appears between the memory card and the buttons. It never appears again on the recap once answered |
| Offline | No difference (all local). The Play primary still shows; S4 handles offline |

## R.4 RTL, accessibility
- Ring direction follows reading direction; row icons at the inline-start; the memory card chevron auto-mirrors.
- On open, TalkBack announces one polite live-region sentence: «انتهت الجلسة. حافظت على سلسلتك: 6 أيام. صحّحت موقفاً، وحللت 3 من 3 ألغاز، وراجعت 3 مواقف.» / "Session done. You kept your streak: 6 days. You fixed one position, solved 3 of 3 puzzles and reviewed 3 positions." The CrownCelebration itself is `invisibleToUser`.
- 200% font: the ring shrinks to 72dp, rows wrap to 3 lines, the buttons stack and stay at the bottom (scrollable content above).

## R.5 Tap count
Last rating → Recap: 0 extra taps (the rating opens it). Recap → Chess.com: 1 (primary) + 1 on S4 («العب على Chess.com») = **2**. To keep this at 1, the recap primary opens S4, whose primary opens Chess.com. We keep S4 in between on purpose: it shows the plan for the game.
