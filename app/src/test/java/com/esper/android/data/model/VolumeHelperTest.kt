package com.esper.android.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VolumeHelperTest {

    @Test
    fun `missing or empty volumes defaults to Volume 1`() {
        assertEquals(listOf(BookVolume(1, "Volume 1")), VolumeHelper.parseVolumesFromJson(null))
        assertEquals(listOf(BookVolume(1, "Volume 1")), VolumeHelper.parseVolumesFromJson(""))
        assertEquals(listOf(BookVolume(1, "Volume 1")), VolumeHelper.parseVolumesFromJson("[]"))
        assertEquals(listOf(BookVolume(1, "Volume 1")), VolumeHelper.normalizeVolumes(emptyList()))
    }

    @Test
    fun `volumes serialize and deserialize cleanly`() {
        val volumes = listOf(
            BookVolume(1, "Foundations"),
            BookVolume(2, "Volume 2"),
            BookVolume(3, "Perturbations")
        )
        val json = VolumeHelper.serializeVolumesToJson(volumes)
        assertEquals(volumes, VolumeHelper.parseVolumesFromJson(json))
    }

    @Test
    fun `normalizeVolumes deduplicates sorts and includes chapter volume references`() {
        val raw = listOf(
            BookVolume(2, "  Second  "),
            BookVolume(2, "Duplicate"),
            BookVolume(0, "Invalid"),
            BookVolume(1, "")
        )
        val normalized = VolumeHelper.normalizeVolumes(
            rawVolumes = raw,
            chapterVolumes = mapOf("ch-x" to 4, "ch-y" to 2)
        )
        assertEquals(
            listOf(
                BookVolume(1, "Volume 1"),
                BookVolume(2, "Second"),
                BookVolume(4, "Volume 4")
            ),
            normalized
        )
    }

    @Test
    fun `nextVolumeNumber increments from highest existing volume`() {
        assertEquals(1, VolumeHelper.nextVolumeNumber(emptyList()))
        assertEquals(2, VolumeHelper.nextVolumeNumber(listOf(BookVolume(1, "Volume 1"))))
        assertEquals(
            5,
            VolumeHelper.nextVolumeNumber(listOf(BookVolume(1, "Volume 1"), BookVolume(4, "Volume 4")))
        )
    }

    @Test
    fun `fallbackVolumeAfterDelete prefers previous volume or first remaining`() {
        val single = listOf(BookVolume(1, "Volume 1"))
        assertNull(VolumeHelper.fallbackVolumeAfterDelete(single, 1))

        val three = listOf(
            BookVolume(1, "Volume 1"),
            BookVolume(2, "Volume 2"),
            BookVolume(4, "Volume 4")
        )
        assertEquals(2, VolumeHelper.fallbackVolumeAfterDelete(three, 1))
        assertEquals(1, VolumeHelper.fallbackVolumeAfterDelete(three, 2))
        assertEquals(2, VolumeHelper.fallbackVolumeAfterDelete(three, 4))
    }

    @Test
    fun `parseChapterVolumesFromAny handles numeric types and skips invalid values`() {
        val parsed = VolumeHelper.parseChapterVolumesFromAny(
            mapOf(
                "ch-1" to 2L,
                "ch-2" to 3.0,
                "ch-3" to "4",
                "ch-bad-zero" to 0,
                "ch-bad-neg" to -1,
                "ch-bad-str" to "abc",
                "" to 2
            )
        )
        assertEquals(
            mapOf("ch-1" to 2, "ch-2" to 3, "ch-3" to 4),
            parsed
        )
    }

    @Test
    fun `deleting Volume 1 does not resurrect it during normalization`() {
        val remaining = listOf(BookVolume(2, "Volume 2"))
        val chapterVolumes = mapOf("ch-1" to 2, "ch-2" to 2)
        val normalized = VolumeHelper.normalizeVolumes(remaining, chapterVolumes)
        assertEquals(listOf(BookVolume(2, "Volume 2")), normalized)
        assertEquals(2, VolumeHelper.defaultVolumeNumber(normalized))
    }
}
