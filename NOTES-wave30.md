# wave30 — AI-designed personal course

Branch: `wave30/ai-course`  
Worktree: `C:\projects\shah-wt\wave30`  
Base: `main` at `8877245` (v0.4.5)

## Built

- Added a grounded course-design pipeline in `core/coach`:
  - `CourseFactPack` contains the player profile, R7 skill state, analysed-game mistake patterns and moments, opponents/openings, lesson/puzzle progress, and verified candidates.
  - Candidate IDs are generated from real available items: `lesson:<id>`, `moment:<gameKey>:<ply>`, and `puzzle:<id>`.
  - `CourseDesigner` sends the fact pack to the configured Anthropic or OpenAI client, parses strict JSON, validates it, performs one repair retry, and otherwise returns a safe failure for the existing rules course.
  - No FEN, move, evaluation, percentage, rating, count, candidate, or fact can be supplied by the model unless it is already present in the fact pack.
- Wired the design into the existing Learn course card:
  - Without a usable key/profile-sharing consent, the rules course remains and the card points to Nadeem settings.
  - With a usable configured provider, the card shows approximate cost from `CoachPrices`, allows redesign, and exposes validated goal/item reasoning, thinking habit, and mastery checks.
  - There are no daily limits or time/session caps.
- Persisted the validated design in the existing key-value course store under `personal_course_ai_design_v1`, while preserving existing item progress in `personal_course_v1`; no Room schema migration was needed.
- Fixed the completed-analysis Learn status so `3 of 3` resolves to the ready message even when patterns or moments exist.
- Removed the superseded Personal Course AI wording/`aiAvailable` path.
- The existing OpenAI client and client factory were already present and support both provider paths; no duplicate client was added.
- No opening-lesson files were changed.

## Prompt and contract

The system prompt requires the model to return JSON only, with this shape:

```json
{
  "goal": "string",
  "whyFactIds": ["fact-id"],
  "chapters": [
    {
      "title": "string",
      "factIds": ["fact-id"],
      "items": [
        {
          "candidateId": "candidate-id",
          "why": "string",
          "watchFor": "string",
          "masteryCheck": "string",
          "factIds": ["fact-id"]
        }
      ]
    }
  ]
}
```

The model chooses course length and chapter/item order. It must reference fact IDs for the goal, chapters, and each item, and may not invent board positions, moves, engine facts, numeric facts, or candidate IDs. No daily schedule is requested.

## Validation and fallback

`CourseDesignValidator` rejects:

- unknown fact IDs or candidate IDs;
- repeated candidates, blank required text, or items without supporting fact references;
- FENs or UCI moves not present in the selected candidate’s verified facts;
- numeric tokens not present in the supplied verified profile/facts;
- malformed JSON, unknown JSON fields, or an invalid contract.

The pipeline makes one repair request containing the validation errors. If the repaired response still fails, the app does not display model text and keeps the deterministic rules course with a plain fallback message.

## Tests and verification

Command run from the worktree:

```text
gradlew test :app:assembleDebug --no-daemon
```

Result: `BUILD SUCCESSFUL`  
Aggregated XML result: `1654 tests, 0 failures, 6 skipped`.

Added fake-LLM tests for fact/contract parsing, persistence roundtrip, unknown IDs, invented FEN/moves/numbers, repair retry, and fallback. Added course-order and completed-analysis behavior tests. No test calls a real model or network.

Debug APK:

`C:\projects\shah-wt\wave30\app\build\outputs\apk\debug\app-debug.apk`

## Emulator screenshots

- `C:\projects\shah-wt\wave30\screenshot-wave30-launch.png`
- `C:\projects\shah-wt\wave30\screenshot-wave30-learn-no-key.png`
- `C:\projects\shah-wt\wave30\screenshot-wave30-learn-current.png`

The debug APK was installed from a clean app-data state on `emulator-5554` under the debug package `io.miro.shah.debug`. The no-key course card was reached and visually checked: it keeps the rules course, explains that an AI key/profile sharing enables Nadeem’s design, and offers “Open Nadeem settings”. I did not enter a fake/real API key, read any key, or call a provider. Therefore the configured-key screen, real model response, redesign flow, and provider error handling remain untested on-device.

## Not done / limitations

- No real model or API endpoint was called.
- No API key or token was entered, read, stored, or included in the worktree.
- No configured-key emulator screenshot is available.
- No release, merge, push, or main/worktree mutation was performed.
- No Room migration was required; upgrade-from-0.4.5 behavior is covered by preserving the existing store keys, but a full installed-upgrade drill was not run.


