# wave37 — follow-ups of 0.4.8/0.4.9 (finished by Miro)

The antigravity worker timed out with everything uncommitted and no notes. Miro read the diff, ran the build and committed it.

## Items
1. Curriculum LearnLadder: `NodeState.LOCKED` -> `UPCOMING`; every written lesson opens in any order (`NodeUi.canOpen`), no locked look (R8/R19).
2. Personal course ladder: button label per item kind (lesson «افتح الدرس», puzzle «حلّ اللغز», moment «افتح الوضعية», done «أعد التدريب»).
3. Repertoire storage decodes row by row (`decodePreserving`): a bad row is skipped and kept verbatim on write, never deleted; an unreadable root refuses to overwrite.
4. Saving a duplicate line says «هذا الخط محفوظ في ذخيرتك بالفعل» (`DuplicateRepertoireLineException`).
5. Backup export/import includes `repertoire` (default empty, so old backups still import); merge keeps the copy with newer review history.
6. Drill: tried variations stay as branches (`DrillSession`), per question and after moving on; any-side moves while exploring; prev/next + return to line.
7. Arabic percent: `%` values isolated LTR (FSI/PDI) in strings and in TemplateCoach/MoveExplainer.

## Verification
- `gradlew test :app:assembleDebug --max-workers=4`: BUILD SUCCESSFUL; test results 1754 cases, 0 failures, 6 skipped (test tasks were up to date with the worker's run of the same tree).
- Worker shots (AR) for items 1, 2, 4, 7 in shah-wt\wave37-shots. Items 3, 5, 6 are covered by unit tests only until the merge drill.

## Known limits
- Merge by id with different moves: the newer copy replaces the older (edit semantics).
- Drill branches live for the session only; they are not stored.
