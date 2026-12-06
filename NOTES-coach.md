# NOTES — `:core:coach` (wave 2, branch `wave2/coach`)

The coach brain: AI provider layer (Anthropic + OpenAI), encrypted key storage, a tool harness over real app
functions, the grounding guard (hard rule 1), the template coach (no key needed), and the coach persona prompt.
Package `io.miro.shah.core.coach`. Android library. No vendor SDKs: raw HTTP with OkHttp 4.12 +
kotlinx.serialization (both already in the offline cache). **No change to `libs.versions.toml`.** The only build
change: `implementation(project(":core:sources"))` in `core/coach/build.gradle.kts` (for the explorer adapter).

## Layout

| Package | What |
|---|---|
| `config/` | `CoachSettings` (@Serializable: provider, modelId, effort, maxOutputTokens, temperature, dialect, language, baseUrl), `AnswerLength`, `Effort`, `Dialect`, **`CoachModels` — the one file with model ids and per-model request rules** |
| `llm/` | provider-neutral model (`ChatItem`, `ToolSpec`, `LlmRequest`, `LlmEvent`), `AnthropicClient`, `OpenAiClient`, `LlmError` + `LlmErrorText` (AR/EN), `LlmClientFactory`, `ConnectionTester`, SSE reader |
| `security/` | `SecretStore` interface, `AesGcmSecretStore` (AES-256-GCM envelope), `AndroidKeystoreSecrets` (key in AndroidKeyStore, ciphertext in private SharedPreferences), `InMemorySecretStore` (tests/previews) |
| `ports/` | interfaces `:app` implements (below) + `ExplorerOpeningStats` (adapter over `:core:sources` explorer) |
| `tools/` | `ChessFacts` (the fact layer: engine lines, detector facts, classification) and `CoachToolbox` (8 tools, JSON results, ledger registration) |
| `grounding/` | `EvidenceLedger`, `GroundingGuard`, `StreamingGuard` |
| `template/` | `TemplateCoach` (AR standard / AR Iraqi / EN sentences per fact, class, game, profile), `TemplateChat` (no-key chat), `IntentDetector` |
| `prompt/` | `CoachPrompts.system(settings, profile)` |
| `agent/` | `CoachAgent` (tool loop), `CoachSession` (+ `SessionSnapshot`), `CoachEvent`, `CoachReply`, `CoachAction`, `CoachAttachment`, `AgentLimits`, `LiveGameGuard` |
| `Coach.kt` | facade for `:app`: AI when provider + key exist, template coach otherwise; same events either way |

## Public API (what `:app` calls)

```kotlin
val secrets = AndroidKeystoreSecrets.create(context)          // SecretStore
val coach = Coach(settings = { settingsRepo.current }, clients = LlmClientFactory(secrets), ports = CoachPorts(...))
coach.ask(session, "Why was Bd3 bad?", CoachAttachment(gameId = "g1", ply = 35)).collect { ev ->
    when (ev) {
        CoachEvent.Thinking -> …                    // "يفكّر…"
        is CoachEvent.ToolRunning -> ev.label       // "أسأل المحرّك…" / "Asking the engine…"
        is CoachEvent.Text -> append(ev.text)       // already grounding-checked
        is CoachEvent.Done -> ev.reply              // text, lines (CheckedLine.engineBacked → "✓ Checked by the engine"), actions, usage
        is CoachEvent.Failed -> ev.message + ev.actions  // SCREENS C1 error bubbles (SetUpKey / Retry / UseBasic / NewChat)
    }
}
// Stop button: cancel the collecting coroutine (cancels the HTTP call; dangling tool calls are closed).
// Persist chats: session.snapshot() (JSON via SessionSnapshot.serializer()); CoachSession.restore(snapshot).

// S2 "AI coach"
secrets.put(Provider.ANTHROPIC, pasted); secrets.last4(Provider.ANTHROPIC); secrets.remove(...)
CoachModels.presets(provider)                         // dropdown before a key exists; defaultFor(provider)
clients.create(settings)!!.listModels()               // live list after a valid key
ConnectionTester().test(client, settings)             // ConnectionResult.Ok(millis) | Failed(LlmError)
LlmErrorText.test(error, lang) / LlmErrorText.connected(millis, lang)
settings.preset?.acceptsTemperature / acceptsEffort   // disable "Creativity" / "Thinking effort" with the caption

// Template coach anywhere (review summary card, coach line, Today)
TemplateCoach(lang, dialect).move(moveAnalysis, you) / .gameSummary(analysis, you) / .fact(f, you, mover) / .intro(profile)
```

