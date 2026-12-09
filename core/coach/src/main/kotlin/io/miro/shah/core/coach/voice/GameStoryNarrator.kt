package io.miro.shah.core.coach.voice

import io.miro.shah.core.analysis.EngineFact
import io.miro.shah.core.analysis.GameAnalysis
import io.miro.shah.core.analysis.KeyMoment
import io.miro.shah.core.analysis.MomentKind
import io.miro.shah.core.analysis.MoveAnalysis
import io.miro.shah.core.analysis.MoveClass
import io.miro.shah.core.analysis.Phase
import io.miro.shah.core.analysis.Theme
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.chess.Squares
import io.miro.shah.core.coach.coachmode.MoveContext
import io.miro.shah.core.coach.coachmode.MoveExplainer
import io.miro.shah.core.coach.coachmode.Perspective
import io.miro.shah.core.coach.coachmode.RowKind
import io.miro.shah.core.coach.config.Dialect
import io.miro.shah.core.coach.ports.GameOutcome
import io.miro.shah.core.coach.ports.GameRef
import io.miro.shah.core.coach.ports.StoredGame
import io.miro.shah.core.coach.template.TemplateCoach
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt

@Serializable
enum class StoryBeatKind {
    INTRO,
    OPENING,
    TURNING_POINT,
    HIGHLIGHT,
    TAKEAWAY,
}

/**
 * One ply-anchored beat of a Review game story. `:app` steps the Review board to [ply], highlights
 * [focusSquares], shows [headline] + [displayText], and speaks [speechText] through TTS.
 */
@Serializable
data class StoryBeat(
    val id: String,
    val kind: StoryBeatKind,
    val ply: Int,
    val headline: String,
    val displayText: String,
    val speechText: String,
    val focusSquares: List<String> = emptyList(),
)

/** Complete "Tell it to me" narrated story for one game in Review. */
@Serializable
data class GameStory(
    val gameId: String,
    val language: SpeechLanguage,
    val title: String,
    val beats: List<StoryBeat>,
    val estimatedSeconds: Int,
)

/**
 * Builds a ply-anchored, coach-paced "Tell it to me" Review story from a stored game and optional analysis.
 *
 * Design guarantees:
 * - Pure Kotlin/JVM, 100% offline, deterministic, no API key required.
 * - R14: clear Modern Standard Arabic (MSA) or English.
 * - R16: always resolves perspective via [Perspective.you] ("you"/"أنت" for Ali, "your opponent"/"خصمك" for the other side).
 * - R18: picks the 3–5 most instructive beats with concrete causes, better ideas, and a habit takeaway (~45–90s).
 * - R20: explains inline, never redirects to chat.
 * - R22: zero Lichess population move-frequency data.
 * - R8: zero daily caps or chore streaks.
 */
class GameStoryNarrator {

    fun narrate(
        stored: StoredGame,
        language: SpeechLanguage,
        speechRate: Float = VoicePlaybackSettings.DEFAULT_SPEECH_RATE,
    ): GameStory = narrate(stored.ref, stored.game, stored.analysis, language, speechRate)

    fun narrate(
        ref: GameRef,
        game: Game,
        analysis: GameAnalysis?,
        language: SpeechLanguage,
        speechRate: Float = VoicePlaybackSettings.DEFAULT_SPEECH_RATE,
    ): GameStory {
        val ar = language == SpeechLanguage.AR
        val you = Perspective.you(ref.userSide)
        val outcome = resolveOutcome(ref, game, you)
        val opponentName = resolveOpponentName(ref, you)
        val openingName = resolveOpeningName(ref, game)
        val maxPly = game.plyCount
        val coach = TemplateCoach(language.toCoachLanguage(), Dialect.STANDARD)
        val explainer = MoveExplainer(coach)

        val title = buildTitle(opponentName, you, ar)
        val beats = ArrayList<StoryBeat>()

        // 1. Intro beat (always ply 0).
        beats += buildIntroBeat(
            you = you,
            opponentName = opponentName,
            outcome = outcome,
            game = game,
            analysis = analysis,
            language = language,
        )

        // 2. Select middle instructive moments (turning points + highlights) if analysis is present.
        val selectedMoments = if (analysis != null && maxPly > 0) {
            selectMoments(analysis, you, maxPly)
        } else {
            emptyList()
        }

        // 3. Opening beat (when the game has moves). Keep board progression monotonic (<= first moment ply).
        if (maxPly > 0) {
            val rawOpeningPly = computeOpeningPly(game, analysis, maxPly)
            val firstMomentPly = selectedMoments.firstOrNull()?.move?.ply
            val openingPly = when {
                firstMomentPly == null -> rawOpeningPly
                firstMomentPly <= 2 -> null // decisive error happened immediately; go straight to the moment
                rawOpeningPly >= firstMomentPly -> (firstMomentPly - 1).coerceAtLeast(1)
                else -> rawOpeningPly
            }
            if (openingPly != null) {
                beats += buildOpeningBeat(
                    openingPly = openingPly.coerceIn(1, maxPly),
                    openingName = openingName,
                    game = game,
                    analysis = analysis,
                    you = you,
                    language = language,
                )
            }
        }

        // 4. Turning point / highlight beats.
        if (analysis != null) {
            for ((index, candidate) in selectedMoments.withIndex()) {
                beats += buildMomentBeat(
                    index = index + 1,
                    candidate = candidate,
                    you = you,
                    openingName = openingName,
                    maxPly = maxPly,
                    explainer = explainer,
                    language = language,
                )
            }
        } else if (maxPly > 0 && game.finalPosition.isCheckmate) {
            beats += buildUnanalysedMateBeat(game, you, language)
        }

        // 5. Concrete habit takeaway (always anchored at final ply).
        beats += buildTakeawayBeat(
            game = game,
            analysis = analysis,
            you = you,
            outcome = outcome,
            language = language,
        )

        val spokenTotal = beats.sumOf { beat ->
            VoicePlaybackPolicy.estimateDurationSeconds(beat.speechText, language, speechRate)
        }
        val pauses = (beats.size - 1).coerceAtLeast(0)
        return GameStory(
            gameId = ref.id,
            language = language,
            title = title,
            beats = beats,
            estimatedSeconds = (spokenTotal + pauses).coerceAtLeast(1),
        )
    }

