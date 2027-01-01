package com.fitnesslink.fit.session

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.util.concurrent.Executors

/** What [AudioCueService] needs from a voice; tests put their own in its place. */
interface CoachOutput {
    /** Say [pieces] of [voice]. [finished] is called once, on the main thread, also when it can't be played or is cut off. */
    fun play(voice: String, pieces: List<CoachRecording.Piece>, finished: () -> Unit)
    fun stop()
}

/**
 * Plays recordings of the coach ([CoachRecording]). One thread cuts the parts out of the sound file,
 * joins them and plays the result, one announcement at a time.
 */
class CoachPlayer(
    context: Context,
    private val attributes: AudioAttributes,
    private val onMain: (() -> Unit) -> Unit
) : CoachOutput {
    private val assets = context.applicationContext.assets
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "CoachVoice").apply { isDaemon = true } }
    private val sounds = mutableMapOf<String, CoachSoundFile>()
    /** The countdown numbers, kept decoded: on a slow TV box they'd come after their beep. */
    private val numbers = mutableMapOf<String, ShortArray>()
    private val lock = Object()
    /** The announcement that may be heard; anything older gives up. */
    @Volatile private var current = 0

    /** Open [voice] ahead of its first cue. */
    fun prepare(voice: String) = worker.execute {
        try {
            CoachRecording.named(voice)?.let { for (n in 1..5) samples(voice, it, listOf(CoachRecording.Piece("$n", 0.0))) }
        } catch (e: Exception) {
            Log.w(TAG, "coach voice not ready: ${e.message}")
        }
    }

    override fun play(voice: String, pieces: List<CoachRecording.Piece>, finished: () -> Unit) {
        val turn = synchronized(lock) { ++current }
        worker.execute {
            try {
                // Joined recordings, and the downloaded ones between them, one after the other.
                var rest = pieces
                while (rest.isNotEmpty() && turn == current) {
                    val clip = rest[0].clip
                    val now = if (clip != null) rest.take(1) else rest.takeWhile { it.clip == null }
                    rest = rest.drop(now.size)
                    if (clip != null) decodeClip(clip).let { (samples, rate) -> playOut(samples, rate, turn) }
                    else CoachRecording.named(voice)?.let { playOut(samples(voice, it, now), RATE, turn) }
                }
            } catch (e: Exception) {
                // The line stays on screen; the workout goes on.
                Log.w(TAG, "coach voice failed: ${e.message}")
            } finally {
                onMain(finished)
            }
        }
    }

    override fun stop() = synchronized(lock) { current += 1; lock.notifyAll() }

    private fun sound(name: String) = sounds.getOrPut(name) { CoachSoundFile(assets.openFd("$FOLDER/$name.m4a")) }

    /** [pieces] as one sound. */
    private fun samples(voice: String, recording: CoachRecording, pieces: List<CoachRecording.Piece>): ShortArray {
        val number = pieces.singleOrNull()?.key?.takeIf { it.length == 1 } ?: return joined(voice, recording, pieces)
        return numbers.getOrPut("$voice $number") { joined(voice, recording, pieces) }
    }

    private fun joined(voice: String, recording: CoachRecording, pieces: List<CoachRecording.Piece>): ShortArray {
        val cuts = recording.cuts(pieces, RATE)
        val out = ShortArray(cuts.sumOf { it.count + it.silence })
        val parts = sound(voice).read(cuts.map { it.start to it.count })
        var at = 0
        for ((cut, part) in cuts.zip(parts)) {
            part.copyInto(out, at)
            at += cut.count + cut.silence
        }
        return out
    }

    private fun playOut(samples: ShortArray, rate: Int, turn: Int) {
        if (samples.isEmpty()) return
        val track = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build()
        try {
            track.write(samples, 0, samples.size)
            // A track that stalls must not keep the workout waiting.
            val deadline = System.nanoTime() + (samples.size * 1000L / rate + 1_000) * 1_000_000
            synchronized(lock) {
                if (turn != current) return
                track.play()
                while (turn == current && System.nanoTime() < deadline) {
                    val left = samples.size - track.playbackHeadPosition
                    if (left <= 0) break
                    lock.wait((left * 1000L / rate).coerceIn(5, 100))
                }
            }
            if (turn != current) track.pause()
        } finally {
            track.release()
        }
    }

    companion object {
        private const val TAG = "CoachPlayer"
        const val FOLDER = "CoachVoice"
        /** Every voice is recorded at 24 kHz. */
        const val RATE = 24_000
    }
}

/**
 * An AAC file from which parts are read by frame. AAC comes in packets of 1024 frames that lean on the
 * packet before them, and the encoder puts some frames of its own in front ("priming"), which the
 * positions in the list don't count. Android's decoders differ in whether they drop those, so the
 * decoder isn't told of them and they are counted here.
 */
class CoachSoundFile(source: AssetFileDescriptor) {
    private val extractor = MediaExtractor()
    private val format: MediaFormat
    private val rate: Int
    private val priming: Int
    private val origin: Long

