# Changelog

`tools/release/publish.ps1` reads the section for the version in `version.properties`:
`### ar` and `### en`, 1–5 bullets each (shown in the in-app update sheet and the GitHub release).

## 0.7.0
### ar
- اكتملت المرحلة الثانية من أكاديمية نديم بـ100 درس، مع إنجازات مهارية مبنية على أدلة تقدّمك الفعلية.
- أضيف صوت نديم وتشغيل قصة المراجعة، ومشاركة لحظة من المباراة وودجت الشاشة الرئيسية.
- صارت الرقعة مفهومة لقارئات الشاشة، وتتكيف واجهات التعلّم واللعب والمراجعة مع الخط الكبير.

### en
- Completed Stage S2 of Nadeem's Academy with 100 lessons and evidence-based skill milestones.
- Added Nadeem voice and review-story playback, share-a-moment cards, and a home-screen widget.
- Made the board accessible to screen readers and reflowed learning, play and review screens for large fonts.

## 0.6.2
### ar
- أضيف مسار المباريات التاريخية ومباريات الكبار مع مركز «المباريات الرئيسية» والاختيار الموجّه والدراسة المرحلية.
- عايرنا دقة النقلات وتقارير المباريات بنموذج CAPS2 جديد حتى تكون النتيجة أقرب إلى Chess.com.
- مركز الألغاز صار يعرض اتجاه التصنيف، وأفضل أرقام Sprint وSurvival، ونسبة الحل حسب الثيمة، وحالة اليوم.

### en
- Added the Historic Games and Master Games track with curated selection, guided pacing and staged study.
- Calibrated move and game accuracy with the CAPS2 model so reports align more closely with Chess.com.
- Puzzles Hub now shows rating trend, Sprint and Survival personal bests, per-theme solve percentages and daily status.

## 0.6.1
### ar
- فرض الدور واللون المسموحين بصرامة في الدروس والألغاز والافتتاحيات والمراجعة؛ ما تگدر تحرك قطعة اللون الخطأ أو تلعب دورين متتالين.
- فصلنا بيانات Lichess السكانية عن التعلم والتحليل والمراجعة: تظهر فقط في تحضير الخصم، وما تدخل في شرح الكورس أو تقييم المباراة.
- نظام «الخصم المتكرر» صار بثلاثة أختام وتقدّم محفوظ، مع واجهة المجلس واللعب وإعداد الخصم وتوجيه البوت حسب قوته.
- أضيف ظلّ الخصم، وكتب افتتاحيات حقيقية للشخصيات، وتلميع واجهات اللعب والمراجعة بالعربي والإنكليزي مع دعم RTL/LTR.

### en
- Strictly enforce side-to-move in lessons, puzzles, opening courses and review: the wrong colour cannot move and turns cannot be repeated.
- Separate Lichess population data from learning, analysis and review; frequency arrows and panels now appear only in Opponent Prep.
- Nemesis now has a persisted three-seal progression system, with Majlis, Play Hub and setup UI wired to deterministic bot steering.
- Added Shadow Bot, real opening books for bot personas, and polished Arabic/English Play and Review layouts with RTL/LTR support.

## 0.6.0
### ar
- مركز اللعب الجديد: «مباراة مع نديم» أو «مباراة عادية»، وسبعة خصوم بأسماء وتقييمات تقريبية (من ~450 إلى ~2200) أو مستوى مخصّص من 400 إلى 2400، مع اللون والوقت ومفاتيح المساعدة: عين التهديد، التلميحات، التراجع المحسوب، تأكيد النقلة، الترقية التلقائية لوزير.
- «مباراة مع نديم»: إذا كانت نقلتك تترك قطعة بقيمة 3 بيادق أو أكثر أو تسمح بمات في نقلة أو نقلتين، يوقفها نديم ببطاقة تحت الرقعة («متأكد؟») دون أن يكشف ردّ خصمك، فتختار «تراجع وفكّر» أو «العبها». ومستوى كلامه: صامت، عند الخطر، أو يشرح النقلات، وتبدّله أثناء المباراة.
- أثناء المباراة: سهم تلميح لأفضل نقلة، وعين التهديد تُظهر الكش وتهديد المات والقطع المعلّقة، والتراجع يُعدّ، وعرض التعادل متاح من النقلة 15. وملخّص بعد المباراة مع زر «راجع المباراة».
- الأسهم المتقاطعة لم تعد تغطي نسبها بعضها بعضاً، وكل النسب داخل حدود الرقعة. وشرح المدرّب يكتب النسبة بنفس شكل الأسهم (٪) ولا يكرّر انخفاض فرصة الفوز.

