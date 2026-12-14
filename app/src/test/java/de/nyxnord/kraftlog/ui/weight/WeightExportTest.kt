package de.nyxnord.kraftlog.ui.weight

import de.nyxnord.kraftlog.data.local.entity.BodyWeightEntry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale
import java.util.TimeZone

// Robolectric for the real org.json implementation (the android.jar one is a stub).
@RunWith(RobolectricTestRunner::class)
class WeightExportTest {

    private val utc = TimeZone.getTimeZone("UTC")

    // Given newest first, as the DAO returns them.
    private val entries = listOf(
        BodyWeightEntry(id = 3, date = 1_700_200_000_000, weightKg = 81.9f),
        BodyWeightEntry(id = 1, date = 1_700_000_000_000, weightKg = 82.5f),
        BodyWeightEntry(id = 2, date = 1_700_100_000_000, weightKg = 82f),
    )

    @Test
    fun `json has every entry oldest first with exact values`() {
        val root = JSONObject(WeightExport.toJson(entries, exportedAt = 42))
        assertEquals(1, root.getInt("version"))
        assertEquals(42L, root.getLong("exportedAt"))
        val weights = root.getJSONArray("weights")
        assertEquals(3, weights.length())
        assertEquals(
            listOf(1_700_000_000_000, 1_700_100_000_000, 1_700_200_000_000),
            (0 until 3).map { weights.getJSONObject(it).getLong("date") }
        )
        // 81.9f widened to double would be 81.9000015…; the export must say 81.9.
        assertEquals(
            listOf(82.5, 82.0, 81.9),
            (0 until 3).map { weights.getJSONObject(it).getDouble("weightKg") }
        )
    }

    @Test
    fun `json of no entries is still a valid file`() {
        val root = JSONObject(WeightExport.toJson(emptyList()))
        assertEquals(0, root.getJSONArray("weights").length())
    }

    @Test
    fun `csv is oldest first with dot decimals in any locale`() {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)   // would format 82,5 if the locale leaked in
        try {
            assertEquals(
                """
                datetime,weight_kg,timestamp_ms
                2023-11-14T22:13,82.5,1700000000000
                2023-11-16T02:00,82,1700100000000
                2023-11-17T05:46,81.9,1700200000000

                """.trimIndent(),
                WeightExport.toCsv(entries, utc)
            )
        } finally {
            Locale.setDefault(previous)
        }
    }
}
