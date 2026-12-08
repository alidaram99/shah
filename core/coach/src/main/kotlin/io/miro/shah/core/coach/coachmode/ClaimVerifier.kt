package io.miro.shah.core.coach.coachmode

import io.miro.shah.core.analysis.PieceOn
import io.miro.shah.core.chess.PieceKind
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.template.TemplateCoach

/**
 * Checks every claim in a sentence against the facts it cites (COACH-BRAIN §2.3, strict mode): moves (SAN),
 * squares, piece-on-square (with ownership), motif words, class words and numbers with a unit. A sentence that
 * claims anything its facts do not contain fails. Runs on template output in tests (must be 100 %) and on any
 * LLM rephrasing before it is shown (a failing sentence is replaced by the template one).
 */
object ClaimVerifier {
    data class Issue(val sentence: String, val claim: String, val kind: String)

    private val isolates = Regex("[⁦⁧⁨⁩‎‏]")
    private val sanRe = Regex("(?<![A-Za-z])(O-O-O|O-O|[KQRBN][a-h]?[1-8]?x?[a-h][1-8](?:=[QRBN])?|[a-h]x[a-h][1-8](?:=[QRBN])?|[a-h][1-8]=[QRBN])[+#]?")
    private val squareRe = Regex("(?<![A-Za-z])([a-h][1-8])(?![0-9])")
    private val pieceEn = Regex("(your opponent's |your |the white |the black )?(king|queen|rook|bishop|knight|pawn) on ([a-h][1-8])", RegexOption.IGNORE_CASE)
    private val pieceAr = Regex("(ال)?(ملك|وزير|رخ|فيل|حصان|بيدق)(ك)?( خصمك| الخصم| الأبيض| الأسود)? على ([a-h][1-8])")
    private val numberRe = Regex("(\\d+)\\s*((?:material )?points?|نقاط|نقطة|[%٪])")

    private val motifLexicon: List<Pair<MotifWord, Regex>> = listOf(
        MotifWord.FORK to Regex("fork|شوكة", RegexOption.IGNORE_CASE),
        MotifWord.PIN to Regex("\\bpin|يثبّت|تثبيت|مثبّت", RegexOption.IGNORE_CASE),
        MotifWord.SKEWER to Regex("skewer|سيخ", RegexOption.IGNORE_CASE),
        MotifWord.DISCOVERED to Regex("discovered|مكشوف", RegexOption.IGNORE_CASE),
        MotifWord.BACK_RANK to Regex("back rank|back-rank|الصف الأخير", RegexOption.IGNORE_CASE),
        MotifWord.MATE to Regex("checkmate|\\bmate\\b|كش مات", RegexOption.IGNORE_CASE),
        MotifWord.TRAPPED to Regex("trapped|محاصر", RegexOption.IGNORE_CASE),
        MotifWord.FREE_PIECE to Regex("for free|no defender|undefended|ببلاش|بلا حماية|بلا مقابل|loose|معلّق", RegexOption.IGNORE_CASE),
        MotifWord.SACRIFICE to Regex("sacrific|gave up|تضحية|ضحّيت|ضحّى", RegexOption.IGNORE_CASE),
        MotifWord.DOUBLE_CHECK to Regex("double check|كش مزدوج", RegexOption.IGNORE_CASE),
        MotifWord.REMOVE_DEFENDER to Regex("remov(?:al|e|es) (?:of )?the defender|إزالة المدافع", RegexOption.IGNORE_CASE),
        MotifWord.ATTRACTION to Regex("decoy|استدراج", RegexOption.IGNORE_CASE),
        MotifWord.DEFLECTION to Regex("deflection|إبعاد المدافع", RegexOption.IGNORE_CASE),
        MotifWord.INTERFERENCE to Regex("interference|قطع خط الدفاع", RegexOption.IGNORE_CASE),
        MotifWord.CLEARANCE to Regex("clearance|إخلاء الخط", RegexOption.IGNORE_CASE),
        MotifWord.X_RAY to Regex("x-ray|هجوم عبر القطع", RegexOption.IGNORE_CASE),
        MotifWord.INTERMEZZO to Regex("intermediate move|intermezzo|نقلة بينية", RegexOption.IGNORE_CASE),
        MotifWord.PROMOTION to Regex("promotion|ترقية", RegexOption.IGNORE_CASE),
        MotifWord.EN_PASSANT to Regex("en passant|أخذ بالتجاوز", RegexOption.IGNORE_CASE),
        MotifWord.SMOTHERED_MATE to Regex("smothered mate|كش مات خنقاً", RegexOption.IGNORE_CASE),
        MotifWord.ATTACK_AND_CAPTURE to Regex("attacks .+ and later captures it|يهاجم .+ ثم يأخذه", RegexOption.IGNORE_CASE),
        MotifWord.THREAT to Regex("threat|يهدد|تهديد", RegexOption.IGNORE_CASE),
    )