## Ports `:app` must implement (`ports/Ports.kt`)

| Port | Backed by | Notes |
|---|---|---|
| `CoachEngine` (suspend `evaluate(fen, EvalRequest): EngineEval`) | `:core:engine` | Scores White's view (the `:core:analysis` contract). `EngineEvaluator.asCoachEngine()` adapts a blocking evaluator. `:core:engine` has its own `EngineEval`/`Score` types, so `:app` converts (`Score.fromSideToMove` is not needed — engine scores are already White-view; map `Mate(moves, winner)` → `Score.Mate(±moves)`). |
| `GameRepository` (`recent(limit)`, `game(id)` → `StoredGame(ref, game, analysis?)`) | `:core:data` | Finished games only. `GameRef.userSide` = Ali's colour. |
| `PlayerProfileProvider` | `:core:data` profile | `lichessEquivalent` (Lichess-scale rating for explorer bands and puzzle rating) is computed by `:app`/`:core:data`; the coach does not guess a Chess.com→Lichess mapping. |
| `OpeningStatsProvider` | use `ExplorerOpeningStats(OpeningExplorerClient(sharedHttp, tokenProvider = …), hasLichessToken = …)` | Lichess DB around the rating (rapid+blitz) with a token; masters fallback without a token or on 401 (and the tool tells the model so). |
| `PuzzleFinder` (`find(theme, rating, count)`) | `:core:data` puzzles (bundled subset + online) | `PuzzleRef.fen` = position the solver sees (after the setup move). Solutions are never sent to the model. |
| `LiveGameCheck` (`isLive(fen?, gameId?)`) | `:app` (Chess.com current games, when detectable) | Default `NEVER`. Word check (`LiveGameGuard`) and the prompt are the other two layers. |

Missing ports are fine: the matching tool answers "not available" and the template chat falls back to the key offer.

## Model ids and where they came from (checked 2026-12-06)

| Provider | Default | Selectable | Source |
|---|---|---|---|
| Anthropic | `claude-sonnet-5-5` (latest Sonnet) | `claude-opus-5-5`, `claude-haiku-5-5` | Claude API reference bundled with Claude Code (`claude-api` skill, model table cached 2026-11-03). |
| OpenAI | `gpt-6.2-sol` ("Choose GPT-6.2 Sol to balance intelligence and cost") | `gpt-6.2-astra` (top), `gpt-6-luna` (cost-sensitive) | developers.openai.com/api/docs/models (+ guides/latest-model, changelog: Astra/Sol released 2026-11-17), read live by a research sub-agent. |

Request rules encoded in `CoachModels`/clients:
- **Anthropic**: `anthropic-version: 2026-10-21`; **no temperature** (sampling params are a 400 on that version for every model);
  `thinking` omitted (adaptive is the default on all three; `disabled` is a 400 on Opus/Sonnet 5.5); effort via
  `output_config.effort` (always sent: Opus/Haiku 5.5 default to medium, Sonnet 5.5 to high); `tool_choice` only
  `auto`/`none` (forced choice is a 400 on 5.5); thinking blocks replayed verbatim with signatures; system prompt with
  `cache_control`. On the official endpoint only: `fallbacks: "default"` + `anthropic-beta: server-side-fallback-2026-07-01`
  for Sonnet/Opus 5.5 (refusal fallback; Haiku has none) and `eager_input_streaming: true` on tools. Blocks before a
  mid-stream `fallback` block (except text) are neither run nor replayed. `stop_reason: refusal` → `LlmError.Refused`.