### en
- New Play hub: "Game with Nadeem" or "Standard game", seven named opponents with approximate ratings (~450 to ~2200) or a custom level from 400 to 2400, plus colour, time control and assistance switches: threat eye, hints, counted takebacks, move confirmation, auto-queen.
- Game with Nadeem: if your move leaves a piece worth 3 pawns or more en prise or allows mate in one or two, Nadeem pauses it with a card under the board ("Sure?") without revealing your opponent's reply; choose "Take back & rethink" or "Play anyway". His talk level (silent, at danger, explains moves) can be changed mid-game.
- In game: a hint arrow for the best move, a threat eye for checks, mate threats and hanging pieces, counted takebacks, and draw offers from move 15. A post-game summary links straight to the game review.
- Crossing arrows no longer cover each other's percentages, and every percentage stays inside the board. Coach text writes percentages the same way as the arrows and no longer repeats the win-chance drop.

## 0.5.2
### ar
- نسب لاعبي Lichess على الأسهم: في الكورسات ورقعة التحليل وتحضير الخصم، كل سهم يحمل نسبة من لعبوا هذا الردّ من لاعبين بمستواك، وتختار التقييم (من أقل من 400 إلى 2000+) والسرعة (فائق السرعة، خاطف، سريع). تعمل بلا إنترنت.
- المصدر: جزء من مباريات Lichess لشهر نوفمبر 2026 (نحو 55 مليون مباراة)، والتقييم محوَّل تقريبياً لمقياس Chess.com. يظهر عدد المباريات في كل فئة وعدد الردود في كل وضع، ولا تظهر النسبة لردّ لُعب أقل من 30 مرة.
- في تحضير الخصم تبدّل بين أسهم Lichess وأسهم مباريات خصمك، وكلٌّ بنسبه الخاصة.
- لما يلعب خصمك نقلة خارج الدرس، يظهر سببها: ماذا تفعل النقلة وما الذي تُضعفه، والردّ الذي تفتحه لك مع سهمه على الرقعة.

### en
- Lichess percentages on arrows: in courses, the analysis board and opponent prep, each arrow shows how often players at your level chose that reply. Pick the rating (from under 400 to 2000+) and the time class (bullet, blitz, rapid). Works offline.
- Source: part of Lichess's November 2026 games (about 55 million), with ratings mapped approximately to the Chess.com scale. Each rating and time class shows its game count, and each position its reply count. Replies played fewer than 30 times show no percentage.
- In opponent prep you can switch between Lichess arrows and arrows from your opponent's own games, each with its own percentages.
- When your opponent plays a move outside the lesson, the card says why: what the move does, what it weakens, and the reply it opens up for you, with that reply's arrow on the board.

## 0.5.1
### ar
- كورسات افتتاحيات تفاعلية: مكتبة الافتتاحيات صارت خمسة كورسات مرقّمة (الإيطالي، لندن، الكبد المقلي، كارو–كان، فخاخ للمبتدئ) فيها 21 درساً، مع شريط تقدّم. كل درس يفتح بأي ترتيب، والمكتمل تعيده من البداية.
- في الدرس تلعب أي نقلة للونين: كل نقلة تأخذ حكمها وسببها في نفس البطاقة، والتفريعات تبقى في قائمة النقلات، وسهم يبيّن ردّ خصمك المتوقّع. «العب نقلة الدرس» يرجعك للخط.
- «احفظ وتدرّب»: تحفظ خط الدرس في «ذخيرتي» وتبدأ تمرين التذكّر عليه مباشرة.
- الاستعادة من النسخة الاحتياطية تعدّ خطوط الذخيرة وسجلات الدروس. وشرح الأسهم في تحضير الخصم يميّز ما لعبه خصمك عمّا لعبه منافسوه.

### en
- Interactive opening courses: the Opening Library is now five numbered courses (Italian, London, Fried Liver, Caro-Kann, beginner traps) with 21 lessons and a progress bar. Every lesson opens in any order, and a finished one replays from the start.
- In a lesson you can play any move for either side: each move gets its verdict and reason in the same card, variations stay in the move list, and an arrow shows your opponent's expected reply. "Play the course move" brings you back to the line.
- "Save and drill": save the lesson line to your repertoire and start a recall drill on it right away.
- Backup restore now counts repertoire lines and lesson records. The opponent-prep arrow legend separates what your opponent played from what their opponents played.