    /** Class words: a sentence may only use the word of the explanation's own verdict. */
    private val classLexicon: List<Pair<Verdict, Regex>> = listOf(
        Verdict.BRILLIANT to Regex("brilliant|عبقرية|خرافية", RegexOption.IGNORE_CASE),
        Verdict.GREAT to Regex("great move|نقلة قوية", RegexOption.IGNORE_CASE),
        Verdict.BLUNDER to Regex("blunder|خطأ فادح|غلطة كبيرة", RegexOption.IGNORE_CASE),
        Verdict.MISS to Regex("missed chance|فرصة ضائعة|فرصة راحت", RegexOption.IGNORE_CASE),
        Verdict.INACCURACY to Regex("not precise|inaccura|غير دقيقة|مو دقيقة", RegexOption.IGNORE_CASE),
    )

    fun check(e: MoveExplanation, you: Side?): List<Issue> = e.allSentences.flatMap { check(it, e.grounds, e.verdict, you) }

    fun check(s: Sentence, grounds: Map<String, Ground>, verdict: Verdict?, you: Side?): List<Issue> {
        val text = isolates.replace(s.text, "")
        val cited = s.refs.mapNotNull { grounds[it] }
        val out = ArrayList<Issue>()
        if (cited.size != s.refs.size) out += Issue(s.text, s.refs.filter { it !in grounds }.joinToString(), "unknown-fact")
        val squares = cited.flatMap { it.squares }.toSet()
        val sans = cited.flatMap { it.sans }.toSet()
        val pieces = cited.flatMap { it.pieces }.toSet()
        val motifs = cited.flatMap { it.motifs }.toSet()
        val numbers = cited.flatMap { it.numbers }.toSet()

        for (m in sanRe.findAll(text)) {
            val bare = m.groupValues[1]
            if (bare !in sans) out += Issue(s.text, bare, "move")
        }
        for (m in squareRe.findAll(text)) if (m.groupValues[1] !in squares) out += Issue(s.text, m.groupValues[1], "square")
        for (m in pieceEn.findAll(text)) {
            val kind = kindEn(m.groupValues[2]) ?: continue
            val sq = m.groupValues[3]
            val owner = m.groupValues[1].lowercase().trim()
            val side = when {
                owner.startsWith("your opponent") -> you?.opposite
                owner == "your" -> you
                owner == "the white" -> Side.WHITE
                owner == "the black" -> Side.BLACK
                else -> null
            }
            if (!pieces.any { it.kind == kind && it.square == sq && (side == null || it.side == side) }) out += Issue(s.text, m.value, "piece")
        }
        for (m in pieceAr.findAll(text)) {
            val kind = kindAr(m.groupValues[2]) ?: continue
            val sq = m.groupValues[5]
            val side = when {
                m.groupValues[3] == "ك" -> you
                m.groupValues[4].trim() == "الخصم" || m.groupValues[4].trim() == "خصمك" -> you?.opposite
                m.groupValues[4].trim() == "الأبيض" -> Side.WHITE
                m.groupValues[4].trim() == "الأسود" -> Side.BLACK
                else -> null
            }
            if (!pieces.any { it.kind == kind && it.square == sq && (side == null || it.side == side) }) out += Issue(s.text, m.value, "piece")
        }
        for ((w, re) in motifLexicon) if (re.containsMatchIn(text) && w !in motifs) out += Issue(s.text, w.name, "motif")
        for ((v, re) in classLexicon) if (re.containsMatchIn(text) && v != verdict) out += Issue(s.text, v.name, "class")
        for (m in numberRe.findAll(text)) {
            val n = m.groupValues[1].toInt()
            if (n !in numbers) out += Issue(s.text, m.value, "number")
        }
        if (text.contains("نقطتين") && 2 !in numbers) out += Issue(s.text, "نقطتين", "number")
        return out
    }

    private fun kindEn(w: String) = when (w.lowercase()) {
        "king" -> PieceKind.KING; "queen" -> PieceKind.QUEEN; "rook" -> PieceKind.ROOK
        "bishop" -> PieceKind.BISHOP; "knight" -> PieceKind.KNIGHT; "pawn" -> PieceKind.PAWN; else -> null
    }

    private fun kindAr(w: String) = when (w) {
        "ملك" -> PieceKind.KING; "وزير" -> PieceKind.QUEEN; "رخ" -> PieceKind.ROOK
        "فيل" -> PieceKind.BISHOP; "حصان" -> PieceKind.KNIGHT; "بيدق" -> PieceKind.PAWN; else -> null
    }
}

/** Tap-to-define words: every chess term the coach uses has a plain definition for a 600 player. */
object Glossary {
    private data class Entry(val en: Regex, val ar: Regex, val wordEn: String, val wordAr: String, val defEn: String, val defStd: String, val defIq: String)