- **OpenAI**: Responses API, `store: false`, whole conversation each call, output items (incl. encrypted reasoning)
  replayed verbatim, `function_call_output` for results, instructions as a leading `developer` item,
  `reasoning.effort` low/medium/high, `max_output_tokens` (≥16), **no temperature** for the GPT-6.x presets
  (docs: "omit temperature" for GPT-6.2; Luna undocumented, omitted). Unknown `gpt-4*` ids get temperature, no effort.
- Unverified on the live APIs: everything was tested against MockWebServer only (no key was used or looked for).
  OpenAI's error body shape and the exact 401/404 `code` strings were marked UNVERIFIED by the docs check; the mapping
  also keys on HTTP status, so it holds either way.

## Key storage

`AesGcmSecretStore`: AES-256-GCM, fresh 12-byte IV per write (AndroidKeyStore generates it), provider name as AAD,
stored as base64(iv‖ciphertext+tag) under `ai_key_anthropic` / `ai_key_openai` in SharedPreferences `shah_ai_keys`.
Key alias `shah_ai_keys_v1`, non-exportable, GCM only, randomized encryption required. A tampered or undecryptable
value is removed (e.g. restored on a new phone without the Keystore key); a transient Keystore error keeps it.
**`:app` should exclude `shah_ai_keys.xml` from backup / device transfer** (`dataExtractionRules`) — a restored copy
can't be decrypted anyway. Keys are sent only in the provider's auth header; error details never include request
headers. Tests use a software AES key (`ConnectionAndSecretsTest`); the AndroidKeyStore wrapper itself is not
unit-testable on the JVM.

## Grounding (hard rule 1)

- Every tool result registers its positions, engine/fact lines ("backed" moves), evals (pawns), mate distances,
  percentages and material counts in the session's `EvidenceLedger`. Profile accuracy and attached positions too.
- `GroundingGuard` checks AI text **sentence by sentence before it is shown** (`StreamingGuard`):
  signed evals (+1.3, −0.8), decimal "1.5 pawns", `#3`/`M3`/"mate in 3"/«مات في 3», and percentages must match the
  ledger (±0.1 pawn, ±1 %); otherwise replaced by `[?]`. Runs of SAN (with move numbers) are replayed from every
  known position; illegal runs or false `+`/`#` are replaced by «[نقلات غير صحيحة حُذفت]» / "[illegal moves removed]".
  Lone bare squares ("e4") count as square names. Arabic-Indic digits are normalised to Western.
- `CoachReply.lines` = all legal lines with `engineBacked` (every move part of a tool line) for the evidence UI;
  `CoachReply.issues` = what was removed.

## Agent harness

`CoachAgent.ask`: live-game guard → append user turn (+ attachment note) → loop: stream model call → guard text →
append assistant turn (native blocks) → stop on refusal / max_tokens (tools from such a turn are never run) → run
tool calls (≤4 per step; extra calls and invalid JSON get error results) → append results → repeat. Caps
(`AgentLimits`): 6 model calls per question (the last one is sent with `tool_choice: none`), 40k output tokens per
question, 40 questions per session ("start a new chat"). Cancellation cancels the HTTP call and closes dangling tool
calls; the session stays append-only (both providers validate replayed reasoning against the prior history).

