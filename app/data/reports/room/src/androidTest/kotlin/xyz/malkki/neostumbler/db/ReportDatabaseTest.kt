package xyz.malkki.neostumbler.db

import android.content.Context
import androidx.room.Room
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import xyz.malkki.neostumbler.db.dao.CellTowerDao
import xyz.malkki.neostumbler.db.dao.PositionDao
import xyz.malkki.neostumbler.db.dao.ReportDao
import xyz.malkki.neostumbler.db.entities.CellTowerEntity
import xyz.malkki.neostumbler.db.entities.PositionEntity
import xyz.malkki.neostumbler.db.entities.Report
import xyz.malkki.neostumbler.db.extensions.copyTo
import xyz.malkki.neostumbler.db.extensions.getEstimatedSize
import xyz.malkki.neostumbler.db.extensions.getTableNames

@RunWith(AndroidJUnit4::class)
class ReportDatabaseTest {
    private lateinit var db: ReportDatabase

    private lateinit var reportDao: ReportDao
    private lateinit var positionDao: PositionDao
    private lateinit var cellTowerDao: CellTowerDao

    @Rule @JvmField val tmpFolder = TemporaryFolder()

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        db = Room.inMemoryDatabaseBuilder(context, ReportDatabase::class.java).build()

        reportDao = db.reportDao()
        positionDao = db.positionDao()
        cellTowerDao = db.cellTowerDao()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun testGettingTableNames() = runTest {
        val tableNames = db.openHelper.readableDatabase.getTableNames()

        assertTrue(tableNames.isNotEmpty())
    }

    private suspend fun addReport() {
        db.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val reportId =
                    reportDao.insert(
                        Report(
                            id = 0,
                            timestamp = Instant.now(),
                            uploaded = false,
                            uploadTimestamp = null,
                        )
                    )

                positionDao.insert(
                    PositionEntity(
                        reportId = reportId,
                        id = 0,
                        latitude = 78.2356,
                        longitude = 13.415,
                        accuracy = 500.0,
                        age = 1000,
                        altitude = null,
                        altitudeAccuracy = null,
                        heading = null,
                        speed = null,
                        pressure = null,
                        source = "gps",
                    )
                )

                cellTowerDao.insertAll(
                    CellTowerEntity(
                        reportId = reportId,
                        id = 0,
                        radioType = "LTE",
                        mobileCountryCode = "111",
                        mobileNetworkCode = "01",
                        cellId = 451566,
                        locationAreaCode = 7,
                        asu = null,
                        primaryScramblingCode = 400,
                        serving = null,
                        signalStrength = -100,
                        timingAdvance = null,
                        arfcn = null,
                        age = 500,
                    )
                )
            }
        }
    }

    @Test
    fun testGettingDbSizeAfterInsertingData() = runTest {
        addReport()

        val estimatedDbSize = db.openHelper.readableDatabase.getEstimatedSize()
        assertNotEquals(0, estimatedDbSize)
    }

    // Note: this test requires min. Android 11
    @Test
    fun testCopyingDbToFile() = runTest {
        addReport()

        val tempFile = tmpFolder.newFile("db_export.db").toPath()

        db.openHelper.writableDatabase.copyTo(tempFile)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val exportedDb =
            Room.databaseBuilder(
                    context,
                    ReportDatabase::class.java,
                    tempFile.toAbsolutePath().toString(),
                )
                .build()

        try {
            val reportsWithLocation =
                exportedDb
                    .reportDao()
                    .getAllReportsForTimerange(
                        from = Instant.ofEpochMilli(Long.MIN_VALUE),
                        to = Instant.ofEpochMilli(Long.MAX_VALUE),
                    )

            assertEquals(1, reportsWithLocation.size)
            assertEquals(78.2356, reportsWithLocation.first().positionEntity.latitude, 0.001)
            assertEquals(13.415, reportsWithLocation.first().positionEntity.longitude, 0.001)
        } finally {
            exportedDb.close()
        }
    }
}