## Owner review follow-up — 2026-12-07

Merged local `main` at `959d222` into `wave30/ai-course` as `f5f6073`. The implementation is commit `98be253`. Lesson content comes from the merge, with no edits to the lesson assets in the implementation.

- The model selects chapters and an exact ordered subset. The offer includes every verified bundled lesson, including all seven opening lessons, with finished lessons marked. It also includes up to 24 playable own-game mistakes when game-history sharing is enabled and up to 20 legal puzzles across five themes near the player's estimated puzzle level. Puzzle facts use the actual puzzle rating. The model gets verified SAN and UCI plus compact training and progress context.
- The course store saves the model's selected references with its chapter structure. Existing progress records still supply the completion status. Opened items and the resume target survive restart. Missing selections remain visible as unavailable and the course advances to an available selection. The lesson player also saves the resume position when the learner continues past a concept card.
- The designed card has chapter headings, cost and redesign actions in Arabic and English. A failed redesign retains the prior plan. Generation uses the app language, including candidate titles and coaching prose. After a language switch, the app offers a redesign for guidance in the new language while keeping the item order and progress available.
- The validator checks numbers in the goal and accepts numbers supported by the relevant selection. It checks SAN and UCI with candidate evidence and permits ordinary square mentions. It repairs rejected JSON or content once and reports a short localized failure reason.
- Each request has a five-minute transport deadline and a 16,000, 25,000 or 32,000-token output budget according to model effort. Both providers count thinking and visible text against the output budget. The price estimate uses the serialized request, the output allowance, and an estimate for the possible repair request. The course has no daily request or cost cap. The account spending pause and monthly cap apply. [Anthropic thinking](https://platform.claude.com/docs/en/build-with-claude/thinking), [OpenAI reasoning](https://developers.openai.com/api/docs/guides/reasoning)

The final screenshot runs offered **128 candidates** in each language, with 84 lessons, 24 synthetic own-game moments, and 20 puzzles. The fact pack measured **45,949 UTF-8 bytes in Arabic** and **42,366 in English**. The app estimated **14,857** and **14,535** input tokens respectively, including prompt overhead. These figures describe the fixture and vary with evidence and candidate content.

### Verification

- `gradlew test :app:assembleDebug --no-daemon` completed successfully. Across the generated JUnit XML, 1,674 tests were reported, with 0 failures, 0 errors, and 6 skipped. The aggregate includes variant-specific runs.
- Installed the debug APK on `emulator-5554`. Used the debug-only `course-ai` provider from the normal Learn card to generate Arabic and English designs with an opening lesson, an own-game moment and a puzzle. Checked the design and redesign actions, localized chapters and coaching copy, the quote, the language switch, and a simulated network failure that preserved the previous design.
- Revealed the selected own-game moment, solved the selected puzzle, and passed the Italian lesson. The player advanced between the selected item types and the course reached 3 of 3. A force-stop and reinstall of the debug APK preserved the English design and 2-of-3 progress during that run. After removing the synthetic games during the Arabic run, the card marked its selected moment unavailable and Continue opened the selected puzzle.
- Inspected the compiled classes for both variants. The fake provider was present in debug and absent from release. The test action can be enabled in debug using `adb shell am broadcast -n io.miro.shah.debug/io.miro.shah.debug.DebugSeedReceiver --es cmd course-ai --ez fixture true`. The optional `--ez fail true` simulates a network failure. The fixture games were removed and the fake was disabled after verification.

### Artifacts

- Arabic designed card — `C:\projects\shah-wt\wave30\screenshot-wave30-designed-ar.png`
- English designed card — `C:\projects\shah-wt\wave30\screenshot-wave30-designed-en.png`
- Debug APK — `C:\projects\shah-wt\wave30\app\build\outputs\apk\debug\app-debug.apk`
- Gradle log — `C:\Users\PREDATOR\AppData\Local\mirokey\default\work\acca19b424fa44659b8c72332e580f76\wave30-gradle.log`

### Untested

- Live provider authentication, provider-specific response quality, actual latency, token counts and billing. All course requests in verification used fakes with no API keys.
- An installed upgrade from a signed production APK and behavior on physical devices. The earlier design JSON format is covered by a compatibility test, and the debug reinstall was tested on one emulator.
- Individual provider failures other than the simulated network error were checked in tests rather than through the emulator. The generated JUnit reports record six skipped tests.

Changes are committed on `wave30/ai-course`. Local `main` remains at `959d222`. No push or release was performed.