Tools: `analyse_position(fen, lines)`, `explain_move(fen, move)`, `get_game(game_id)`, `list_recent_games(limit)`,
`get_key_moments(game_id)`, `get_profile()`, `opening_stats(fen, rating?)`, `find_puzzles(theme, rating?, count)`.
Results are compact JSON with numbered SAN lines, evals as "+0.3" (White's view) / "#3", win chances in %, and a
`plain_explanation` from the template coach that the model can rephrase.

## Template coach (no key)

Covers every `Fact` type (`TacticFact` × all motifs × PLAYED/MISSED/ALLOWED, `HangingPieceFact` ALLOWED/MISSED,
`MissedThreatFact`, `EngineFact`, `SacrificeFact`), all `MoveClass`es, move/moment/game summaries, profile intro, key
offer, live-game refusal, study suggestion. Arabic plural forms for points/moves/games; moves and squares wrapped in
U+2066…U+2069 so SAN reads correctly inside RTL text. `TemplateChat` intents: greeting, explain my last game, what
should I study (puzzles action), why was this move bad (game+ply or FEN+move), live game; anything else → «أستطيع
الإجابة على هذا بشكل أفضل مع مفتاح AI. ما أعرفه الآن: …» + `SetUpKey` (never a dead end).

## Tests

`./gradlew --no-daemon --offline :core:coach:testDebugUnitTest` → **65 tests, 0 failures**:
AgentTest 10, AnthropicClientTest 10, ConnectionAndSecretsTest 9, ExplorerAndPromptTest 3, GroundingGuardTest 7,
OpenAiClientTest 6, TemplateCoachTest 13, ToolboxTest 7. All network tests use MockWebServer and the fake key
`test-key-not-real-0000`; engine numbers are hand-written stand-ins.

- Provider contracts: request shape (headers, version, tools, effort, no temperature, fallbacks/eager only on the
  official endpoint, tool_choice none on the last step), SSE parsing (text, tool_use with split input JSON, thinking
  signature; OpenAI text, function calls, reasoning items), tool-call round trip (native replay + tool results),
  error mapping (401/403/404/429 rate vs quota/400 credit/413-context/5xx/529, mid-stream error events, cut streams,
  connection refused), refusal and fallback boundary, list models, connection test per error class with AR/EN text.
- Harness with a scripted fake model: tool loop + grounding, step cap, tool-call cap, invalid JSON, live game (words
  and port), refusal / max_tokens (tools not run), provider error → actions, cancellation, session limit,
  snapshot JSON round trip, end to end with the real Anthropic client over MockWebServer, facade falls back to the
  template coach without a key.
- Grounding guard: invented evals/percents/mates stripped, tolerances, sign forms, non-evals untouched (results,
  dates, ranges), illegal lines removed, engine-backed flag, false check/mate signs, bare squares, Arabic text and
  digits, streaming hold-until-sentence.
- Template coach: every fact type from real detector output on known positions, in EN / Standard AR / Iraqi AR.

`:app:assembleDebug` builds with the module (no `:app` code uses it yet).

## Gaps / not done

- **Not run against the real APIs** (by design: no key). The first real "Test connection" is the live check.
- `:app` wiring (ports, S2 screen, persistence of settings and sessions, backup exclusion) is not done here.
- Iraqi Arabic wording was written by me, not a native speaker: worth a read by Ali (e.g. «يگدر», «چان», «دزّها»,
  «علمود», «تنطيك»).
- Privacy minimiser (FEATURE-PARITY M21: pseudonymise names before sending to the provider), spending limits (M19),
  consent screen (M20), coach memory tools (M7), diagnostics copy (M24) — not in this module yet. Tool results do send
  player names/ratings of games to the chosen provider (SCREENS S2 privacy line says so).
- Grounding limits: a lone pawn move written as a bare square ("play e5") is not checked (treated as a square name);
  qualitative claims ("White is winning") are not checked — the prompt asks the model to call the engine first and
  the tool gives a verdict it can repeat. Unsigned whole numbers ("wins 3 points") are not checked.
- No automatic retry on 429/529 (the UI offers Retry). No server-side compaction; long chats hit the 40-question cap.
- `max_tokens` presets (4k/8k/16k) include thinking; at High effort on Opus a long answer may need "Long".
- The `cache_control` on the system prompt only helps when tools + system exceed the model's minimum cacheable size.
