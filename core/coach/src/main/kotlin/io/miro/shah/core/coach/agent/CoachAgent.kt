package io.miro.shah.core.coach.agent

import io.miro.shah.core.chess.FenResult
import io.miro.shah.core.chess.Position
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.coachmode.plainText
import io.miro.shah.core.coach.coachmode.verifiedLines
import io.miro.shah.core.coach.grounding.GroundingGuard
import io.miro.shah.core.coach.grounding.StreamingGuard
import io.miro.shah.core.coach.llm.ChatItem
import io.miro.shah.core.coach.llm.LlmClient
import io.miro.shah.core.coach.llm.LlmError
import io.miro.shah.core.coach.llm.LlmErrorText
import io.miro.shah.core.coach.llm.LlmEvent
import io.miro.shah.core.coach.llm.LlmException
import io.miro.shah.core.coach.llm.LlmRequest
import io.miro.shah.core.coach.llm.StopReason
import io.miro.shah.core.coach.llm.ToolResult
import io.miro.shah.core.coach.llm.Usage
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.ports.PlayerProfile
import io.miro.shah.core.coach.prompt.CoachPrompts
import io.miro.shah.core.coach.template.TemplateCoach
import io.miro.shah.core.coach.template.Intent
import io.miro.shah.core.coach.template.IntentDetector
import io.miro.shah.core.coach.tools.CoachToolbox
import io.miro.shah.core.coach.trust.Minimizer
import io.miro.shah.core.coach.trust.SharingCategory
import io.miro.shah.core.coach.trust.UsageGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Caps for one user turn. Steps = model calls; the last allowed step is sent with tools disabled so it must answer. */
data class AgentLimits(
    val maxSteps: Int = 6,
    val maxToolCallsPerStep: Int = 4,
    /** Output tokens (incl. thinking) summed over the steps of one turn; past it, the next step must answer. */
    val maxOutputTokensPerTurn: Int = 40_000,
    /** Past this many questions in one session the coach asks for a new chat (SCREENS "This chat is long"). */
    val maxUserTurns: Int = 40,
)

/**
 * The AI coach: a tool loop over real app functions ([CoachToolbox]) with every streamed sentence passed through the
 * [GroundingGuard] before it is emitted. Cancelling the collector cancels the HTTP call; dangling tool calls are
 * closed so the session stays valid for the next question.
 */
