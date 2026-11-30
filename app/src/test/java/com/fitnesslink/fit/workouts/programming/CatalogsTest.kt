package com.fitnesslink.fit.workouts.programming

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class CatalogsTest {

    // MARK: - TrainingFocusCatalog

    @Test fun `presets in PRD order`() {
        assertEquals(
            listOf("Full Body", "Upper Body", "Lower Body", "Push", "Pull", "Chest", "Back", "Shoulders", "Arms",
                "Quads", "Glutes", "Posterior Chain", "Core", "Cardio", "Mobility", "Recovery"),
            TrainingFocusCatalog.presets
        )
        assertEquals("customTrainingFocuses", TrainingFocusCatalog.CUSTOM_KEY)
    }

    @Test fun `normalize trims caps and canonicalizes presets`() {
        assertEquals("Glute Day", TrainingFocusCatalog.normalize("  Glute Day \n"))
        assertEquals("Full Body", TrainingFocusCatalog.normalize("full body"))
        assertNull(TrainingFocusCatalog.normalize("   "))
        assertEquals(40, TrainingFocusCatalog.normalize("x".repeat(60))!!.length)
    }

    @Test fun `insert is most recent first deduped and capped`() {
        var list = emptyList<String>()
        list = TrainingFocusCatalog.inserting("Glute Day", list)
        list = TrainingFocusCatalog.inserting("Coach Session", list)
        assertEquals(listOf("Coach Session", "Glute Day"), list)
        list = TrainingFocusCatalog.inserting("glute day", list)
        assertEquals(listOf("glute day", "Coach Session"), list)
        assertEquals(list, TrainingFocusCatalog.inserting("Push", list))
        assertEquals(list, TrainingFocusCatalog.inserting("  ", list))
        var many = emptyList<String>()
        for (i in 1..25) many = TrainingFocusCatalog.inserting("Focus $i", many)
        assertEquals(20, many.size)
        assertEquals("Focus 25", many.first())
        assertEquals("Focus 6", many.last())
    }

    @Test fun `json codec round-trips and tolerates junk`() {
        val list = listOf("Glute Day", "Coach Session")
        assertEquals(list, TrainingFocusCatalog.decode(TrainingFocusCatalog.encode(list)))
        assertEquals("[\"Glute Day\",\"Coach Session\"]", TrainingFocusCatalog.encode(list))
        assertEquals(emptyList<String>(), TrainingFocusCatalog.decode("not json"))
        assertEquals(emptyList<String>(), TrainingFocusCatalog.decode(null))
        assertEquals(listOf("A"), TrainingFocusCatalog.decode("""["A", 3, "a", "Push", ""]"""))
    }

    @Test fun `options append custom then workout focuses`() {
        val options = TrainingFocusCatalog.options(listOf("Glute Day"), listOf("glute day", "Hyrox", "Core"))
        assertEquals(TrainingFocusCatalog.presets + listOf("Glute Day", "Hyrox"), options)
        assertEquals(listOf("Glute Day", "Hyrox"), TrainingFocusCatalog.customOptions(listOf("Glute Day"), listOf("Hyrox")))
    }

    @Test fun `quick start title`() {
        val cal = Calendar.getInstance(TimeZone.getDefault(), Locale.US).apply { set(2026, Calendar.NOVEMBER, 29, 12, 0) }
        assertEquals("Full Body · Nov 29", TrainingFocusCatalog.quickStartTitle("Full Body", cal.time))
        assertEquals("Workout · Nov 29", TrainingFocusCatalog.quickStartTitle(" ", cal.time))
    }

    // MARK: - PhaseCatalog

    @Test fun `standard phases with descriptions`() {
        assertEquals(
            listOf("Warm-Up", "Strength", "Exercises", "Core", "Conditioning", "Cool Down", "Mobility", "Recovery"),
            PhaseCatalog.standard.map { it.name }
        )
        assertEquals("Prepare the body for physical activity.", PhaseCatalog.description("Warm-Up"))
        assertEquals("Resistance-based training.", PhaseCatalog.description("Strength"))
        assertEquals("General exercise programming.", PhaseCatalog.description("Exercises"))
        assertEquals("Core strength and stability training.", PhaseCatalog.description("Core"))
        assertEquals("Cardiovascular and metabolic conditioning.", PhaseCatalog.description("Conditioning"))
        assertEquals("Gradual recovery following training.", PhaseCatalog.description("Cool Down"))
        assertEquals("Improve movement capacity and range of motion.", PhaseCatalog.description("Mobility"))
        assertEquals("Recovery-focused activities.", PhaseCatalog.description("Recovery"))
        assertNull(PhaseCatalog.description("Finisher"))
    }

    @Test fun `icon mapping matches loosely and falls back to custom`() {
        assertEquals(PhaseIconKey.WARM_UP, PhaseCatalog.iconKey("Warmup"))
        assertEquals(PhaseIconKey.WARM_UP, PhaseCatalog.iconKey("warm up"))
        assertEquals(PhaseIconKey.COOL_DOWN, PhaseCatalog.iconKey("Cooldown"))
        assertEquals(PhaseIconKey.STRENGTH, PhaseCatalog.iconKey("STRENGTH"))
        assertEquals(PhaseIconKey.CUSTOM, PhaseCatalog.iconKey("Finisher"))
        assertEquals(PhaseIconKey.CUSTOM, PhaseCatalog.iconKey(""))
        assertEquals(PhaseIconKey.EXERCISES, PhaseCatalog.iconKey("Main Set"))
        assertEquals(PhaseIconKey.EXERCISES, PhaseCatalog.iconKey("Workout"))
        assertEquals(PhaseIconKey.COOL_DOWN, PhaseCatalog.iconKey("Cool-Down"))
        assertTrue(PhaseCatalog.isStandard("Exercises"))
        assertFalse(PhaseCatalog.isStandard("My Burner"))
        assertEquals("1 exercise", PhaseCatalog.exerciseCountLine(1))
        assertEquals("6 exercises", PhaseCatalog.exerciseCountLine(6))
    }
}
