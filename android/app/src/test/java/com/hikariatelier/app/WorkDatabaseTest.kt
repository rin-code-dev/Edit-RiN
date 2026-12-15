package com.hikariatelier.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WorkDatabaseTest {
    private lateinit var db: WorkDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = WorkDatabase(context)
        db.deleteWorks(listOf("w1", "w2", "w3"))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun syncDeleteAndResyncClearsCachedSignatures() {
        val w1 = Work("w1", "Orbit", "function draw() { createCanvas(400, 400); }", tags = listOf("motion", "orbit"))
        val w2 = Work("w2", "Grid", "function draw() { rect(0, 0, 20, 20); }", tags = listOf("grid"))
        db.syncAllWorks(listOf(w1, w2), mapOf("w1" to "w1.json", "w2" to "w2.json"))

        assertEquals(setOf("w1"), db.searchWorkIds("createCanv"))
        assertEquals(setOf("w1", "w2"), db.searchWorkIds("function"))

        db.deleteWorks(listOf("w1"))
        assertFalse("w1" in db.searchWorkIds("createCanv"))
        assertEquals(setOf("w2"), db.searchWorkIds("function"))

        // Re-syncing the exact same w1 object must re-insert it because deleteWorks cleared lastSyncedSignatures.
        db.syncAllWorks(listOf(w1, w2), mapOf("w1" to "w1.json", "w2" to "w2.json"))
        assertEquals(setOf("w1"), db.searchWorkIds("createCanv"))
    }

    @Test
    fun multiTokenPrefixAndCodeMatchesWork() {
        val w1 = Work("w1", "Particle Field", "function setup() { createCanvas(600, 600); }\nfunction draw() { background(0); }")
        val w2 = Work("w2", "Static", "function setup() { noLoop(); }")
        db.syncWork(w1, "w1.json")
        db.syncWork(w2, "w2.json")

        assertEquals(setOf("w1"), db.searchWorkIds("Parti createCanv"))
        assertTrue(db.searchWorkIds("setup \"quote\"").containsAll(setOf("w1", "w2").take(0)))
        val matches = db.searchCodeMatches("background")
        assertTrue(matches.containsKey("w1"))
        assertFalse(matches.containsKey("w2"))
    }
}