    // ------------------------------------------------------------------ beat builders

    private fun buildTitle(opponentName: String?, you: Side, ar: Boolean): String = if (ar) {
        if (opponentName != null) "قصة مباراتك ضد $opponentName"
        else "قصة مباراتك ${sideWithBaAr(you)}"
    } else {
        if (opponentName != null) "Your game against $opponentName"
        else "Your game as ${sideEn(you)}"
    }

    private fun buildIntroBeat(
        you: Side,
        opponentName: String?,
        outcome: GameOutcome?,
        game: Game,
        analysis: GameAnalysis?,
        language: SpeechLanguage,
    ): StoryBeat {
        val ar = language == SpeechLanguage.AR
        val totalMoves = (game.plyCount + 1) / 2
        val headline = if (ar) "نظرة سريعة على المباراة" else "Game overview"

        val parts = ArrayList<String>()
        if (ar) {
            val against = opponentName?.let { " ضد $it" }.orEmpty()
            val outcomeSentence = when (outcome) {
                GameOutcome.WIN -> "لعبت ${sideWithBaAr(you)}$against وفزت بالمباراة بعد ${movesAr(totalMoves)}."
                GameOutcome.LOSS -> "لعبت ${sideWithBaAr(you)}$against وخسرت المباراة بعد ${movesAr(totalMoves)}."
                GameOutcome.DRAW -> "لعبت ${sideWithBaAr(you)}$against وانتهت المباراة بالتعادل بعد ${movesAr(totalMoves)}."
                null -> if (totalMoves > 0) "لعبت ${sideWithBaAr(you)}$against في مباراة من ${movesAr(totalMoves)}."
                else "هذه مباراتك ${sideWithBaAr(you)}$against."
            }
            parts += outcomeSentence
            if (analysis != null) {
                analysis.accuracy[you]?.roundToInt()?.let { acc ->
                    parts += "بلغت دقتك في هذه المباراة $acc في المئة."
                }
                val yourErrors = analysis.moves.count {
                    it.side == you && it.moveClass in setOf(MoveClass.BLUNDER, MoveClass.MISS, MoveClass.MISTAKE)
                }
                val yourBrilliants = analysis.moves.count {
                    it.side == you && it.moveClass in setOf(MoveClass.BRILLIANT, MoveClass.GREAT)
                }
                parts += when {
                    yourErrors == 0 && yourBrilliants > 0 ->
                        "لعبت بهدوء ومن دون أخطاء كبيرة، وكانت لك لحظة قوية سنقف عندها معاً."
                    yourErrors == 0 ->
                        "حافظت على تماسكك من دون أخطاء كبيرة، فلنمر على أهم محطات المباراة."
                    yourErrors == 1 ->
                        "كانت هناك لحظة حاسمة واحدة غيّرت مسار المباراة؛ لنراجعها خطوة بخطوة."
                    else ->
                        "مرت المباراة بمحطات حاسمة سنقف عند أهمها معاً لنرى ما حدث وما البديل الأفضل."
                }
            } else {
                parts += "لم يُجرَ تحليل المحرك لهذه المباراة بعد، لذلك سنمر على مجرى الافتتاح والنتيجة فقط من دون تقييمات غير مؤكدة."
            }
        } else {
            val against = opponentName?.let { " against $it" }.orEmpty()
            val outcomeSentence = when (outcome) {
                GameOutcome.WIN -> "You played as ${sideEn(you)}$against and won in ${movesEn(totalMoves)}."
                GameOutcome.LOSS -> "You played as ${sideEn(you)}$against and lost in ${movesEn(totalMoves)}."
                GameOutcome.DRAW -> "You played as ${sideEn(you)}$against and drew in ${movesEn(totalMoves)}."
                null -> if (totalMoves > 0) "You played as ${sideEn(you)}$against in a ${movesEn(totalMoves)} game."
                else "Here is your game as ${sideEn(you)}$against."
            }
            parts += outcomeSentence
            if (analysis != null) {
                analysis.accuracy[you]?.roundToInt()?.let { acc ->
                    parts += "Your accuracy was $acc%."
                }
                val yourErrors = analysis.moves.count {
                    it.side == you && it.moveClass in setOf(MoveClass.BLUNDER, MoveClass.MISS, MoveClass.MISTAKE)
                }
                val yourBrilliants = analysis.moves.count {
                    it.side == you && it.moveClass in setOf(MoveClass.BRILLIANT, MoveClass.GREAT)
                }
                parts += when {
                    yourErrors == 0 && yourBrilliants > 0 ->
                        "You stayed clean with no major mistakes and found a standout move worth revisiting."
                    yourErrors == 0 ->
                        "You kept the game solid without big mistakes; let's walk through the key moments."
                    yourErrors == 1 ->
                        "One decisive turning point shaped this game; let's walk through what happened and what worked better."
                    else ->
                        "A few clear turning points decided this game; let's step through the most instructive moments together."
                }
            } else {
                parts += "Engine analysis has not been run on this game yet, so this walkthrough covers the opening and result without inventing engine claims."
            }
        }

        val display = parts.joinToString(" ")
        return StoryBeat(
            id = "intro",
            kind = StoryBeatKind.INTRO,
            ply = 0,
            headline = headline,
            displayText = display,
            speechText = ChessSpeechFormatter.formatForSpeech(display, language),
            focusSquares = emptyList(),
        )
    }

