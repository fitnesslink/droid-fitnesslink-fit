package com.fitnesslink.fit.session

import android.content.Context
import com.fitnesslink.fit.network.ApiClient
import com.fitnesslink.fit.network.ApiService
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.http.GET
import retrofit2.http.Query
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID

/** A movement's cue read aloud by a coach voice. The library keeps these online, where FitnessLink Studio can change them. */
data class MovementCueVoice(
    val movementId: String = "",
    /** "Tips", "Setup"… */
    val sectionType: String = "",
    val text: String = "",
    /** The coach, as in [CoachRecording.voices]. */
    val voiceName: String = "",
    /** Works for about an hour, so it isn't kept. */
    val url: String = "",
    /** Changes when the cue is recorded again. */
    val contentHash: String = ""
)

interface CueVoiceApi {
    /** The recorded cues of up to 100 movements, in the order the library shows them. */
    @GET("movements/cue-voices")
    suspend fun cueVoices(@Query("ids") ids: List<String>): List<MovementCueVoice>
}

/**
 * The movement cues kept on this device. They are downloaded when a workout is opened, so they can be
 * said during it without a connection. Port of iOS `CueVoiceStore`. Used on the main thread only.
 */
class CueVoiceStore(
    private val folder: File,
    private val fetch: suspend (List<String>) -> List<MovementCueVoice>,
    private val download: suspend (String) -> ByteArray,
    private val now: () -> Long = System::currentTimeMillis,
    /** Downloads go on when the screen that asked for them closes. */
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private class Kept(
        /** Movement → its recorded cues, in the order the library shows them. */
        val cues: MutableMap<String, List<MovementCueVoice>> = mutableMapOf(),
        val checked: MutableMap<String, Long> = mutableMapOf()
    )

    private val index = File(folder, "index.json")
    private val kept: Kept by lazy { runCatching { Gson().fromJson(index.readText(), Kept::class.java) }.getOrNull() ?: Kept() }
    private val running = mutableMapOf<String, Job>()

    /** The first technique tip [voice] has recorded for the movement. */
    fun tip(movementId: String, voice: String): String? =
        kept.cues[movementId.lowercase(Locale.US)]?.firstOrNull { isTip(it) && it.voiceName == voice && file(it).exists() }?.text

    /** [tip], looked up online when it isn't here yet. */
    suspend fun findTip(movementId: String, voice: String): String? {
        tip(movementId, voice)?.let { return it }
        refresh(listOf(movementId))
        return tip(movementId, voice)
    }

    /** The recording of a cue's words. */
    fun sound(text: String, voice: String): File? =
        kept.cues.values.asSequence().flatten().filter { it.text == text && it.voiceName == voice }.map(::file).firstOrNull { it.exists() }

    /** Bring these movements up to date. What is here stays usable when that fails. */
    suspend fun refresh(movementIds: Collection<String>) {
        // One malformed id would have the server refuse them all.
        val ids = movementIds.mapNotNull { id -> runCatching { UUID.fromString(id).toString() }.getOrNull() }.toSortedSet()
        val stale = ids.filter { id -> id !in running && kept.checked[id].let { it == null || now() - it >= FRESH_FOR_MS } }
        for (part in stale.chunked(PER_REQUEST)) {
            val job = scope.launch(start = CoroutineStart.LAZY) { update(part) }
            for (id in part) running[id] = job
            job.start()
        }
        ids.mapNotNull { running[it] }.distinct().joinAll()
    }

    private suspend fun update(ids: List<String>) {
        try {
            val found = fetch(ids).map { it.copy(movementId = it.movementId.lowercase(Locale.US)) }
            val complete = ids.toMutableSet()
            for (cue in found) {
                if (file(cue).exists()) continue
                try {
                    val sound = download(cue.url)
                    if (sound.isEmpty()) throw IOException("empty recording")
                    withContext(Dispatchers.IO) { write(file(cue), sound) }
                } catch (_: Exception) {
                    complete.remove(cue.movementId)
                }
            }
            val cues = found.map { it.copy(url = "") }.groupBy { it.movementId }
            for (id in ids) {
                val these = cues[id]
                if (these == null) kept.cues.remove(id) else kept.cues[id] = these
                // One that didn't arrive is asked for again next time.
                if (id in complete) kept.checked[id] = now()
            }
            tidy()
            val json = Gson().toJson(kept)
            withContext(Dispatchers.IO) { write(index, json.toByteArray()) }
        } catch (_: Exception) {
            // No connection, or a server that has no recordings: what is here stays.
        } finally {
            running.keys.removeAll(ids.toSet())
        }
    }

    private fun tidy() {
        for (id in kept.checked.filterValues { now() - it > KEPT_FOR_MS }.keys) {
            kept.checked.remove(id)
            kept.cues.remove(id)
        }
        // Another request may have just written one.
        if (running.values.distinct().size > 1) return
        val wanted = kept.cues.values.flatten().map { file(it).name }.toSet() + index.name
        folder.listFiles()?.filter { it.name !in wanted }?.forEach { it.delete() }
    }

    /** The whole file or none of it. */
    private fun write(file: File, bytes: ByteArray) {
        folder.mkdirs()
        val half = File(folder, "${file.name}.part")
        half.writeBytes(bytes)
        if (!half.renameTo(file)) throw IOException("couldn't keep ${file.name}")
    }

    private fun isTip(cue: MovementCueVoice) = "tip" in cue.sectionType.lowercase(Locale.US)
    private fun file(cue: MovementCueVoice) =
        File(folder, cue.contentHash.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } + ".audio")

    companion object {
        private const val PER_REQUEST = 100
        /** A cue changed in Studio is heard at the latest this much later. */
        private const val FRESH_FOR_MS = 3_600_000L
        /** Movements nobody opened for this long are let go. */
        private const val KEPT_FOR_MS = 60L * 24 * 3_600_000

        /** Null until [initialize], and in plain unit tests: no tips then. */
        var shared: CueVoiceStore? = null
            private set

        /** Once, when the app starts. */
        fun initialize(context: Context) {
            if (shared != null) return
            val api by lazy { ApiClient.retrofit(ApiService.CORE).create(CueVoiceApi::class.java) }
            shared = CueVoiceStore(File(context.applicationContext.cacheDir, "CueVoices"), { api.cueVoices(it) }, ::get)
        }

        /** The address carries its own permission. [ApiClient]'s client would send the member's sign-in along. */
        private val client by lazy { OkHttpClient() }
        private suspend fun get(url: String): ByteArray = withContext(Dispatchers.IO) {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                response.body?.bytes() ?: throw IOException("empty answer")
            }
        }
    }
}