## 0.5.0
### ar
- تحضير الخصم: اكتب اسم خصمك على Chess.com فتجلب مبارياته المصنّفة وتُظهر افتتاحياته بالأبيض والأسود بنسب على الأسهم، وخطه المتوقّع، وكيف يستخدم وقته، مع خطة وتمرين على الخط. حدود: النسب من مباريات خصمك وحده، وفحص الأخطاء على الخط المتوقّع فقط.
- تمرين «ذخيرتي»: التفريعات التي تجرّبها تبقى كفروع وتعود إليها بعد الانتقال للسؤال التالي، وتحرّك اللونين أثناء التجريب.
- النسخة الاحتياطية تشمل «ذخيرتي» الآن، والنسخ القديمة تُستورد كما هي. حفظ خط موجود يخبرك أنه محفوظ، وأي سطر تالف في الذخيرة يُتجاوز دون أن يُحذف.
- لا أقفال في سلّم الكورسات: كل درس مكتوب يفتح بأي ترتيب. زر كل عنصر في دورة نديم يناسب نوعه (درس، لغز، وضعية).
- إصلاح: علامة النسبة المئوية تظهر بمكانها الصحيح في النص العربي.

### en
- Opponent prep: type your opponent's Chess.com name to fetch their rated games and see their openings as White and Black with % on the arrows, their expected line and how they use their clock, plus a plan and a drill on the line. Limits: percentages come from that opponent's games only, and the error check covers the expected line only.
- Repertoire drill: variations you try stay as branches you can reopen after moving to the next question, and you can move both colours while exploring.
- Backups now include your repertoire; older backups still import. Saving a line you already have says so, and a damaged repertoire row is skipped instead of deleted.
- No locks in the course ladder: every written lesson opens in any order. Each item in Nadeem's course has a button that fits its kind (lesson, puzzle, position).
- Fix: percent signs read correctly in Arabic.

## 0.4.9
### ar
- كل نقلة تنحكم (صحيحة، الأفضل، خطأ) يظهر سببها في نفس البطاقة: ماذا تفعل نقلتك، وماذا سمحت به أو فوّتته، وردّ خصمك، مع الخط على الرقعة. في الدروس والألغاز والمراجعة والمجلس ومواقف مبارياتك.
- «اسأل نديم» يجيب في مكانه داخل البطاقة نفسها، ولا ينقلك إلى المحادثة. يعمل بلا مفتاح AI أيضاً.
- «تعلّم» مقسّم إلى أقسام واضحة: دورات نديم، الكورسات، الافتتاحيات، الألغاز، التحضير للخصوم، ومن مبارياتك.
- دورة نديم صارت سلّم دروس مرقّمة، لكل درس مراحله، مع «أنت هنا» ونسبة التقدّم. تفتح أي درس بأي ترتيب وتعيد الدروس المنتهية.
- لما تكمّل الدورة تطلب من نديم دورة أعلى مستوى، وتبقى دوراتك السابقة في السجل. حدود: لم يُجرَّب على هاتف حقيقي ولا مع مزوّد AI حقيقي.

### en
- Every judged move (correct, best, mistake) shows its reason in the same card: what your move does, what it allowed or missed, your opponent's reply, and the line on the board. In lessons, puzzles, review, the Majlis and your game moments.
- Ask Nadeem answers in place inside the same card instead of opening the chat. It works without an AI key too.
- Learn is split into clear sections: Nadeem's courses, Courses, Openings, Puzzles, Opponent prep, and From your games.
- Nadeem's course is now a ladder of numbered lessons, each with its stages, a "you are here" marker and progress. Open any lesson in any order and replay finished ones.
- When you finish a course, ask Nadeem for a harder next one; past courses stay in your history. Limits: not yet tried on a real phone or with a live AI provider.