    private fun buildOpeningBeat(
        openingPly: Int,
        openingName: String?,
        game: Game,
        analysis: GameAnalysis?,
        you: Side,
        language: SpeechLanguage,
    ): StoryBeat {
        val ar = language == SpeechLanguage.AR
        val headline = if (ar) {
            if (openingName != null) "الافتتاح — $openingName" else "مرحلة الافتتاح"
        } else {
            if (openingName != null) "The opening — $openingName" else "The opening"
        }

        val parts = ArrayList<String>()
        val openingMoveNum = (openingPly + 1) / 2
        if (ar) {
            if (openingName != null) {
                parts += "دخلت المباراة في افتتاح $openingName حتى النقلة $openingMoveNum."
            } else {
                parts += "انتهت مرحلة الافتتاح هنا عند النقلة $openingMoveNum."
            }
            if (analysis != null) {
                val openingAcc = analysis.phaseAccuracy[you]?.get(Phase.OPENING)?.roundToInt()
                if (openingAcc != null) {
                    parts += "كانت دقتك في الافتتاح $openingAcc في المئة."
                }
                val earlyUserErrors = analysis.moves.filter {
                    it.ply <= openingPly && it.side == you &&
                        it.moveClass in setOf(MoveClass.BLUNDER, MoveClass.MISS, MoveClass.MISTAKE)
                }
                val earlyOppErrors = analysis.moves.filter {
                    it.ply <= openingPly && it.side != you &&
                        it.moveClass in setOf(MoveClass.BLUNDER, MoveClass.MISS, MoveClass.MISTAKE)
                }
                val winForYou = analysis.winGraph.getOrNull(openingPly)?.let { w ->
                    if (you == Side.WHITE) w else 100.0 - w
                }
                parts += when {
                    earlyUserErrors.isNotEmpty() ->
                        "واجهت صعوبة مبكرة في الافتتاح بعد خطأ كلّفك المبادرة، وهو ما سنركز عليه."
                    winForYou != null && winForYou >= 60.0 ->
                        if (earlyOppErrors.isNotEmpty()) "استفدت من تسرّع خصمك وخرجت من الافتتاح بأفضلية واضحة لك."
                        else "خرجت من الافتتاح بوضع مريح وأفضلية واضحة لك."
                    winForYou != null && winForYou <= 40.0 ->
                        "خرجت من الافتتاح تحت ضغط، فكان خصمك أكثر نشاطاً في هذه المرحلة."
                    else ->
                        "خرجت من الافتتاح بموقف متوازن تقريباً، وبقيت المعركة الحقيقية لوسط المباراة."
                }
            } else {
                val openingSlice = game.moves.take(openingPly)
                val youCastled = openingSlice.withIndex().any { (idx, gm) ->
                    val mover = if (idx % 2 == 0) Side.WHITE else Side.BLACK
                    mover == you && gm.san.startsWith("O-O")
                }
                val oppCastled = openingSlice.withIndex().any { (idx, gm) ->
                    val mover = if (idx % 2 == 0) Side.WHITE else Side.BLACK
                    mover != you && gm.san.startsWith("O-O")
                }
                parts += when {
                    youCastled && oppCastled -> "قام كل منك ومن خصمك بالتبييت لحماية الملك خلال الافتتاح."
                    youCastled -> "قمت بالتبييت مبكراً لحماية ملكك بينما بقي ملك خصمك في الوسط."
                    oppCastled -> "قام خصمك بالتبييت في الافتتاح بينما بقي ملكك من دون تبييت حتى هذه النقلة."
                    else -> "انطلقت القطع نحو وسط الرقعة تمهيداً لمعركة وسط المباراة."
                }
            }
        } else {
            if (openingName != null) {
                parts += "The game went into the $openingName through move $openingMoveNum."
            } else {
                parts += "The opening phase wrapped up around move $openingMoveNum."
            }
            if (analysis != null) {
                val openingAcc = analysis.phaseAccuracy[you]?.get(Phase.OPENING)?.roundToInt()
                if (openingAcc != null) {
                    parts += "Your opening accuracy was $openingAcc%."
                }
                val earlyUserErrors = analysis.moves.filter {
                    it.ply <= openingPly && it.side == you &&
                        it.moveClass in setOf(MoveClass.BLUNDER, MoveClass.MISS, MoveClass.MISTAKE)
                }
                val earlyOppErrors = analysis.moves.filter {
                    it.ply <= openingPly && it.side != you &&
                        it.moveClass in setOf(MoveClass.BLUNDER, MoveClass.MISS, MoveClass.MISTAKE)
                }
                val winForYou = analysis.winGraph.getOrNull(openingPly)?.let { w ->
                    if (you == Side.WHITE) w else 100.0 - w
                }
                parts += when {
                    earlyUserErrors.isNotEmpty() ->
                        "An early slip put you on the back foot right out of the opening."
                    winForYou != null && winForYou >= 60.0 ->
                        if (earlyOppErrors.isNotEmpty()) "You capitalized on an early slip by your opponent and came out clearly ahead."
                        else "You came out of the opening with a clear advantage."
                    winForYou != null && winForYou <= 40.0 ->
                        "You left the opening under some pressure while your opponent held the initiative."
                    else ->
                        "You reached the middlegame in a roughly balanced position, with everything still to play for."
                }
            } else {
                val openingSlice = game.moves.take(openingPly)
                val youCastled = openingSlice.withIndex().any { (idx, gm) ->
                    val mover = if (idx % 2 == 0) Side.WHITE else Side.BLACK
                    mover == you && gm.san.startsWith("O-O")
                }
                val oppCastled = openingSlice.withIndex().any { (idx, gm) ->
                    val mover = if (idx % 2 == 0) Side.WHITE else Side.BLACK
                    mover != you && gm.san.startsWith("O-O")
                }
                parts += when {
                    youCastled && oppCastled -> "Both you and your opponent castled in the opening to secure king safety."
                    youCastled -> "You castled early to keep your king safe while your opponent's king stayed in the center."
                    oppCastled -> "Your opponent castled during the opening while your king had not yet castled."
                    else -> "Both sides developed pieces into the center heading into the middlegame."
                }
            }
        }

        val lastMoveSquare = game.moves.getOrNull(openingPly - 1)?.move?.to?.let { Squares.name(it) }
        val display = parts.joinToString(" ")
        return StoryBeat(
            id = "opening",
            kind = StoryBeatKind.OPENING,
            ply = openingPly,
            headline = headline,
            displayText = display,
            speechText = ChessSpeechFormatter.formatForSpeech(display, language),
            focusSquares = listOfNotNull(lastMoveSquare),
        )
    }