    private val entries = listOf(
        Entry(Regex("fork", RegexOption.IGNORE_CASE), Regex("شوكة"), "fork", "شوكة",
            "One piece attacks two things at once; the opponent can only save one.",
            "قطعة واحدة تهاجم شيئين في الوقت نفسه، والخصم لا يستطيع إنقاذ الاثنين.",
            "قطعة وحدة تهجم على شيئين بنفس الوقت، والخصم ما يگدر ينقذ الاثنين."),
        Entry(Regex("\\bpin", RegexOption.IGNORE_CASE), Regex("يثبّت|تثبيت|مثبّت"), "pin", "تثبيت",
            "A piece cannot move because a more valuable piece (or the king) stands behind it on the same line.",
            "قطعة لا تستطيع التحرك لأن خلفها على الخط نفسه قطعة أغلى منها أو الملك.",
            "قطعة ما تگدر تتحرك لأن وراها على نفس الخط قطعة أغلى أو الملك."),
        Entry(Regex("skewer", RegexOption.IGNORE_CASE), Regex("سيخ"), "skewer", "سيخ",
            "Like a pin, reversed: the valuable piece is in front; when it moves, the one behind is taken.",
            "عكس التثبيت: القطعة الغالية في الأمام، وعندما تتحرك تُؤخذ التي خلفها.",
            "عكس التثبيت: القطعة الغالية گدام، ولمّن تتحرك تنأخذ اللي وراها."),
        Entry(Regex("discovered", RegexOption.IGNORE_CASE), Regex("مكشوف"), "discovered attack", "هجوم مكشوف",
            "Moving one piece uncovers an attack by another piece behind it.",
            "تحريك قطعة يكشف هجوم قطعة أخرى كانت خلفها.",
            "تحريك قطعة يكشف هجوم قطعة ثانية چانت وراها."),
        Entry(Regex("back rank|back-rank", RegexOption.IGNORE_CASE), Regex("الصف الأخير"), "back rank", "الصف الأخير",
            "The king's first row; if its own pawns block the way out, a rook or queen there can mate.",
            "الصف الأول للملك؛ إذا سدّت بيادقه طريق الخروج، يمكن لرخ أو وزير أن يكش مات هناك.",
            "أول صف للملك؛ إذا بيادقه سدّت عليه الطريق، رخ أو وزير يگدر يسوي كش مات هناك."),
        Entry(Regex("trapped", RegexOption.IGNORE_CASE), Regex("محاصر"), "trapped piece", "قطعة محاصرة",
            "A piece that is attacked and has no safe square to go to.",
            "قطعة مهاجَمة وليس لها مربع آمن تذهب إليه.",
            "قطعة مهجوم عليها وما عندها مربع آمن تروحله."),
        Entry(Regex("no defender|undefended|for free|loose", RegexOption.IGNORE_CASE), Regex("بلا حماية|ببلاش|معلّق|بلا مقابل"), "loose piece", "قطعة بلا حماية",
            "A piece no other piece protects: it can be taken for nothing.",
            "قطعة لا تحميها أي قطعة أخرى: يمكن أخذها بلا مقابل.",
            "قطعة محد يحميها: تنأخذ ببلاش."),
        Entry(Regex("sacrific|gave up", RegexOption.IGNORE_CASE), Regex("تضحية|ضحّيت|ضحّى"), "sacrifice", "تضحية",
            "Giving material on purpose to get something bigger: an attack, mate or more material later.",
            "التخلي عن قطعة عن قصد للحصول على شيء أكبر: هجوم أو كش مات أو قطع أكثر لاحقاً.",
            "تنطي قطعة عن قصد حتى تاخذ شي أكبر: هجوم، كش مات، أو قطع أكثر بعدين."),
        Entry(Regex("checkmate|\\bmate\\b", RegexOption.IGNORE_CASE), Regex("كش مات"), "checkmate", "كش مات",
            "The king is attacked and has no way out: the game is over.",
            "الملك مهاجَم ولا مخرج له: انتهت المباراة.",
            "الملك مهجوم عليه وماكو طريق يطلع: المباراة خلصت."),
        Entry(Regex("threat", RegexOption.IGNORE_CASE), Regex("يهدد|تهديد"), "threat", "تهديد",
            "Something the opponent will do next move if you don't stop it.",
            "شيء سيفعله الخصم في النقلة القادمة إن لم توقفه.",
            "شي راح يسويه الخصم بالنقلة الجاية إذا ما وقّفته."),
    )

    fun termsIn(text: String, coach: TemplateCoach): List<Term> {
        val ar = coach.language == CoachLanguage.AR
        val iq = ar && coach.dialect == io.miro.shah.core.coach.config.Dialect.IRAQI
        return entries.filter { (if (ar) it.ar else it.en).containsMatchIn(text) }
            .map { Term(if (ar) it.wordAr else it.wordEn, when { !ar -> it.defEn; iq -> it.defIq; else -> it.defStd }) }
    }
}
