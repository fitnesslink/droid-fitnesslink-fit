package com.fitnesslink.fit.session

import com.google.gson.stream.JsonReader
import java.io.File
import java.io.InputStream
import java.util.Locale

/**
 * A coach's recorded voice: every fixed line, exercise name, number and unit the coach says, read by an
 * ElevenLabs voice and shipped in the app (`assets/CoachVoice/Jade.m4a`, with `Jade.json` saying where
 * each part is). Port of iOS `CoachRecording`, same files.
 *
 * A cue is looked up by its text, so whoever writes a cue never has to know about the recordings:
 * "Coming up, Barbell Squat. 3 sets of 10 reps." is joined from "coming up", "barbell squat",
 * "3 sets of" and "10 reps". This half is pure; [CoachPlayer] makes it audible. Technique tips belong to
 * their movement and are not in here: see [CueVoiceStore].
 */
class CoachRecording(
    /** Key → first frame, frame count. */
    private val parts: Map<String, IntArray>
) {
    /** One recording and the pause that follows it, in seconds. A downloaded one is a [clip], a file of its own. */
    data class Piece(val key: String, val pause: Double, val clip: File? = null)

    /** [count] frames from [start], then [silence] frames of nothing. */
    data class Cut(val start: Int, val count: Int, val silence: Int)

    private val longest = parts.keys.maxOfOrNull { it.split(" ").size } ?: 1
    val keys: Set<String> get() = parts.keys

    // MARK: - Finding the parts

    /**
     * The recordings that together say [text], or null when a word of it was never recorded (an
     * exercise the coach made up, say).
     */
    fun pieces(text: String): List<Piece>? {
        val words = words(text)
        if (words.isEmpty()) return null
        // The fewest parts that cover the text: whole lines before halves, whole names before single words.
        val best = arrayOfNulls<List<Piece>>(words.size + 1)
        best[words.size] = emptyList()
        for (start in words.indices.reversed()) {
            for (end in minOf(words.size, start + longest) downTo start + 1) {
                val rest = best[end] ?: continue
                val key = words.subList(start, end).joinToString(" ") { it.text }
                val found = if (key in parts) listOf(key) else if (end == start + 1) spelledOut(key) else null
                if (found == null || found.size + rest.size >= (best[start]?.size ?: Int.MAX_VALUE)) continue
                best[start] = found.mapIndexed { i, k -> Piece(k, if (i == found.size - 1) words[end - 1].pause else 0.0) } + rest
            }
        }
        return best[0]
    }

    /**
     * [pieces], without the clauses that were never recorded: "Coming up, Zorblax Flip. 10 reps."
     * becomes "Coming up, 10 reps."
     */
    fun piecesThatCanBeSaid(text: String): List<Piece> =
        pieces(text) ?: text.replace(clauseEnd, "$1\n").split("\n").flatMap { pieces(it) ?: emptyList() }

    /** 135 → "1 hundred 35", 12.5 → "12 point 5". */
    private fun spelledOut(number: String): List<String>? {
        val halves = number.split(".").filter { it.isNotEmpty() }
        val whole = halves.firstOrNull()?.toIntOrNull() ?: return null
        if (halves.size > 2 || whole >= 1000) return null
        val out = mutableListOf<String>()
        if (whole >= 100) { out.add("${whole / 100}"); out.add("hundred") }
        if (whole < 100 || whole % 100 > 0) out.add("${whole % 100}")
        if (halves.size == 2) { out.add("point"); halves[1].mapTo(out) { "$it" } }
        return out.takeIf { all -> all.all { it in parts } }
    }

    // MARK: - Joining them

    /** Where [pieces] are in the sound file, and the silence between them. The last one has none after it. */
    fun cuts(pieces: List<Piece>, rate: Int): List<Cut> = pieces.mapIndexedNotNull { i, piece ->
        val at = parts[piece.key]?.takeIf { it.size == 2 } ?: return@mapIndexedNotNull null
        Cut(at[0], at[1], if (i < pieces.size - 1) (piece.pause * rate).toInt() else 0)
    }

    data class Word(val text: String, val pause: Double)

    companion object {
        /** The voices in the app; the first is the one everybody starts with. */
        val voices = listOf("Jade", "Lawrence")

        /**
         * The coach chosen in Preferences, else the first. A device voice that was chosen in an older
         * version counts as no choice.
         */
        fun chosen(identifier: String?): String = identifier?.takeIf { it in voices } ?: voices[0]

        /** Opens a file of `assets/CoachVoice`; null until the app attached [AudioCueService]. */
        @Volatile var files: ((String) -> InputStream)? = null
        private val opened = mutableMapOf<String, CoachRecording>()

        /** The first call for a voice reads its list, so [AudioCueService] makes it ahead of time. */
        @Synchronized fun named(voice: String): CoachRecording? {
            val open = files
            if (voice !in voices || open == null) return null
            opened[voice]?.let { return it }
            return runCatching { CoachRecording(open("$voice.json").use(::readIndex)) }.getOrNull()?.also { opened[voice] = it }
        }

        /** `{"10 reps": [4800, 17000], …}` */
        fun readIndex(stream: InputStream): Map<String, IntArray> {
            val out = HashMap<String, IntArray>()
            JsonReader(stream.reader()).use { json ->
                json.beginObject()
                while (json.hasNext()) {
                    val key = json.nextName()
                    val numbers = mutableListOf<Int>()
                    json.beginArray()
                    while (json.hasNext()) numbers.add(json.nextInt())
                    json.endArray()
                    out[key] = numbers.toIntArray()
                }
                json.endObject()
            }
            return out
        }

        private val units = mapOf(
            "s" to "seconds", "sec" to "seconds", "secs" to "seconds", "min" to "minutes", "mins" to "minutes",
            "lb" to "pounds", "lbs" to "pounds", "kg" to "kilograms", "km" to "kilometers", "mi" to "miles",
            "m" to "meters", "yd" to "yards", "yds" to "yards"
        )
        private const val SENTENCE_PAUSE = 0.26
        private const val COMMA_PAUSE = 0.08
        private val clauseEnd = Regex("""([,.:;!?—–])(\s+|$)""")
        private val clock = Regex("""\b(\d+):(\d\d)\b( min\b)?""")
        private val number = Regex("""\d+(\.\d+)?""")

        private fun isWord(c: Char) = c in 'a'..'z' || c in '0'..'9'

        /**
         * The words of a cue in lower case, each with the pause its punctuation asks for. Units and
         * clock times are written out, because some targets arrive in their on-screen form ("30s",
         * "1:30 min", "85 lbs").
         */
        fun words(text: String): List<Word> {
            val letters = text.lowercase(Locale.ROOT).replace('’', '\'').replace("&", " and ")
                .replace(clock) { VoicePhrase.spokenSeconds((it.groupValues[1].toIntOrNull() ?: 0) * 60 + it.groupValues[2].toInt()) }
            val out = mutableListOf<Word>()
            val word = StringBuilder()
            fun close() {
                if (word.isEmpty()) return
                val w = word.toString()
                word.clear()
                val digits = w.takeWhile { it.isDigit() || it == '.' }
                val unit = units[w.drop(digits.length)]
                val last = out.lastOrNull()?.text
                if (digits.isNotEmpty() && unit != null) {
                    out.add(Word(digits, 0.0))
                    out.add(Word(if (digits == "1") unit.dropLast(1) else unit, 0.0))
                } else if (unit != null && last != null && number.matches(last)) {
                    out.add(Word(if (last == "1") unit.dropLast(1) else unit, 0.0))
                } else out.add(Word(w, 0.0))
            }
            for ((i, c) in letters.withIndex()) {
                if (isWord(c) || ((c == '\'' || c == '.') && word.isNotEmpty() && i + 1 < letters.length && isWord(letters[i + 1]))) {
                    word.append(c)
                    continue
                }
                close()
                val last = out.lastOrNull() ?: continue
                val pause = if (c in ".!?") SENTENCE_PAUSE else if (c in ",:;—–") COMMA_PAUSE else 0.0
                if (pause > last.pause) out[out.size - 1] = last.copy(pause = pause)
            }
            close()
            return out
        }
    }
}
