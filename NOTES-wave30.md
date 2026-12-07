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