## 0.4.8
### ar
- «ذخيرتي» في افتتاحيات: تحفظ خطوطك بالأبيض وبالأسود، من رقعة فارغة أو من درس افتتاحي أو لوحة التحليل أو مراجعة مباراة، وتسمّيها وتعدّلها وتحذفها.
- تمرين الذخيرة: يلعب التطبيق نقلات خصمك وأنت تتذكّر نقلتك. إذا لعبت غيرها تجرّبها كتفريعة بتقييم المحرّك وشرحه، أو تطلب النقلة المحفوظة.
- تكرار متباعد لكل خط (جديد، تتعلّمه، ثابت)، وعدد الخطوط المستحقة يظهر في المجلس. بلا إنترنت وبلا مفتاح AI.
- المراجعة تخبرك إلى أي نقلة بقيت مباراتك ضمن ذخيرتك، ونتائج التمرين تدخل في مهارة الافتتاحيات.
- حدود: لم يُجرَّب بعد على هاتف حقيقي، والتفريعات داخل التمرين لا تُحفظ بعد الخروج، والنسخة الاحتياطية لا تشمل الذخيرة بعد.

### en
- My repertoire in Openings: save your lines as White and Black from an empty board, an opening lesson, the analysis board or a game review, then name, edit or remove them.
- Repertoire drill: the app plays your opponent's moves and you recall yours. Play something else and explore it as a variation with engine evaluation and explanation, or reveal the saved move.
- Spaced repetition per line (new, learning, solid), with the number of due lines shown in the Majlis. Works offline without an AI key.
- Review tells you up to which move your game stayed in your repertoire, and drill results feed your openings skill.
- Limits: not yet tried on a real phone, variations inside the drill are not kept after you leave, and the backup does not include the repertoire yet.

## 0.4.7
### ar
- إصلاح: أي نقلة تعطي كش مات تُحسب حلاً صحيحاً في الألغاز، حتى لو كان الحل المخزّن كش مات آخر، ولا تُسجَّل عليك محاولة فاشلة.
- القاعدة نفسها في بطاقات المراجعة ولحظات مبارياتك وخطوات الدروس، ولم يعد الشرح يقترح «الأقوى» بعد نقلة أنهت المباراة.

### en
- Fix: any move that checkmates now solves a puzzle, even when the stored answer is a different mate, and is not recorded as a miss.
- The same in practice cards, your game moments and lesson steps; the explanation no longer offers a "stronger" move after a mate.

## 0.4.6
### ar
- نديم يصمّم دورتك بنفسه بمفتاحك (Anthropic أو OpenAI): يختار الدروس والمواقف من أخطائك والألغاز وترتيبها وفصولها، ويكتب لك سبب كل واحد وما تنتبه إليه.
- من تعلّم: «اطلب من نديم تصميم دورتك». تظهر الكلفة التقديرية قبل الطلب، ويمكنك إعادة التصميم متى شئت ضمن حدود الإنفاق التي اخترتها.
- أول سبعة دروس افتتاحيات: الإيطالي، لندن، الكبد المقلي (للأبيض وللأسود)، كارو-كان، ومصيدتا مات العالِم وبلاكبيرن. من «افتتاحيات» أو «تعلّم».
- بلا مفتاح تبقى الدورة التي يختارها التطبيق بقواعده.
- حدود: تصميم النموذج لم يُجرَّب بعد مع مزوّد حقيقي، وإذا فشل أو رُفض ردّه يظهر السبب وتبقى دورتك السابقة.

### en
- Nadeem designs your course with your own key (Anthropic or OpenAI): he picks the lessons, positions from your mistakes and puzzles, orders them into chapters, and says why and what to watch for.
- In Learn, ask Nadeem to design your course. The estimated cost shows first, and you can redesign any time within the spending limits you chose.
- The first seven opening lessons: Italian, London, Fried Liver (both sides), Caro-Kann, and the Scholar's Mate and Blackburne Shilling traps. Find them in Openings or Learn.
- Without a key you keep the course chosen by the app's own rules.
- Limits: model design has not yet been tried against a real provider; if it fails or its answer is rejected you see why and keep your previous course.

## 0.4.5
### ar
- «دورتك مع نديم» في تعلّم: دروس مكتوبة ومواقف من أخطائك وألغاز على نقطة ضعفك، ومع كل تمرين سبب اختياره.
- تفتح أي تمرين بأي ترتيب، وتكمل من حيث توقفت، وكلما أنهيت تمارين ظهرت غيرها.
- تعمل بالكامل دون مفتاح ذكاء اصطناعي. وإذا كانت الأدلة قليلة تبدأ بدورة أساسيات وتقول ذلك.
- إصلاح: سطر نديم في الرئيسية لم يعد يظهر ناقصاً عندما لا تكون النقلة مسجّلة.
- حدود: دورة قصيرة متجددة، يختارها التطبيق بقواعده لا نموذج ذكاء اصطناعي، ولا تشمل بعد دورات الافتتاحيات.

