package com.fitnesslink.fit.session

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.UUID

/** Port of iOS `CueVoiceStoreTests`. The TV app has a copy (`scripts/sync_from_phone.sh`). */
class CueVoiceStoreTests {
    @get:Rule val temporary = TemporaryFolder()
    private val folder by lazy { File(temporary.root, "CueVoices") }
    private val squat = UUID.randomUUID().toString()
    private val lunge = UUID.randomUUID().toString()
    private var online = listOf<MovementCueVoice>()
    private var isOffline = false
    private var failing = setOf<String>()
    private val fetched = mutableListOf<List<String>>()
    private val downloaded = mutableListOf<String>()
    private var time = 1_800_000_000_000L

    private fun CoroutineScope.store() = CueVoiceStore(folder, fetch = { ids ->
        fetched.add(ids)
        yield()
        if (isOffline) throw IOException("offline")
        online.filter { it.movementId.lowercase() in ids }
    }, download = { url ->
        val name = url.substringAfterLast("/")
        downloaded.add(name)
        if (isOffline || name in failing) throw IOException("timed out")
        name.toByteArray()
    }, now = { time }, scope = this)

    private fun cue(movement: String, text: String, hash: String, section: String = "Tips", voice: String = "Jade") =
        MovementCueVoice(movement, section, text, voice, "https://blob/$hash", hash)

    private fun CueVoiceStore.heard(text: String, voice: String = "Jade") = sound(text, voice)?.readText()

    @Test fun testAWorkoutsCuesAreDownloadedOnceAndKept() = runBlocking {
        online = listOf(
            cue(squat, "Feet apart", "a0", section = "Setup"), cue(squat.uppercase(), "Chest up", "a1"), cue(squat, "Push the floor", "a2"),
            cue(lunge, "Chest up", "a1"), cue(lunge, "Slowly", "b1", voice = "Lawrence")
        )
        val first = store()
        assertNull(first.tip(squat, "Jade"))
        first.refresh(listOf(squat, lunge, squat.uppercase()))
        assertEquals("not the setup step", "Chest up", first.tip(squat, "Jade"))
        assertEquals("a1", first.heard("Chest up"))
        assertEquals("Slowly", first.tip(lunge, "Lawrence"))
        assertNull(first.heard("Slowly"))
        assertEquals(listOf(2), fetched.map { it.size })
        assertEquals(listOf("a0", "a1", "a2", "b1"), downloaded.sorted())
        assertFalse("the address isn't kept", "https" in File(folder, "index.json").readText())

        // Later, without a connection.
        isOffline = true
        time += 5 * 3_600_000
        val second = store()
        second.refresh(listOf(squat))
        assertEquals("Chest up", second.tip(squat.uppercase(), "Jade"))
        assertNotNull(second.heard("Chest up"))
    }

    @Test fun testAChangedCueReplacesTheOldOne() = runBlocking {
        online = listOf(cue(squat, "Chest up", "a1"))
        val store = store()
        store.refresh(listOf(squat))
        online = listOf(cue(squat, "Chest up", "a2"))
        store.refresh(listOf(squat))
        assertEquals("looked a moment ago", 1, fetched.size)
        time += 3_600_001
        store.refresh(listOf(squat))
        assertEquals("a2", store.heard("Chest up"))
        assertEquals(listOf("a2.audio", "index.json"), folder.list()!!.sorted())

        online = emptyList()
        time += 3_600_001
        store.refresh(listOf(squat))
        assertNull("taken off the movement", store.tip(squat, "Jade"))
        assertEquals(listOf("index.json"), folder.list()!!.toList())
    }

    @Test fun testAFailedDownloadIsTriedAgain() = runBlocking {
        online = listOf(cue(squat, "Chest up", "a1"), cue(squat, "Push the floor", "a2"))
        failing = setOf("a1")
        val store = store()
        store.refresh(listOf(squat))
        assertEquals("the one that is here", "Push the floor", store.tip(squat, "Jade"))
        failing = emptySet()
        store.refresh(listOf(squat))
        assertEquals("Chest up", store.tip(squat, "Jade"))
        assertEquals(1, downloaded.count { it == "a2" })
    }

    @Test fun testAskedTwiceAtOnceItLooksOnce() = runBlocking {
        online = listOf(cue(squat, "Chest up", "a1"))
        val store = store()
        coroutineScope {
            launch { store.refresh(listOf(squat)); assertNotNull(store.tip(squat, "Jade")) }
            launch { store.refresh(listOf(squat)); assertNotNull(store.tip(squat, "Jade")) }
        }
        assertEquals(1, fetched.size)
    }

    @Test fun testManyMovementsAreAskedForInParts() = runBlocking {
        store().refresh(List(230) { UUID.randomUUID().toString() })
        assertEquals(listOf(30, 100, 100), fetched.map { it.size }.sorted())
    }

    /** As long as the server doesn't know the address, or the phone is offline. */
    @Test fun testAnErrorMeansNoRecordings() = runBlocking {
        isOffline = true
        val store = store()
        assertNull(store.findTip(squat, "Jade"))
        isOffline = false
        online = listOf(cue(squat, "Chest up", "a1"))
        assertEquals("asked again once it works", "Chest up", store.findTip(squat, "Jade"))
        store.findTip(squat, "Jade")
        assertEquals("then it is here", 2, fetched.size)
    }

    @Test fun testAnIdTheServerWouldRefuseIsLeftOut() = runBlocking {
        store().refresh(listOf("local-7", squat))
        assertEquals(listOf(listOf(squat)), fetched)
        store().refresh(listOf(""))
        assertEquals(1, fetched.size)
    }

    @Test fun testADamagedListStartsAfresh() = runBlocking {
        folder.mkdirs()
        File(folder, "index.json").writeText("{\"cues\": [")
        online = listOf(cue(squat, "Chest up", "a1"))
        assertEquals("Chest up", store().findTip(squat, "Jade"))
    }

    @Test fun testTheServersAnswerIsRead() {
        val json = """[{"id":"${UUID.randomUUID()}","movementId":"$squat","sectionType":"Tips","text":"Chest up","spokenText":null,"voiceId":"g7","voiceName":"Jade","url":"https://blob/a.m4a?sig=1","contentType":"audio/mp4","contentHash":"abc"}]"""
        val cues: List<MovementCueVoice> = Gson().fromJson(json, object : TypeToken<List<MovementCueVoice>>() {}.type)
        assertEquals(MovementCueVoice(squat, "Tips", "Chest up", "Jade", "https://blob/a.m4a?sig=1", "abc"), cues.single())
        assertTrue(cues.single().url.startsWith("https"))
    }
}
