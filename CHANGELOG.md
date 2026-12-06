# Changelog

`tools/release/publish.ps1` reads the section for the version in `version.properties`:
`### ar` and `### en`, 1–5 bullets each (shown in the in-app update sheet and the GitHub release).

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