### en
- Your course with Nadeem, in Learn: written lessons, positions from your mistakes and puzzles on your weak spot, each with the reason it was chosen.
- Open any item in any order, resume where you stopped, and finishing items brings new ones.
- Works fully without an AI key. With little evidence it starts a basics course and says so.
- Fixed: the coach line on the home no longer shows a blank when the move was not recorded.
- Limits: a short rolling course, chosen by the app's own rules rather than an AI model; opening courses are not in it yet.

## 0.4.4
### ar
- «مهاراتك»: صورة واحدة تجمع مبارياتك المحلّلة وألغازك ودروسك وتمارين المراجعة، تقرأها الرئيسية ونديم.
- كل حكم معه دليله (كم محاولة وكم نجاحاً)، وإذا كانت الأدلة قليلة يقول ذلك بدل أن يحكم.
- زر «تدرّب» يأخذك مباشرة إلى ما يحتاج تدريباً.
- مبارياتك ضد المحرّك داخل شاه صارت تُحلَّل وتدخل في تقييم مهاراتك (حين يكون التحليل في الخلفية مفعّلاً).
- حدود: العتبات أولية، والدرجة من 100 ليست تصنيفاً مثل Chess.com.

### en
- Your skills: one picture built from your analysed games, puzzles, lessons and review drills, read by the home and by Nadeem.
- Every claim shows its evidence (how many tries, how many successes), and says so when there is not enough.
- A practice button takes you straight to what needs work.
- Games you play against the engine in Shah are now analysed and count (when background analysis is on).
- Limits: the thresholds are provisional, and the score out of 100 is not a rating like Chess.com's.

## 0.4.3
### ar
- مركز الألغاز: ألغاز مصنّفة على مستواك، وحسب الموضوع، ومن مبارياتك، وسباق 3 دقائق، والبقاء، ولغز اليوم. بلا أي حدّ يومي.
- الرقعة حرة داخل اللغز: حرّك لك أو لخصمك، وتبقى محاولاتك تفريعاتٍ مع تصنيفها وتقييمها.
- عند الخطأ ترى رد خصمك وشرح المدرّب، والتلميح على ثلاث خطوات: القطعة، ثم النقلة، ثم الحل.
- حدود هذه النسخة: لا يوجد بعد رسم لتطوّر التصنيف، ولا أفضل نتيجة في السباق والبقاء، ولا نسبة لكل موضوع.

### en
- Puzzles hub: rated puzzles at your level, by theme, from your games, a 3-minute sprint, survival and a daily puzzle. No daily limit.
- The board is free inside a puzzle: move for either side, and your tries stay as branches with a class and evaluation.
- A wrong move shows your opponent's reply and the coach's explanation. Hints come in three steps: the piece, the move, then the solution.
- Not in this version yet: a rating chart, personal bests for sprint and survival, and a score per theme.

## 0.4.2
### ar
- التفريعات لم تعد تُمحى عند العودة إلى المباراة أو الدرس: تبقى في قائمة النقلات، وتضغط على أي نقلة لترجع إليها.
- حدودها: تبقى ما دامت شاشة المباراة مفتوحة، وفي الدرس ما دمت في الخطوة نفسها. وإذا خرجت ثم فتحتها من جديد تبدأ فارغة.
- لم يعد المدرّب يقول إن الأخذ «بلا مقابل» لمجرد أنه لا يوجد ردّ فوري على القطعة الآخذة.
- حين يأخذ خصمك قطعة بشكل مباشر يسمّيها المدرّب لك، بدل أن يقول إن سبب الخطأ غير مؤكّد.
- صياغة أوضح لعدد القطع التي لم تُطوَّر بعد.

### en
- Your branches are no longer cleared when you go back to the game or lesson: they stay in the move list, and you can tap any move to return to it.
- Limit: they last while the game screen is open, and in a lesson while you stay on the same step. Reopening starts empty.
- The coach no longer calls a capture "free" just because the capturing piece cannot be taken back at once.
- When your opponent can simply take a piece, the coach names it instead of saying the cause is unverified.
- Clearer wording for how many pieces are still undeveloped.