    private fun buildMomentBeat(
        index: Int,
        candidate: MomentCandidate,
        you: Side,
        openingName: String?,
        maxPly: Int,
        explainer: MoveExplainer,
        language: SpeechLanguage,
    ): StoryBeat {
        val ar = language == SpeechLanguage.AR
        val m = candidate.move
        val ply = m.ply.coerceIn(1, maxPly)
        val mine = m.side == you
        val ctx = MoveContext.of(m, you, openingName)
        val explanation = explainer.explain(ctx)
        val moveNum = (ply + 1) / 2
        val numberedSan = Notation.numbered(Position.fromFen(m.fenBefore), listOf(m.san))

        val headline = buildMomentHeadline(moveNum, m, mine, candidate.beatKind, ar)

        // R18 depth: concrete verdict + why + better idea + opponent reply / thinking habit.
        val sentences = ArrayList<String>()
        fun addUnique(raw: String) {
            val cleaned = cleanDisplaySentence(raw)
            if (cleaned.isNotEmpty() && sentences.none { it == cleaned || it.endsWith(cleaned) || cleaned.endsWith(it) }) {
                sentences += cleaned
            }
        }

        addUnique(explanation.short.text)
        explanation.rows.firstOrNull { it.kind == RowKind.WHY }?.sentences?.take(2)?.forEach { addUnique(it.text) }
        if (m.moveClass?.isError == true) {
            explanation.rows.firstOrNull { it.kind == RowKind.BETTER }?.sentences?.take(2)?.forEach { addUnique(it.text) }
            if (sentences.size < 4) {
                explanation.rows.firstOrNull { it.kind == RowKind.OPPONENT }?.sentences?.firstOrNull()?.let { addUnique(it.text) }
            }
            explanation.rows.firstOrNull { it.kind == RowKind.THINK }?.sentences?.firstOrNull()?.let { addUnique(it.text) }
        } else {
            explanation.rows.firstOrNull { it.kind == RowKind.PLAN }?.sentences?.firstOrNull()?.let { addUnique(it.text) }
            if (sentences.size < 3) {
                explanation.rows.firstOrNull { it.kind == RowKind.OPPONENT }?.sentences?.firstOrNull()?.let { addUnique(it.text) }
            }
        }

        // Guarantee non-empty concrete explanation even for minimal MoveAnalysis fixtures.
        if (sentences.isEmpty()) {
            addUnique(
                if (ar) {
                    if (mine) "لعبت $numberedSan في لحظة مهمة من المباراة."
                    else "لعب خصمك $numberedSan في لحظة مهمة من المباراة."
                } else {
                    if (mine) "You played $numberedSan at a critical point in the game."
                    else "Your opponent played $numberedSan at a critical point in the game."
                },
            )
        }

        val displayBody = sentences.joinToString(" ")
        val displayLead = if (ar) {
            if (mine) "في النقلة $moveNum لعبت ${m.san}."
            else "في النقلة $moveNum لعب خصمك ${m.san}."
        } else {
            if (mine) "On move $moveNum, you played ${m.san}."
            else "On move $moveNum, your opponent played ${m.san}."
        }
        val speechLead = if (ar) {
            if (mine) "لعبت $numberedSan."
            else "لعب خصمك $numberedSan."
        } else {
            if (mine) "You played $numberedSan."
            else "Your opponent played $numberedSan."
        }

        val displayText = "$displayLead $displayBody"
        val speechSource = "$speechLead $displayBody"
        val moveObj = Move.parse(m.uci)
        val squares = explanation.keySquares
            .filter { Squares.parse(it) != null }
            .ifEmpty {
                listOfNotNull(
                    moveObj?.from?.let { Squares.name(it) },
                    moveObj?.to?.let { Squares.name(it) },
                )
            }
            .distinct()

        return StoryBeat(
            id = "moment-$index-ply-$ply",
            kind = candidate.beatKind,
            ply = ply,
            headline = headline,
            displayText = displayText,
            speechText = ChessSpeechFormatter.formatForSpeech(speechSource, language),
            focusSquares = squares,
        )
    }