class CoachAgent(
    private val client: LlmClient,
    private val settings: CoachSettings,
    private val ports: CoachPorts,
    private val profile: PlayerProfile? = null,
    private val limits: AgentLimits = AgentLimits(),
    /** M12/M19: counts the question against the daily limit before the first model call (null = no limits). */
    private val guard: UsageGuard? = null,
    /** The player's own usernames, replaced by pseudonyms toward the provider unless names are shared (M21). */
    private val ownNames: List<String> = emptyList(),
    private val toolbox: CoachToolbox = CoachToolbox(ports, settings.language, TemplateCoach(settings.language, settings.dialect),
        sharing = settings.sharing),
) {
    /** The profile is only sent when the user shares it (M20). */
    private val sharedProfile = profile?.takeIf { settings.sharing.profile }
    private val system = CoachPrompts.system(settings, sharedProfile)
    private val template = TemplateCoach(settings.language, settings.dialect)
    private val lang = settings.language

    fun ask(session: CoachSession, question: String, attachment: CoachAttachment? = null): Flow<CoachEvent> = flow {
        // M20: nothing is built or sent before the user allowed this provider.
        if (!settings.sharing.allows(client.provider)) {
            val e = LlmError.ConsentNeeded(client.provider)
            emit(CoachEvent.Failed(e, LlmErrorText.chat(e, lang), listOf(CoachAction.SetUpKey, CoachAction.UseBasic)))
            return@flow
        }
        if (LiveGameGuard.mentionsLiveGame(question) || ports.liveGame.isLive(attachment?.fen, attachment?.gameId)) {
            val text = template.liveGameRefusal()
            session.append(ChatItem.User(question))
            session.append(ChatItem.Assistant(text))
            emit(CoachEvent.Done(CoachReply(text, CoachMode.AI, liveGameRefusal = true)))
            return@flow
        }
        if (session.userTurns >= limits.maxUserTurns) {
            val e = LlmError.ContextTooLong(null, "session has ${session.userTurns} questions")
            emit(CoachEvent.Failed(e, LlmErrorText.chat(e, lang), listOf(CoachAction.NewChat)))
            return@flow
        }

        try {
            guard?.beginQuestion()
        } catch (e: LlmException) {
            emit(CoachEvent.Failed(e.error, LlmErrorText.chat(e.error, lang), actionsFor(e.error)))
            return@flow
        }

        val minimizer = Minimizer(settings.sharing.playerNames, session.names, ownNames)
        val attached = attachment?.fen?.let { (Position.parseFen(it) as? FenResult.Ok)?.position }
        attached?.let { session.ledger.addPosition(it.fen) }
        sharedProfile?.averageAccuracy?.let(session.ledger::addPercent)
        val context = attachment?.moveContext?.takeIf { it.fenBefore == attached?.fen && it.uci == attachment.moveUci }
        val facts = context?.let { c ->
            runCatching { MoveExplainer(template).explain(c) }.getOrNull()?.also { explanation ->
                explanation.verifiedLines().forEach(session.ledger::addLine)
                c.winBest?.let(session.ledger::addPercent)
                c.winPlayed?.let(session.ledger::addPercent)
                c.alternatives.mapNotNull { it.winChance }.forEach(session.ledger::addPercent)
            }
        }?.plainText(template)
        session.append(ChatItem.User(minimizer.text(question) + attachmentNote(attachment, attached, minimizer) +
            (facts?.let { "\n\n[Board and engine evidence for this move. Explain these findings in plain words.\n${minimizer.text(it)}]" } ?: "")))
        val shared = linkedSetOf(SharingCategory.QUESTIONS_AND_POSITIONS)
        if (sharedProfile != null) shared += SharingCategory.PROFILE

        val guard = StreamingGuard(GroundingGuard(lang), session.ledger) { listOfNotNull(attached) }
        val answer = StringBuilder()
        val tools = ArrayList<String>()
        var usage = Usage()
        var steps = 0
        var stoppedEarly = false
        try {
            while (true) {
                steps++
                val last = steps >= limits.maxSteps || usage.outputTokens >= limits.maxOutputTokensPerTurn
                emit(CoachEvent.Thinking)
                var done: LlmEvent.Completed? = null
                var newStep = answer.isNotEmpty()
                suspend fun show(checked: String) {
                    if (checked.isEmpty()) return
                    val text = minimizer.restore(checked)
                    val out = if (newStep && !answer.endsWith("\n")) "\n\n$text" else text
                    newStep = false
                    answer.append(out)
                    emit(CoachEvent.Text(out))
                }
                client.stream(LlmRequest(system, session.items, toolbox.specs, settings, allowTools = !last)).collect { ev ->
                    when (ev) {
                        is LlmEvent.TextDelta -> show(guard.push(ev.text))
                        is LlmEvent.ToolCallStarted -> emit(CoachEvent.ToolRunning(ev.name, toolbox.label(ev.name, lang)))
                        is LlmEvent.Completed -> done = ev
                    }
                }
                show(guard.flush())
                val c = done ?: throw LlmException(LlmError.Server(null, "no completion"))
                usage += c.usage
                session.append(ChatItem.Assistant(c.text, c.toolCalls, c.native))

                if (c.stopReason == StopReason.REFUSAL) {
                    session.closeDanglingToolCalls("not run: the request was declined")
                    val e = LlmError.Refused(null)
                    emit(CoachEvent.Failed(e, LlmErrorText.chat(e, lang), emptyList(), answer.toString()))
                    return@flow
                }
                if (c.stopReason == StopReason.MAX_TOKENS) {
                    // A cut tool call may have a truncated input: never run it.
                    session.closeDanglingToolCalls("not run: the answer was cut off")
                    if (answer.isBlank()) {
                        val e = LlmError.Truncated(null)
                        emit(CoachEvent.Failed(e, LlmErrorText.chat(e, lang), listOf(CoachAction.Retry)))
                        return@flow
                    }
                    stoppedEarly = true
                    break
                }
                if (c.toolCalls.isEmpty() && c.invalidToolCalls.isEmpty()) break
                if (last) {
                    session.closeDanglingToolCalls("not run: step limit reached, answer with what you have")
                    stoppedEarly = true
                    break
                }
                val results = ArrayList<ToolResult>()
                c.toolCalls.forEachIndexed { i, call ->
                    if (i >= limits.maxToolCallsPerStep) {
                        results += ToolResult(call.id, call.name, """{"error":"too many tool calls at once; ask again if needed"}""", true)
                    } else {
                        emit(CoachEvent.ToolRunning(call.name, toolbox.label(call.name, lang)))
                        tools += call.name
                        SharingCategory.forTool(call.name)?.takeIf { settings.sharing.allows(it) }?.let { category ->
                            shared += category
                            if (category == SharingCategory.GAME_HISTORY && settings.sharing.playerNames) shared += SharingCategory.PLAYER_NAMES
                        }
                        results += toolbox.execute(call, session.ledger, minimizer)
                    }
                }
                c.invalidToolCalls.forEach {
                    results += ToolResult(it.id, it.name, buildJsonObject { put("INVALID_JSON", it.rawArguments) }.toString(), true)
                }
                session.append(ChatItem.ToolResults(results))
            }
        } catch (e: LlmException) {
            session.closeDanglingToolCalls("not run: ${e.error.kind}")
            emit(CoachEvent.Failed(e.error, LlmErrorText.chat(e.error, lang), actionsFor(e.error), answer.toString()))
            return@flow
        } catch (e: CancellationException) {
            session.closeDanglingToolCalls("cancelled by the user")
            throw e
        }
        val practice = sharedProfile?.progress?.next.takeIf { IntentDetector.detect(question) == Intent.STUDY }
        emit(CoachEvent.Done(CoachReply(answer.toString().trim(), CoachMode.AI, guard.lines.toList(), guard.issues.toList(),
            actions = listOfNotNull(practice),
            toolsUsed = tools, usage = usage, steps = steps, stoppedEarly = stoppedEarly, shared = shared,
            namesHidden = !settings.sharing.playerNames)))
    }

    private fun attachmentNote(a: CoachAttachment?, pos: Position?, minimizer: Minimizer): String {
        if (a == null) return ""
        val parts = buildList {
            a.label?.let { add(minimizer.text(it)) }
            pos?.let { position ->
                add("position FEN ${position.fen}")
                a.moveUci?.takeIf { position.isLegal(it) }?.let { add("explain this move ${position.uciToSan(it)} ($it)") }
                io.miro.shah.core.analysis.VerifiedLine.of(position, a.line.take(12))?.let { add("attached variation ${it.text}") }
            }
            // A game reference only helps when the model may open the game (M20 game history).
            a.gameId?.takeIf { settings.sharing.gameHistory }?.let { add("game id ${minimizer.gameId(it)}") }
            a.ply?.let { add("ply $it") }
            a.studentSide?.let { add(CoachPrompts.perspectiveNote(it)) }
        }
        return if (parts.isEmpty()) "" else "\n\n[Attached: ${parts.joinToString("; ")}]"
    }

    private fun actionsFor(e: LlmError): List<CoachAction> = when (e) {
        is LlmError.InvalidKey, is LlmError.ModelNotFound -> listOf(CoachAction.SetUpKey)
        is LlmError.LimitReached -> listOf(CoachAction.UseBasic, CoachAction.SetUpKey)
        is LlmError.ConsentNeeded -> listOf(CoachAction.SetUpKey, CoachAction.UseBasic)
        is LlmError.NoNetwork -> listOf(CoachAction.Retry, CoachAction.UseBasic)
        is LlmError.ContextTooLong -> listOf(CoachAction.NewChat)
        is LlmError.Quota, is LlmError.RateLimited, is LlmError.Server, is LlmError.Timeout -> listOf(CoachAction.Retry)
        else -> listOf(CoachAction.Retry)
    }
}
