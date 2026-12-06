# Changelog

`tools/release/publish.ps1` reads the section for the version in `version.properties`:
`### ar` and `### en`, 1–5 bullets each (shown in the in-app update sheet and the GitHub release).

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