    private fun buildMomentHeadline(
        moveNum: Int,
        m: MoveAnalysis,
        mine: Boolean,
        kind: StoryBeatKind,
        ar: Boolean,
    ): String = if (ar) {
        val label = when (m.moveClass) {
            MoveClass.BRILLIANT -> if (mine) "نقلة رائعة منك" else "نقلة رائعة من خصمك"
            MoveClass.GREAT -> if (mine) "نقلة قوية منك" else "نقلة قوية من خصمك"
            MoveClass.BLUNDER -> if (mine) "خطأ فادح منك" else "خطأ فادح من خصمك"
            MoveClass.MISS -> if (mine) "فرصة ضائعة منك" else "فرصة ضائعة من خصمك"
            MoveClass.MISTAKE -> if (mine) "خطأ منك" else "خطأ من خصمك"
            MoveClass.INACCURACY -> if (mine) "عدم دقة منك" else "عدم دقة من خصمك"
            else -> if (kind == StoryBeatKind.HIGHLIGHT) {
                if (mine) "أقوى نقلة لك" else "نقلة قوية من خصمك"
            } else {
                "نقطة تحوّل"
            }
        }
        "النقلة $moveNum — $label (${m.san})"
    } else {
        val label = when (m.moveClass) {
            MoveClass.BRILLIANT -> if (mine) "Your brilliant move" else "Your opponent's brilliant move"
            MoveClass.GREAT -> if (mine) "Your great move" else "Your opponent's great move"
            MoveClass.BLUNDER -> if (mine) "Your blunder" else "Your opponent's blunder"
            MoveClass.MISS -> if (mine) "Your missed chance" else "Your opponent's missed chance"
            MoveClass.MISTAKE -> if (mine) "Your mistake" else "Your opponent's mistake"
            MoveClass.INACCURACY -> if (mine) "Your inaccuracy" else "Your opponent's inaccuracy"
            else -> if (kind == StoryBeatKind.HIGHLIGHT) {
                if (mine) "Your standout move" else "A sharp move by your opponent"
            } else {
                "Turning point"
            }
        }
        "Move $moveNum — $label (${m.san})"
    }

    private fun buildUnanalysedMateBeat(
        game: Game,
        you: Side,
        language: SpeechLanguage,
    ): StoryBeat {
        val ar = language == SpeechLanguage.AR
        val lastPly = game.plyCount
        val lastMove = game.moves.last()
        val mover = if ((lastPly - 1) % 2 == 0) Side.WHITE else Side.BLACK
        val youWon = mover == you
        val posBefore = game.positions()[lastPly - 1]
        val numbered = Notation.numbered(posBefore, listOf(lastMove.san))
        val headline = if (ar) {
            if (youWon) "نهاية حاسمة بكش مات لك" else "نهاية المباراة بكش مات"
        } else {
            if (youWon) "Checkmate finish for you" else "Checkmate finish"
        }
        val display = if (ar) {
            if (youWon) "حسمت المباراة بنقلة $numbered بكش مات لملك خصمك."
            else "أنهى خصمك المباراة بنقلة $numbered بكش مات لملكك."
        } else {
            if (youWon) "You finished the game with $numbered, delivering checkmate to your opponent's king."
            else "Your opponent finished the game with $numbered, delivering checkmate to your king."
        }
        val toSq = Squares.name(lastMove.move.to)
        return StoryBeat(
            id = "finish-mate",
            kind = StoryBeatKind.HIGHLIGHT,
            ply = lastPly,
            headline = headline,
            displayText = display,
            speechText = ChessSpeechFormatter.formatForSpeech(display, language),
            focusSquares = listOf(toSq),
        )
    }

