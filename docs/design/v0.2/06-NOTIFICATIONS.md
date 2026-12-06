# N1–N3 Study reminder «تذكير التدريب»

_At most **one notification a day**, at a time he chooses, that opens the exact next step in one tap (benchmark H2). Calm copy, no guilt, no streak threats. Nothing is tracked about whether he opened it._
_Components: **PermissionPrimer** (new, [08 §11](08-COMPONENTS-AND-TOKENS.md)), filter chips (§8.3), switch/list rows (§8.17), M3 time picker dialog, banners (§8.14)._

## N0 Platform rules (for builders)

| Topic | Rule |
|---|---|
| Permission | `POST_NOTIFICATIONS` is a runtime permission on Android 13+ (API 33). Below 33 (minSdk 26) there is no prompt; the primer still asks his preference and the switch is simply on |
| Channels (API 26+) | `study_reminder` «تذكير التدريب» / "Study reminder", importance DEFAULT, our `snd_notify` sound, vibration short. `new_game` «مباراة جديدة جاهزة» / "New game reviewed", importance LOW (silent) |
| Timing | Inexact alarm in a 15-minute window after the chosen time (`AlarmManager.setWindow`; no `SCHEDULE_EXACT_ALARM`). Rescheduled after reboot and time-zone changes. Copy therefore says «حوالي» / "around" in Settings |
| One a day | A single daily slot. If a new game finished before the slot, its "Did it repeat?" news is merged into the same notification. A `new_game` notification on its own is sent only if the reminder is off or already delivered today, and never more than once a day |
| Skip conditions | No notification if: the session is already done today; quiet hours; he opened Shah in the last 60 minutes; or the reminder is off |
| Content | Computed on the phone at delivery time. No network needed. No analytics, no open tracking |
| Icon | `ic_stat_shah`: monochrome crown-dots + king silhouette, 24dp, white on transparent (status bar rules). Accent colour `primary` for the notification tint |
| Tap | Deep link `shah://session` (opens the next undone step directly) or `shah://review/{gameId}?repeat=1` |
| Actions | «لاحقاً» / "Later": snooze 1 hour, once per day. No other actions (no "Mark done" — a session can't be done from the shade) |
| Live game | Shah can't know when he is mid-game on Chess.com. Copy never says "play now"; the reminder invites training, which is outside any game |

## N1 Permission primer (first ask)

**When:** on the **first Recap** (03 §R.3), after the memory card. That is the moment the value is clear ("what you fixed comes back tomorrow"). Never at first launch, never during a step. If he skips it, it may be shown **once more**, on a Recap at least 7 days later. After that, only Settings.

```
│ ┌──────────────────────────────────┐ │  card, surface e0, radius lg
│ │ 🔔 A daily nudge?                 │ │  title (titleSmall), icon NotificationsActive
│ │ One reminder a day when your     │ │  bodySmall
│ │ session is ready. Never more.    │ │
│ │ (Morning 8:00) (Evening 20:00)   │ │  filter chips, single select;
│ │ (Night 22:00)  (Other time…)     │ │  preselected = the hour he usually trains
│ │ [ Remind me ]        Not now     │ │  secondary (tonal) · ghost
│ └──────────────────────────────────┘ │
```

The Recap's filled primary («العب مباراة سريعة») stays the only filled button; the primer's main action is tonal.

| Element | AR / EN | Action |
|---|---|---|
| Title | «تذكير يومي؟» / "A daily nudge?" | — |
| Body | «تذكير واحد في اليوم عندما تكون جلستك جاهزة. لا أكثر.» / "One reminder a day when your session is ready. Never more." | — |
| Time chips | «صباحاً 8:00» / "Morning 8:00"; «مساءً 8:00» / "Evening 8:00" (shown as `20:00` when the system uses 24-hour time); «ليلاً 10:00» / "Night 10:00"; «وقت آخر…» / "Other time…" (opens the M3 time picker) | Selects. Preselect: the hour of today's session rounded to the nearest preset; else Evening |
| Remind me | «ذكّرني» / "Remind me" | API 33+: system permission dialog. Granted → card becomes «سأذكّرك كل يوم حوالي 8:00 مساءً. يمكنك تغييره من الإعدادات.» / "I'll remind you every day around 8:00 PM. You can change it in Settings." (success icon) |
| Not now | «ليس الآن» / "Not now" | Card collapses; snackbar-free. Counted as one ask |

**System dialog outcomes**

| Outcome | UI |
|---|---|
| Allowed | Confirmation line above (`successContainer` strip inside the card) |
| Denied (first time) | Card: «لا بأس. يمكنك تشغيله لاحقاً من الإعدادات › تذكير التدريب.» / "No problem. You can turn it on later in Settings › Study reminder." |
| Denied permanently (Android won't show the dialog again) | Settings row N2 shows the "blocked" state with «افتح إعدادات أندرويد» / "Open Android settings" (`ACTION_APP_NOTIFICATION_SETTINGS`) |
| Channel disabled by the user in Android | Same "blocked" state in N2, naming the channel: «تذكير التدريب متوقف في إعدادات أندرويد.» |

Tap count: **2** (Remind me → Allow), with the time preselected.

## N2 Settings › Study reminder (pushed screen)

Settings root gets one new row: «تذكير التدريب» / "Study reminder", summary «كل يوم حوالي 8:00 م» / "Every day around 8:00 PM" or «متوقف» / "Off". In the SCREENS §8 grouped layout it sits in a new group **STUDY «التدريب»** above APPEARANCE. In the v0.1.1 build, Settings is a flat list of cards (Language, Appearance, Board and pieces, AI coach, Sources and permissions, Data, Background work, Privacy, About; seen in `renders/v0.1.1/ar-dark-settings.png`), so there it goes third, right after «المظهر» / "Appearance".

```
┌──────────────────────────────────────┐
│ ←  Study reminder                    │
│ ┌ preview ─────────────────────────┐ │  live preview of the notification (surfaceSunken
│ │ ••• Shah · now                   │ │   card drawn like a shade item; not a real one)
│ │ Your session is ready            │ │
│ │ 3 positions to review and one    │ │
│ │ mistake to fix. About 10 min.    │ │
│ └──────────────────────────────────┘ │
│ Daily reminder                [on ]  │  switch row
│ Time                 around 8:00 PM ›│  → M3 time picker dialog
│ Days                                 │
│ (Sat)(Sun)(Mon)(Tue)(Wed)(Thu)(Fri)  │  filter chips, multi-select, all on by default
│ ─────────────────────────────────────│
│ New game reviewed             [on ]  │  switch row + summary
│ Tell me when a new game shows        │
│ whether a pattern repeated.          │
│ Quiet hours       22:30 – 08:00    › │  → sheet with two time pickers
│ ─────────────────────────────────────│
│ Send a test reminder               › │  ghost row (P1)
│ We send at most one notification a   │  caption footer
│ day. Nothing about it leaves your    │
│ phone.                               │
└──────────────────────────────────────┘
```

| Element | AR / EN | Rule |
|---|---|---|
| Title | «تذكير التدريب» / "Study reminder" | — |
| Preview | Updates live with the toggles; shows the variant he would get today | Decorative; TalkBack reads «معاينة الإشعار: …» |
| Daily reminder | «تذكير يومي» / "Daily reminder" | Turning on with permission missing → system dialog (API 33+), or the blocked state |
| Time | «الوقت» / "Time"; summary «حوالي 8:00 م» / "around 8:00 PM" | 12/24h follows the system |
| Days | «الأيام» / "Days"; chips «سبت … جمعة» / "Sat … Fri" | Week starts per locale (Saturday for ar-IQ). At least one day must stay selected: the last chip can't be unselected (Reject haptic + caption «اختر يوماً واحداً على الأقل») |
| New game reviewed | «عند مراجعة مباراة جديدة» / "New game reviewed"; summary «أخبرني إن تكرّر نمط في مباراة جديدة.» / "Tell me when a new game shows whether a pattern repeated." | Default **on**, merged into the daily slot (N0) |
| Quiet hours | «ساعات الهدوء» / "Quiet hours" «10:30 م – 8:00 ص» | Default 22:30–08:00. If the chosen time falls inside quiet hours, a caption warns «وقت التذكير داخل ساعات الهدوء، لذلك لن يصل.» / "Your reminder time is inside quiet hours, so it won't arrive." |
| Test | «أرسل تذكيراً تجريبياً» / "Send a test reminder" | Posts the preview content now (doesn't count toward the daily one) |
| Footer | «نرسل إشعاراً واحداً في اليوم على الأكثر. لا يغادر شيء منه هاتفك.» / "We send at most one notification a day. Nothing about it leaves your phone." | — |

**States**

| State | UI |
|---|---|
| Off | Rows under the switch are disabled (still readable) |
| Blocked by Android | Warning banner at the top: «الإشعارات متوقفة لشاه في إعدادات أندرويد.» / "Notifications are off for Shah in Android settings." + «افتح إعدادات أندرويد» / "Open Android settings". The switch shows off and is disabled. On return from Android settings, the state refreshes automatically |
| Battery restrictions (alarms delayed by the OEM) | Not detectable reliably; no UI. NOTES Q-N2 |
| Saving | Instant (local); no spinner |

## N3 Notification copy (pick by situation; one per day)

Title ≤ 30 characters, body ≤ 90 (fits the collapsed shade). Western digits. Names LTR-isolated.

| Situation | Title AR / EN | Body AR / EN |
|---|---|---|
| Session ready, reviews due | «جلستك جاهزة» / "Your session is ready" | «3 مواقف للمراجعة وخطأ واحد لتصحيحه. حوالي 10 دقائق.» / "3 positions to review and one mistake to fix. About 10 min." |
| Session ready, nothing due | «جلستك جاهزة» / "Your session is ready" | «فكرة اليوم: الشوكة. 3 ألغاز قصيرة.» / "Today's idea: the fork. 3 short puzzles." |
| First day after first session | «موقف الأمس عاد» / "Yesterday's position is back" | «هل ما زلت تتذكّر النقلة الصحيحة؟ دقيقة واحدة.» / "Do you still remember the right move? One minute." |
| New game analysed (merged) | «هل تكرّر؟» / "Did it repeat?" | «راجعنا مباراتك ضد Ahmed: تجنّبت القطعة المعلّقة مرتين.» / "We reviewed your game vs Ahmed: you avoided the hanging piece twice." |
| New game, repeated | «هل تكرّر؟» / "Did it repeat?" | «راجعنا مباراتك ضد Ahmed. نمط واحد عاد، وهو في جلسة اليوم.» / "We reviewed your game vs Ahmed. One pattern came back, and it's in today's session." |
| Streak ≥ 3, nothing today | «سلسلتك 6 أيام» / "6-day streak" | «جلسة قصيرة تكفي اليوم.» / "A short session is enough today." |
| Session partly done | «بقيت خطوة واحدة» / "One step left" | «الخطوة التالية: راجع (2 مواقف).» / "Next step: Review (2 positions)." |

**Never send:** "Your streak is about to end", "You missed yesterday", "Don't lose your progress", any count of missed days, any message during quiet hours, any marketing or "what's new" (that stays in-app, SCREENS §9).

## Accessibility, RTL
- Notification text is plain (no emoji as the only meaning). Arabic notifications are RTL by locale; numbers and names isolated.
- Settings rows follow §8.17; the day chips are a `selectableGroup` with «السبت، محدد» announcements.
- 200% font: day chips wrap to two rows (allowed exception to "max 2 chip rows": this is Settings, not a main screen).

## Tap counts
- Turn on at first ask: 2. From Settings: Me → ⚙ → Study reminder → switch (+ system dialog) = 4.
- Notification → board: 1.