    init {
        source.use { extractor.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        val whole = extractor.getTrackFormat(0)
        extractor.selectTrack(0)
        rate = whole.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        require(rate == CoachPlayer.RATE) { "recorded at $rate Hz" }
        priming = if (whole.containsKey(ENCODER_DELAY)) whole.getInteger(ENCODER_DELAY) else APPLE_PRIMING
        format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
            setByteBuffer("csd-0", whole.getByteBuffer("csd-0"))
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_PACKET_BYTES)
        }
        origin = extractor.sampleTime
    }

    /** The number of the packet the extractor is at. */
    private val packet: Int get() = Math.round((extractor.sampleTime - origin) * rate / 1e6 / PACKET).toInt()
    private fun time(packet: Int): Long = packet.toLong() * PACKET * 1_000_000 / rate

    /** The frames of each part (first frame, count), decoded in one go. */
    fun read(parts: List<Pair<Int, Int>>): List<ShortArray> {
        // The packets to decode, one run per part, and where the part starts in what comes out.
        val runs = parts.map { (start, count) ->
            val first = maxOf(0, (start + priming) / PACKET - RUN_UP)
            first..(start + priming + count - 1) / PACKET + 1
        }
        var decodedBefore = 0
        val starts = runs.mapIndexed { i, run ->
            (decodedBefore + parts[i].first + priming - run.first * PACKET).also { decodedBefore += run.count() * PACKET }
        }
        val decoded = decode(runs, decodedBefore)
        return parts.mapIndexed { i, (_, count) -> decoded.copyOfRange(starts[i], starts[i] + count) }
    }

    private fun decode(runs: List<IntRange>, frames: Int): ShortArray {
        val out = ShortArray(frames)
        var filled = 0
        val queue = runs.iterator()
        var run = IntRange.EMPTY
        decode(decoder(), format, feed = { buffer ->
            if (run.isEmpty() && queue.hasNext()) {
                run = queue.next()
                extractor.seekTo(origin + time(run.first), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                while (extractor.sampleTime >= 0 && packet < run.first) extractor.advance()
                check(extractor.sampleTime >= 0 && packet == run.first) { "no packet ${run.first}" }
            }
            if (run.isEmpty()) -1
            else extractor.readSampleData(buffer, 0).also {
                extractor.advance()
                run = run.first + 1..run.last
            }
        }, hear = { heard, channels, decodedRate ->
            check(decodedRate == rate) { "decoded at another rate" }
            for (at in 0 until heard.remaining() step channels) if (filled < frames) out[filled++] = heard.get(at)
        })
        return out
    }

    private companion object {
        const val PACKET = 1024
        /** Packets decoded ahead of a part, so it starts with the sound it was recorded with. */
        const val RUN_UP = 2
        /** What Apple's encoder puts in front when the file doesn't say. */
        const val APPLE_PRIMING = 2112
        const val MAX_PACKET_BYTES = 8 * 1024
        const val ENCODER_DELAY = "encoder-delay"

        /** Android's own decoder where there is one: it works the same on every device. */
        fun decoder(): MediaCodec {
            for (name in listOf("c2.android.aac.decoder", "OMX.google.aac.decoder")) {
                runCatching { return MediaCodec.createByCodecName(name) }
            }
            return MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        }
    }
}

/** A downloaded recording from start to end, and its sample rate. It can be anything the device decodes. */
private fun decodeClip(file: File): Pair<ShortArray, Int> {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(file.path)
        val track = (0 until extractor.trackCount).first { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") }
        val format = extractor.getTrackFormat(track)
        extractor.selectTrack(track)
        val out = ByteArrayOutputStream()
        var rate = 0
        decode(MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!), format,
            feed = { buffer -> extractor.readSampleData(buffer, 0).also { extractor.advance() } },
            hear = { heard, channels, decodedRate ->
                rate = decodedRate
                for (at in 0 until heard.remaining() step channels) heard.get(at).toInt().let { out.write(it); out.write(it shr 8) }
            })
        val samples = ShortArray(out.size() / 2)
        ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
        return samples to rate
    } finally {
        extractor.release()
    }
}

/**
 * Runs [codec] over what [feed] puts in its buffers (the size of a packet, or -1 at the end). [hear] gets
 * the samples, the number of channels they alternate between, and their rate.
 */
private fun decode(codec: MediaCodec, format: MediaFormat, feed: (ByteBuffer) -> Int, hear: (ShortBuffer, Int, Int) -> Unit) {
    try {
        codec.configure(format, null, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var fed = 0
        var channels = 1
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        // Only tells the packets apart: nothing here goes by the clock.
        fun time() = fed * 1024L * 1_000_000 / rate
        var inputDone = false
        var idle = 0
        while (true) {
            if (!inputDone) {
                val index = codec.dequeueInputBuffer(0)
                if (index >= 0) {
                    idle = 0
                    val size = feed(codec.getInputBuffer(index) as ByteBuffer)
                    if (size < 0) {
                        codec.queueInputBuffer(index, 0, 0, time(), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(index, 0, size, time(), 0)
                        fed += 1
                    }
                }
            }
            val index = codec.dequeueOutputBuffer(info, if (inputDone) 10_000 else 0)
            if (index >= 0) {
                idle = 0
                val heard = (codec.getOutputBuffer(index) as ByteBuffer).apply { position(info.offset); limit(info.offset + info.size) }
                hear(heard.order(ByteOrder.nativeOrder()).asShortBuffer(), channels, rate)
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            } else if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else if (inputDone) {
                check(++idle < 100) { "the decoder stopped" }
            } else if (++idle > 1) {
                Thread.sleep(1)
                check(idle < 1_000) { "the decoder stopped" }
            }
        }
    } finally {
        codec.release()
    }
}