    private fun buildTakeawayBeat(
        game: Game,
        analysis: GameAnalysis?,
        you: Side,
        outcome: GameOutcome?,
        language: SpeechLanguage,
    ): StoryBeat {
        val ar = language == SpeechLanguage.AR
        val headline = if (ar) "الدرس الأهم للمباراة القادمة" else "Takeaway for your next game"
        val display = if (analysis == null) {
            if (ar) {
                val res = when (outcome) {
                    GameOutcome.WIN -> "أحسنت على الفوز."
                    GameOutcome.LOSS -> "كل خسارة تحمل درساً عملياً مفيداً."
                    GameOutcome.DRAW -> "تعادل متوازن يمنحك مادة جيدة للمراجعة."
                    null -> "المباراة جاهزة للمراجعة."
                }
                "$res شغّل تحليل المباراة داخل شاشة المراجعة حتى نحدد معاً نقاط التحوّل والبدائل الأفضل وعادة التفكير الأنسب لمباراتك القادمة."
            } else {
                val res = when (outcome) {
                    GameOutcome.WIN -> "Well done on the win."
                    GameOutcome.LOSS -> "Every tough game leaves a concrete lesson."
                    GameOutcome.DRAW -> "A balanced draw still holds useful ideas."
                    null -> "This game is ready for deeper review."
                }
                "$res Run analysis in Review to unlock move-by-move turning points, better alternatives, and a concrete thinking habit for your next game."
            }
        } else {
            buildAnalysedTakeaway(analysis, you, outcome, ar)
        }

        val focus = if (game.plyCount > 0 && game.finalPosition.isCheckmate) {
            listOf(Squares.name(game.moves.last().move.to))
        } else {
            emptyList()
        }

        return StoryBeat(
            id = "takeaway",
            kind = StoryBeatKind.TAKEAWAY,
            ply = game.plyCount,
            headline = headline,
            displayText = display,
            speechText = ChessSpeechFormatter.formatForSpeech(display, language),
            focusSquares = focus,
        )
    }

    private fun buildAnalysedTakeaway(
        analysis: GameAnalysis,
        you: Side,
        outcome: GameOutcome?,
        ar: Boolean,
    ): String {
        val yourErrorMoves = analysis.moves.filter { it.side == you && it.moveClass?.isError == true }
        val majorErrors = yourErrorMoves.filter {
            it.moveClass in setOf(MoveClass.BLUNDER, MoveClass.MISS, MoveClass.MISTAKE)
        }
        val topTheme = majorErrors
            .flatMap { it.themes }
            .ifEmpty { yourErrorMoves.flatMap { it.themes } }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key

        if (majorErrors.isEmpty()) {
            return if (ar) {
                when (outcome) {
                    GameOutcome.WIN ->
                        "لعبت مباراة منضبطة من دون أخطاء كبيرة. حافظ على عادة فحص القطع غير المحمية والتهديدات قبل كل نقلة في مبارياتك القادمة."
                    GameOutcome.DRAW ->
                        "تعادل متماسك ومن دون هفوات كبيرة. في مباراتك القادمة، ابحث عن طريقة لرفع ضغطك في وسط المباراة عندما يتيح خصمك فرصة صغيرة."
                    else ->
                        "حافظت على مستوى مستقر من دون أخطاء فادحة. واصل تثبيت عادة مراجعة الكشّات والأخذ والتهديدات قبل تنفيذ نقلتك."
                }
            } else {
                when (outcome) {
                    GameOutcome.WIN ->
                        "You played a disciplined game with no major mistakes. Keep up your habit of checking undefended pieces and opponent threats before every move."
                    GameOutcome.DRAW ->
                        "A steady, well-controlled draw without big slips. Next game, look for concrete ways to turn small positional edges into active pressure."
                    else ->
                        "You kept your play solid without big blunders. Carry that same checks-captures-threats scan into your next game."
                }
            }
        }

        val habit = themeHabit(topTheme, ar)
        val countNote = if (ar) {
            when (majorErrors.size) {
                1 -> "خطأ واحد حاسم كان الفارق الأكبر في هذه المباراة."
                2 -> "خطآن حاسمان شكّلا الفارق الأكبر في هذه المباراة."
                else -> "تكرار الأخطاء الحاسمة في وسط المعركة كلّفك نقاطاً ثمينة."
            }
        } else {
            when (majorErrors.size) {
                1 -> "One key slip made the biggest difference in this game."
                2 -> "Two key slips made the biggest difference in this game."
                else -> "A few costly tactical slips decided the result."
            }
        }
        return "$countNote $habit"
    }

