# Wave 36 — Opponent prep

P2 #18, based on v0.4.9 (`a3ebbba`). Enter a Chess.com username from Learn › Opponent prep, or reopen your latest saved opponent from Majlis.

- Shah reads the public archive with the existing serial PubAPI client. It starts with the six most recent available archive months and can fetch every older month in batches. It keeps rated, completed standard games from the normal starting position. Month cache files use HTTP ETags and can be rebuilt. Profile and rapid rating are optional.
- You can switch your colour and filter the sample by the ratings of the players your opponent faced. Frequencies are conditional on games that reached the same move order and had a next move. The board labels the visible archive arrows with percentages and the table lists every observed move with its denominator.
- The forecast follows your saved repertoire where the sample contains that move, and uses observed moves elsewhere. You can use up to two alternate replies at the first opponent decision or make a plan from a different tree branch. An on-demand local Stockfish check grades the forecast and shows the first confirmed significant opponent error, its frequency, an inline explanation and a legal response line when available. You can step through the response on the board.
- The board uses Review’s any-colour move rules, variation tree and engine judgement. Sibling moves retain their evaluations and classifications within the study. Clock estimates use consecutive clock marks from your opponent’s side with increment accounted for. The card gives early and later medians with move counts.
- Drill opens the existing repertoire recall screen. It reuses a matching line and its history or saves a new line through the existing repository. After a verified error, the drill can continue into the engine response. Saved usernames use a new KV key with line-by-line tolerant parsing. There is no schema or repertoire format change.

## Verification

- Ran `gradlew.bat test :app:assembleDebug --max-workers=4 --offline --no-daemon -I build/wave36-gradle.init.gradle -Pshah.skipSigning=true -Pshah.engine.emulator=true -Pkotlin.compiler.execution.strategy=in-process`. Added a local Gradle init script, `build/wave36-gradle.init.gradle`, to redirect the sources module’s build output after Windows locked its original JAR. Full log at `C:\projects\shah-wt\wave36\build\wave36-verification.log`.
- JUnit reported 1,750 cases, 0 failures, 0 errors and 6 skips. The six prep tests run in both app variants. The test PGNs are two recorded games extracted from the existing sanitised Chess.com month fixture under `core/sources/src/test/resources`. The prep tests make no network calls.
- Used a separate Android 16 x86_64 emulator (`emulator-5596`) in Arabic, with light and dark themes and no linked account or AI key. Fetched public archive data for Hikaru, checked opening reply counts and arrows, switched colour, used the 600–799 filter, retained and reopened sibling replies, checked the forecast and an alternative with Stockfish, and recalled e4 in the repertoire drill. The two checked forecasts had no significant opponent error at the selected search depth. The positive opponent-error selection is covered by the offline unit tests.
- Exercised empty, loading, cancel, unknown user and offline. Restored connectivity and fetched from the same screen. A debug reinstall kept the saved opponent and the repertoire entry. The crash buffer was empty. The signed release upgrade has not been exercised.
- Arabic screenshots are in `C:\projects\shah-wt\wave36-shots`. The empty, cancelled, reply-arrow and drill screenshots were taken before the final Arabic count copy and connectivity changes.

## Scope and open items

- PO §B2 calls for a smoothed population prior and standalone rating-band prep. This wave is explicitly independent of the unfinished Lichess explorer database. The rating filter uses only the selected opponent’s own archive, so the UI reports observed percentages. The separate population prior and named-independent prep remain open.
- Archive branches use exact move order. Position keys are used to match your repertoire, but parallel move orders are not pooled as transpositions. The engine check covers the chosen forecast. It does not search the full archive for all recurring errors or generate an engine-vetted surprise line automatically.
- The render includes a Shadow match button. Shadow is P2 #19 and was left out of this wave. There is no Chess.com link-out or AI-key requirement.
