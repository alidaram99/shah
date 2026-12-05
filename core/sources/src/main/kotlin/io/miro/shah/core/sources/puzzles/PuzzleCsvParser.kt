package io.miro.shah.core.sources.puzzles

import java.io.BufferedReader
import java.io.InputStream
import java.io.Reader
import java.util.zip.GZIPInputStream

/**
 * Parser for the Lichess puzzle CSV (full dump or Shah's compact subset — same columns, header-driven so extra
 * columns such as `DailyDate` or a missing trailing `OpeningTags` are fine). Malformed rows are skipped and
 * reported to [onSkip]; parsing never throws for bad data.
 *
 * Expected header (order may vary): PuzzleId,FEN,Moves,Rating,RatingDeviation,Popularity,NbPlays,Themes,
 * GameUrl,OpeningTags
 */
class PuzzleCsvParser(private val onSkip: (lineNumber: Long, reason: String) -> Unit = { _, _ -> }) {

    companion object {
        val REQUIRED = listOf("PuzzleId", "FEN", "Moves", "Rating", "RatingDeviation", "Popularity", "NbPlays", "Themes")
        val HEADER = REQUIRED + listOf("GameUrl", "OpeningTags")
        private val UCI = Regex("[a-h][1-8][a-h][1-8][qrbn]?")

        /** Splits one CSV record (RFC 4180 quoting supported, no embedded newlines). */
        fun splitCsv(line: String): List<String> {
            if ('"' !in line) return line.split(',')
            val out = ArrayList<String>()
            val sb = StringBuilder()
            var quoted = false
            var i = 0
            while (i < line.length) {
                val c = line[i]
                when {
                    quoted && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                    c == '"' -> quoted = !quoted
                    c == ',' && !quoted -> { out += sb.toString(); sb.setLength(0) }
                    else -> sb.append(c)
                }
                i++
            }
            out += sb.toString()
            return out
        }
    }

    /** Lazily parses all puzzles; the sequence must be consumed while [reader] is open. */
    fun parse(reader: Reader): Sequence<LichessPuzzle> = sequence {
        val br = reader as? BufferedReader ?: BufferedReader(reader)
        val headerLine = br.readLine()?.removePrefix("﻿") ?: return@sequence
        val columns = splitCsv(headerLine).map { it.trim() }
        val idx = columns.withIndex().associate { (i, name) -> name to i }
        val missing = REQUIRED.filter { it !in idx }
        require(missing.isEmpty()) { "puzzle CSV header lacks $missing" }
        var lineNo = 1L
        while (true) {
            val line = br.readLine() ?: break
            lineNo++
            if (line.isBlank()) continue
            val puzzle = parseRow(splitCsv(line), idx) { onSkip(lineNo, it) }
            if (puzzle != null) yield(puzzle)
        }
    }

    /** Parses a gzip-compressed CSV stream (Shah's asset format). */
    fun parseGzip(input: InputStream): Sequence<LichessPuzzle> =
        parse(GZIPInputStream(input, 1 shl 16).bufferedReader(Charsets.UTF_8))

    private fun parseRow(cells: List<String>, idx: Map<String, Int>, skip: (String) -> Unit): LichessPuzzle? {
        fun cell(name: String): String? = idx[name]?.let { cells.getOrNull(it) }?.trim()
        fun int(name: String): Int? = cell(name)?.toIntOrNull()

        val id = cell("PuzzleId")?.takeIf { it.isNotEmpty() } ?: run { skip("missing id"); return null }
        val fen = cell("FEN")?.takeIf { it.split(' ').size == 6 } ?: run { skip("$id: bad FEN"); return null }
        val moves = cell("Moves")?.split(' ')?.filter { it.isNotEmpty() }.orEmpty()
        if (moves.size < 2 || moves.any { !UCI.matches(it) }) { skip("$id: bad moves"); return null }
        val rating = int("Rating") ?: run { skip("$id: bad rating"); return null }
        val rd = int("RatingDeviation") ?: run { skip("$id: bad rating deviation"); return null }
        val popularity = int("Popularity") ?: run { skip("$id: bad popularity"); return null }
        val plays = int("NbPlays") ?: run { skip("$id: bad play count"); return null }
        return LichessPuzzle(
            id = id,
            fen = fen,
            moves = moves,
            rating = rating,
            ratingDeviation = rd,
            popularity = popularity,
            nbPlays = plays,
            themes = cell("Themes")?.split(' ')?.filter { it.isNotEmpty() }.orEmpty(),
            gameUrl = cell("GameUrl")?.takeIf { it.isNotEmpty() },
            openingTags = cell("OpeningTags")?.split(' ')?.filter { it.isNotEmpty() }.orEmpty(),
        )
    }
}