    private fun themeHabit(theme: Theme?, ar: Boolean): String = if (ar) {
        when (theme) {
            Theme.HANGING_PIECE ->
                "عادتك للمباراة القادمة: قبل لمس أي قطعة، تأكد أن المربع الذي تذهب إليه محمي، وأنك لم تترك قطعة أخرى لك بلا حماية."
            Theme.MISSED_THREAT, Theme.ALLOWED_MATE ->
                "عادتك للمباراة القادمة: بعد كل نقلة من خصمك، اسأل نفسك أولاً: ماذا يهدد خصمك الآن؟ ثم خطّط لردّك."
            Theme.FORK, Theme.PIN, Theme.SKEWER, Theme.DISCOVERED_ATTACK, Theme.ALLOWED_TACTIC ->
                "عادتك للمباراة القادمة: قبل أن تلعب، افحص كشّات خصمك وفرص الأخذ والهجوم المزدوج على قطعك غير المحمية."
            Theme.BACK_RANK ->
                "عادتك للمباراة القادمة: انتبه لسلامة الصف الأخير لملكك واصنع له متنفساً في الوقت المناسب قبل فتح الأعمدة."
            Theme.MISSED_FREE_PIECE, Theme.MISSED_TACTIC, Theme.MISSED_MATE ->
                "عادتك للمباراة القادمة: عندما ينقل خصمك قطعة، افحص فوراً الكشّات والأخذ والقطع التي تركها خصمك من دون حماية."
            Theme.TRAPPED_PIECE ->
                "عادتك للمباراة القادمة: قبل التوغل بقطعة في معسكر خصمك، تأكد أن لها مربع رجوع آمناً."
            Theme.TIME_PRESSURE ->
                "عادتك للمباراة القادمة: وفّر ثوانٍ إضافية للحظات الحاسمة حتى تقوم بفحص سريع للتهديدات قبل النقل."
            else ->
                "عادتك للمباراة القادمة: توقف ثانيتين قبل كل نقلة وافحص الكشّات والأخذ وتهديد خصمك المباشر."
        }
    } else {
        when (theme) {
            Theme.HANGING_PIECE ->
                "Habit for your next game: before moving, check that your destination square is safe and that you are not leaving another piece undefended."
            Theme.MISSED_THREAT, Theme.ALLOWED_MATE ->
                "Habit for your next game: after every move by your opponent, ask first what they are threatening right now before playing your own plan."
            Theme.FORK, Theme.PIN, Theme.SKEWER, Theme.DISCOVERED_ATTACK, Theme.ALLOWED_TACTIC ->
                "Habit for your next game: scan your opponent's checks, captures, and double attacks on loose pieces before committing to your move."
            Theme.BACK_RANK ->
                "Habit for your next game: keep an eye on your king's back rank and create breathing room before files open up."
            Theme.MISSED_FREE_PIECE, Theme.MISSED_TACTIC, Theme.MISSED_MATE ->
                "Habit for your next game: each time your opponent moves, quickly scan checks, captures, and any piece they left undefended."
            Theme.TRAPPED_PIECE ->
                "Habit for your next game: before sending a piece deep into your opponent's camp, verify it still has a safe retreat square."
            Theme.TIME_PRESSURE ->
                "Habit for your next game: keep a small time buffer for sharp positions so you never have to skip a quick blunder check."
            else ->
                "Habit for your next game: take two seconds before each move to check forcing checks, captures, and your opponent's immediate threat."
        }
    }

    // ------------------------------------------------------------------ moment selection

    private data class MomentCandidate(
        val move: MoveAnalysis,
        val beatKind: StoryBeatKind,
        val score: Double,
    )

    private fun selectMoments(analysis: GameAnalysis, you: Side, maxPly: Int): List<MomentCandidate> {
        val moveByPly = analysis.moves.filter { it.ply in 1..maxPly }.associateBy { it.ply }
        if (moveByPly.isEmpty()) return emptyList()

        val keyByPly = analysis.keyMoments.associateBy { it.ply }
        val pool = ArrayList<MomentCandidate>()

        for (m in moveByPly.values) {
            val km: KeyMoment? = keyByPly[m.ply]
            val mine = m.side == you
            val explained = m.facts.any { it !is EngineFact }
            val before = analysis.winGraph.getOrNull(m.ply - 1)
            val after = analysis.winGraph.getOrNull(m.ply)
            val swing = if (before != null && after != null) abs(after - before) else 0.0
            val loss = m.loss ?: 0.0

            val candidate: MomentCandidate? = when {
                mine && m.moveClass == MoveClass.BRILLIANT ->
                    MomentCandidate(m, StoryBeatKind.HIGHLIGHT, 95.0 + (if (explained) 15.0 else 0.0))

                mine && m.moveClass == MoveClass.GREAT ->
                    MomentCandidate(m, StoryBeatKind.HIGHLIGHT, 82.0 + (if (explained) 12.0 else 0.0))

                mine && m.moveClass == MoveClass.BLUNDER ->
                    MomentCandidate(m, StoryBeatKind.TURNING_POINT, 90.0 + loss + (if (explained) 15.0 else 0.0))

                mine && m.moveClass == MoveClass.MISS ->
                    MomentCandidate(m, StoryBeatKind.TURNING_POINT, 85.0 + loss + (if (explained) 15.0 else 0.0))

                mine && m.moveClass == MoveClass.MISTAKE ->
                    MomentCandidate(m, StoryBeatKind.TURNING_POINT, 65.0 + loss + (if (explained) 12.0 else 0.0))

                !mine && m.moveClass in setOf(MoveClass.BLUNDER, MoveClass.MISS) && (loss >= 18.0 || swing >= 18.0) ->
                    MomentCandidate(m, StoryBeatKind.TURNING_POINT, 60.0 + loss * 0.6 + (if (explained) 10.0 else 0.0))

                km != null -> {
                    val kind = if (km.kind == MomentKind.BRILLIANT) StoryBeatKind.HIGHLIGHT else StoryBeatKind.TURNING_POINT
                    val sideBoost = if (mine) 20.0 else 0.0
                    MomentCandidate(m, kind, 45.0 + km.priority + sideBoost)
                }

                mine && m.moveClass == MoveClass.INACCURACY && (loss >= 7.0 || swing >= 12.0) ->
                    MomentCandidate(m, StoryBeatKind.TURNING_POINT, 35.0 + loss + (if (explained) 8.0 else 0.0))

                else -> null
            }
            if (candidate != null) pool += candidate
        }

        // Select up to 3–4 instructive, well-spaced moments (preferring at least 1 highlight if available).
        val chosen = ArrayList<MomentCandidate>()
        val sorted = pool.sortedByDescending { it.score }

        val topHighlight = sorted.firstOrNull { it.beatKind == StoryBeatKind.HIGHLIGHT && it.move.side == you }
        val maxMoments = if (topHighlight != null && sorted.any { it.beatKind == StoryBeatKind.TURNING_POINT }) 4 else 3

        for (c in sorted) {
            if (chosen.size >= maxMoments) break
            if (chosen.any { it.move.ply == c.move.ply }) continue
            if (chosen.any { it.move.side == c.move.side && it.beatKind == c.beatKind && abs(it.move.ply - c.move.ply) <= 2 }) continue
            chosen += c
        }

        // Ensure Ali's standout highlight isn't crowded out when there were many blunders.
        if (topHighlight != null && chosen.none { it.move.ply == topHighlight.move.ply } &&
            chosen.none { it.move.side == topHighlight.move.side && it.beatKind == topHighlight.beatKind && abs(it.move.ply - topHighlight.move.ply) <= 2 }
        ) {
            if (chosen.size >= maxMoments) chosen.removeAt(chosen.lastIndex)
            chosen += topHighlight
        }

        // Quiet / drawn game fallback: pick Ali's strongest positive middlegame/endgame move so the story still shines.
        if (chosen.isEmpty()) {
            val quietBest = moveByPly.values
                .filter { it.side == you && !it.forced && it.moveClass in setOf(MoveClass.BEST, MoveClass.EXCELLENT, MoveClass.GOOD) }
                .sortedWith(
                    compareByDescending<MoveAnalysis> { it.phase != Phase.OPENING }
                        .thenByDescending { it.facts.any { f -> f !is EngineFact } }
                        .thenByDescending { it.san.contains('x') || it.san.contains('+') || it.san.contains('#') }
                        .thenBy { it.loss ?: Double.MAX_VALUE }
                        .thenByDescending { it.ply },
                )
                .firstOrNull()
            if (quietBest != null) {
                chosen += MomentCandidate(quietBest, StoryBeatKind.HIGHLIGHT, 20.0)
            }
        }

        return chosen.sortedBy { it.move.ply }
    }

