package com.rehearsecam.framing

import com.rehearsecam.contracts.NormRect
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.ShotSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProfilesTest {
    @Test
    fun bodyPartGroupsPartitionAllLandmarks() {
        val all = BodyParts.GROUPS.values.flatten()
        assertEquals(33, all.size)
        assertEquals((0..32).toSet(), all.toSet())
        assertEquals("left_hand", BodyParts.groupOf(19))
        assertEquals("right_foot", BodyParts.groupOf(32))
        assertEquals("head", BodyParts.groupOf(0))
    }

    @Test
    fun table4RequiredSetsAndMargins() {
        assertEquals((0..32).toSet(), Profiles.of(Profile.DANCE).required)
        assertEquals(NormRect(0.08f, 0.06f, 0.92f, 0.94f), Profiles.of(Profile.DANCE).margins.safeRegion())
        assertEquals((0..24).toSet(), Profiles.of(Profile.SIGN).required)
        assertTrue(Profiles.of(Profile.SIGN).needsHandDetail)
        assertTrue(Profiles.of(Profile.SIGN).frontCamera)
        assertEquals(AlertPolicy.VISUAL_HAPTIC, Profiles.of(Profile.SIGN).alertPolicy)
        assertEquals((0..12).toSet(), Profiles.of(Profile.TALK).required)
        assertEquals((15..22).toSet(), Profiles.of(Profile.COOKING).required)
        assertEquals(AlertPolicy.SILENT_REPORT, Profiles.of(Profile.DANCE).alertPolicy)
        assertEquals(60, Profiles.of(Profile.DANCE).preferredFps)
        for (p in Profile.entries) assertEquals(p, Profiles.of(p).profile)
    }

    @Test
    fun shotSpecMustVisibleReplacesTheRequiredSet() {
        val spec = ShotSpec(Profile.TRAVEL, listOf("face", "Hands", "no_such_part"), emptyMap(), landscape = false)
        val p = Profiles.forShot(spec)
        assertEquals(BodyParts.FACE + BodyParts.HANDS, p.required)
        assertEquals(false, p.landscape)
        // Empty or all-unknown keeps the profile default.
        assertEquals(BodyParts.FULL_BODY, Profiles.forShot(spec.copy(mustVisible = emptyList())).required)
        assertEquals(BodyParts.FULL_BODY, Profiles.forShot(spec.copy(mustVisible = listOf("tail"))).required)
    }
}