## 0.4.1
### ar
- أثناء التجربة الحرة في المراجعة ووضع المدرّب والدروس تبقى النقلات التي تجرّبها تفريعاتٍ يمكنك الرجوع إليها، مع تصنيف كل نقلة وتقييمها بعد فحصها. وتُمحى هذه التفريعات عند العودة إلى المباراة أو الدرس.
- يشرح نديم ما فعلته النقلة، وفكرة خصمك، والنقلة الأفضل، والخطة، وما يمكنك الانتباه إليه في المرة المقبلة.
- تبقى الرقعة ظاهرة أثناء قراءة الشرح في الدرس، وقائمة التفريعات قابلة للتمرير وتتبع النقلة المحددة.
- إصلاح لخطأ موجود في 0.4.0: حين يكون الملك في كش، كان المدرّب قد يعدّ القطع المحمية سائبة، فيقول إن النقلة أنقذت قطعاً لم تكن في خطر أصلاً.
- إصلاح: لم يعد المدرّب يذكر خسارة أو كسب مئات النقاط (مثل «997 نقطة») حين يكون المقصود كش مات.

### en
- While you explore in Review, Coach mode, and lessons, your tried moves stay as branches you can jump back to, each with a class and evaluation after the engine checks it. The branches are cleared when you go back to the game or lesson.
- Nadeem explains what the move did, your opponent's idea, the better move, the plan, and what to look for next time.
- The lesson board stays visible while you read the explanation. The variation list scrolls and follows the selected move.
- Fixed a mistake that was also in 0.4.0: when a king was in check, the coach could treat defended pieces as loose and say a move saved pieces that were never in danger.
- Fixed: the coach no longer reports hundreds of points won or lost (such as "997 points") when it means checkmate.

## 0.4.0
### ar
- «تعلّم»: سلّم دروس تفاعلية على الرقعة؛ المرحلة الأولى 70 درساً من 71، ومعها 7 دروس من المرحلة الثالثة، وزر «تابع الدورة» في الصفحة الرئيسية، و«اسأل نديم» داخل الدرس
- الرقعة حرة في المراجعة ووضع المدرّب والدروس: حرّك أي قطعة، لك أو لخصمك، ويقيّم المحرّك نقلتك مباشرة، مع زر للعودة إلى المباراة أو الدرس
- عند الخطأ في الدرس ترى رد خصمك على الرقعة وسبب الخطأ مرة واحدة، ثم تعيد المحاولة أو تأخذ تلميحاً أو تجرّب بحرية
- أسهم خاصة بخصمك (أفضل رد له وتهديده)، ونديم يخاطبك أنت ويسمّي الطرف الآخر خصمك
- حدود هذه النسخة: جُرّبت على المحاكي فقط. شجرة التفريعات والشرح الأوفى تأتي في 0.4.1. الدورات الشخصية التي يصمّمها الذكاء الاصطناعي، والتقدّم الموحّد، ومركز الألغاز ليست فيها بعد
### en
- Learn: a ladder of interactive lessons on the board; 70 of the 71 Stage 1 lessons plus 7 from Stage 3, a "Continue my course" tile on the home, and Ask Nadeem inside a lesson
- The board is free in Review, Coach mode and lessons: move any piece, yours or your opponent's, the engine judges the move live, and one button takes you back to the game or lesson
- A wrong try in a lesson shows your opponent's reply on the board and why, once; then try again, take a hint or explore
- Arrows for your opponent too (best reply and threat), and Nadeem speaks to you and calls the other side your opponent
- Known limits: tested on the emulator only. Kept variation branches and fuller explanations come in 0.4.1. AI-designed personal courses, unified progress and the puzzles hub are not in yet