    private fun computeOpeningPly(game: Game, analysis: GameAnalysis?, maxPly: Int): Int {
        if (analysis != null) {
            val lastOpening = analysis.moves.lastOrNull { it.phase == Phase.OPENING }?.ply
            if (lastOpening != null && lastOpening >= 1) {
                return lastOpening.coerceAtMost(minOf(16, maxPly))
            }
        }
        return minOf(10, maxPly).coerceAtLeast(1)
    }

    // ------------------------------------------------------------------ helpers

    private fun resolveOutcome(ref: GameRef, game: Game, you: Side): GameOutcome? {
        val raw = ref.result.trim().takeIf { it.isNotEmpty() && it != "*" } ?: game.result.pgn
        return when (raw) {
            "1/2-1/2" -> GameOutcome.DRAW
            "1-0" -> if (you == Side.WHITE) GameOutcome.WIN else GameOutcome.LOSS
            "0-1" -> if (you == Side.BLACK) GameOutcome.WIN else GameOutcome.LOSS
            else -> null
        }
    }

    private fun resolveOpponentName(ref: GameRef, you: Side): String? {
        val raw = if (you == Side.WHITE) ref.black else ref.white
        return raw?.trim()?.takeIf { it.isNotEmpty() && it != "?" && !it.equals("unknown", ignoreCase = true) }
    }

    private fun resolveOpeningName(ref: GameRef, game: Game): String? =
        ref.opening?.trim()?.takeIf { it.isNotEmpty() }
            ?: game.tag("Opening")?.trim()?.takeIf { it.isNotEmpty() }

    private fun cleanDisplaySentence(text: String): String =
        text.replace(Regex("[\u200E\u200F\u202A-\u202E\u2066-\u2069]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun sideEn(side: Side): String = if (side == Side.WHITE) "White" else "Black"

    private fun sideWithBaAr(side: Side): String = if (side == Side.WHITE) "بالأبيض" else "بالأسود"

    private fun movesEn(n: Int): String = if (n == 1) "1 move" else "$n moves"

    private fun movesAr(n: Int): String = when {
        n <= 0 -> "0 نقلة"
        n == 1 -> "نقلة واحدة"
        n == 2 -> "نقلتين"
        n in 3..10 -> "$n نقلات"
        else -> "$n نقلة"
    }

    companion object {
        private val default = GameStoryNarrator()

        fun narrate(
            stored: StoredGame,
            language: SpeechLanguage,
            speechRate: Float = VoicePlaybackSettings.DEFAULT_SPEECH_RATE,
        ): GameStory = default.narrate(stored, language, speechRate)

        fun narrate(
            ref: GameRef,
            game: Game,
            analysis: GameAnalysis?,
            language: SpeechLanguage,
            speechRate: Float = VoicePlaybackSettings.DEFAULT_SPEECH_RATE,
        ): GameStory = default.narrate(ref, game, analysis, language, speechRate)
    }
}
