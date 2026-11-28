package com.buildxhue.smartguard

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.buildxhue.smartguard.data.db.AppDatabase
import com.buildxhue.smartguard.data.db.EventEntity
import com.buildxhue.smartguard.data.db.ReadingEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReadingDaoTest {
    private lateinit var db: AppDatabase

    @Before fun setUp() { db = AppDatabase.inMemory(ApplicationProvider.getApplicationContext()) }
    @After fun tearDown() { db.close() }

    private fun r(t: Long, smoke: Int?, temp: Double?, sev: Int = 0, dev: String = "sg-1") =
        ReadingEntity(deviceId = dev, timestampMs = t, source = "BLE", severity = sev, flags = 2, smokeRaw = smoke, waterPercent = 5,
            waterRaw = 100, temperatureC = temp, humidityPct = 40.0, uptimeSeconds = t / 1000, sequence = (t / 1000).toInt())

    @Test fun statsIgnoreNullsAndFilterByDevice() = runBlocking {
        val dao = db.readingDao()
        dao.insert(r(1_000, 600, 20.0))
        dao.insert(r(2_000, 900, null, sev = 1))
        dao.insert(r(3_000, null, 24.0))
        dao.insert(r(2_500, 4000, 99.0, dev = "other"))
        val s = dao.stats("sg-1", 0, 10_000).first()
        assertEquals(3, s.count)
        assertEquals(600, s.smokeMin); assertEquals(900, s.smokeMax)
        assertEquals(750.0, s.smokeAvg!!, 1e-9)
        assertEquals(22.0, s.tempAvg!!, 1e-9)
    }

    @Test fun bucketsAggregateAndKeepMaxSeverity() = runBlocking {
        val dao = db.readingDao()
        dao.insert(r(0, 600, 20.0)); dao.insert(r(30_000, 1200, 20.0, sev = 2)); dao.insert(r(61_000, 700, 21.0))
        val b = dao.buckets("sg-1", 0, 120_000, 60_000).first()
        assertEquals(2, b.size)
        assertEquals(900.0, b[0].smokeAvg!!, 1e-9); assertEquals(2, b[0].severityMax)
        assertEquals(60_000L, b[1].bucket)
    }

    @Test fun retentionDeletesOldRowsAndEvents() = runBlocking {
        val dao = db.readingDao()
        dao.insert(r(1_000, 600, 20.0)); dao.insert(r(100_000, 600, 20.0))
        assertEquals(1, dao.deleteOlderThan(50_000))
        db.eventDao().insert(EventEntity(deviceId = "sg-1", timestampMs = 1, type = "SMOKE_ALARM", severity = 2, source = "BLE", smokeRaw = 1200, waterPercent = null, humidityPct = null, temperatureC = null))
        assertEquals(1, db.eventDao().deleteOlderThan(10))
        val empty = dao.stats("none", 0, 1).first()
        assertEquals(0, empty.count); assertNull(empty.smokeAvg)
    }
}