## 0.3.0
### ar
- «المجلس» صار الصفحة الرئيسية: سطر من نديم ورقعة من مبارياتك، مع صفحات جديدة للتعلّم واللعب والافتتاحيات؛ وحُذفت جلسة اليوم
- بلا حدود للتعلّم: لا دقائق يومية، ولا عدد محدود من اللحظات، ولا سلاسل أيام؛ الحدّ الوحيد هو إنفاق الذكاء الاصطناعي على مفتاحك، ويمكن جعله «بلا حد»
- تقرير المباراة: ملخّص نديم، رسم التقييم، دقة الطرفين، جدول التصنيفات العشرة، واللحظات المهمة؛ الضغط على صفّ يفتح المراجعة عند أول مثال
- نديم صار ورقة تُفتح فوق أي شاشة، ويشرح الموقف بالمحرّك حتى من دون مفتاح ذكاء اصطناعي
- أول فتح جديد بخطوات واضحة وسؤال «هذا أنت؟» قبل مزامنة حساب Chess.com. حدود هذه النسخة: جُرّبت على المحاكي فقط، والنصوص العراقية لم تُراجع بعد
### en
- «Majlis» is the new home: a line from Nadeem and a board from your games, with new Learn, Play and Openings pages; the Today session is gone
- No learning limits: no daily minutes, no cap on moments, no streaks; the only limit is AI spending on your own key, and it can be set to "No limit"
- Game Report: Nadeem's summary, the evaluation graph, both accuracies, the ten move-class table and the key moments; tap a row to open Review at its first example
- Nadeem is now a sheet over any screen, and explains the position with the engine even without an AI key
- A new first open with clear steps and an "Is this you?" check before syncing a Chess.com account. Known limits: tested on the emulator only, and the Iraqi wording is not reviewed yet

## 0.2.0
### ar
- وضع المدرّب: يسألك عن اللحظة المهمة ويعطيك تلميحات قبل الجواب، ثم يشرح بثلاثة مستويات (سطر قصير، شرح كامل، والخط على الرقعة)، مع مسرد للمصطلحات
- شارة «رائعة» للنقلة الوحيدة الجيدة، ويُفحص كل شرح على الرقعة وعلى خط المحرّك قبل أن يظهر لك
- جلسة اليوم مع ملخّص في نهايتها، وذاكرة المدرّب لأخطائك المتكررة، ونسخ احتياطي، وتذكير دراسة اختياري
- رسم التقييم أوضح، وتباين أفضل، وإصلاحات في المراجعة؛ وأُزيلت كل الأزرار التي تفتح Chess.com
- حدود هذه النسخة: جُرّبت على المحاكي فقط وليس على هاتف حقيقي، وبعض نصوص المدرّب بالعربية ما زالت تحتاج مراجعة
### en
- Coach mode: asks you about each key moment and gives hints before the answer, then explains at three depths (one line, full explanation, the line on the board), plus a glossary
- A "Great" badge for the only good move; every explanation is checked against the board and the engine line before you see it
- Today's session with an end-of-session recap, coach memory of your repeated mistakes, backup, and an optional study reminder
- Clearer evaluation graph, better contrast and Review fixes; every button that opened Chess.com has been removed
- Known limits: tested on the emulator only, not on a real phone yet, and some Arabic coach wording still needs review

## 0.1.1
### ar
- استيراد مباريات PGN من ملف أو من النص الملصوق أو من «فتح بواسطة»، ورقعة من أي موضع FEN
- مزامنة Chess.com كل ساعة في الخلفية، مع استبعاد مباريات التدريب أمام المحرّك من إحصاءاتك
- حدود إنفاق للذكاء الاصطناعي وعدّاد استخدام وموافقة صريحة على ما يُرسَل، مع صفحات الخصوصية وحول التطبيق والتراخيص
- أصوات للنقلات في المراجعة وفي الألغاز أيضاً، وأرقام التقييم والنقلات تُعرض بالاتجاه الصحيح في العربية
- إصلاحات في المراجعة: لا اسم «Player» في المباريات القديمة، ومفتاح الأسهم، وشارات النقلات
### en
- Import PGN games from a file, pasted text or "Open with", and open a board from any FEN position
- Hourly Chess.com sync in the background; practice games against the engine no longer count in your stats
- AI spending limits, a usage meter and explicit consent for what is sent, plus Privacy, About and Licences pages
- Board sounds now also play in Review and in puzzles; evaluation numbers and moves read correctly in Arabic
- Review fixes: no more "Player" in older games, an arrow legend, and move badges in the right corner

## 0.1.0
### ar
- أول نسخة من شاه: مبارياتك، لحظات اليوم، والمدرّب
- تحليل كامل على الهاتف بمحرّك Stockfish
- تحديثات تلقائية من داخل التطبيق
### en
- First version of Shah: your games, today's moments, and the coach
- Full on-device analysis with Stockfish
- In-app updates
