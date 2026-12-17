package com.rehearsecam.director

import com.rehearsecam.contracts.*
import org.junit.Assert.*
import org.junit.Test

class ShotPlannerTest {
    private val start = ShotSpec(Profile.DANCE, emptyList(), emptyMap(), true)

    @Test fun correctionsKeepEarlierChoices() {
        val first = ShotPlanner.parse(start,"A vertical waist-up dance video. My hands can leave the frame.")!!.shot
        assertEquals(Medium.VIDEO,first.medium)
        assertFalse(first.landscape)
        assertEquals(listOf("torso"),first.mustVisible)
        assertEquals(listOf("hands"),first.allowedCrop)
        val second = ShotPlanner.parse(first,"Keep my hands visible and lock zoom")!!.shot
        assertTrue(second.allowedCrop.isEmpty())
        assertTrue(second.lockZoom)
        assertEquals(listOf("torso","hands"),second.mustVisible)
    }

    @Test fun photosSpecifySubjectLookAndTrigger() {
        val shot = ShotPlanner.parse(start,"Six photos of a watch with no filter, when ready")!!.shot
        assertTrue(shot.tracksObject)
        assertEquals("Original",shot.look)
        assertEquals(6,shot.count)
        assertEquals(Trigger.WHEN_READY,shot.trigger)
        assertEquals(Medium.PHOTO,shot.medium)
        assertEquals(Medium.PHOTO,ShotPlanner.parse(start,"घड़ी की फोटो")!!.shot.medium)
    }

    @Test fun negativeMediumAndCorrectionsHavePrecedence() {
        val video = ShotPlanner.parse(start.copy(medium=Medium.PHOTO),"a video, not a photo")!!.shot
        assertEquals(Medium.VIDEO,video.medium)
        val color = ShotPlanner.parse(video,"make it warmer")!!.shot
        assertEquals("Warm",color.look)
        val crop = ShotPlanner.parse(start, "my feet can leave the frame")!!.shot
        assertEquals(listOf("feet"),crop.allowedCrop)
        assertFalse(ShotPlanner.parse(crop,"show my feet")!!.shot.allowedCrop.contains("feet"))
    }

    @Test fun unknownRequestsAndActionWordsDoNotShoot() {
        assertNull(ShotPlanner.parse(start,"stop"))
        assertNull(ShotPlanner.parse(start,"banana"))
        val plan = ShotPlanner.parse(start,"a warm travel photo; keep the waterfall clear")!!
        assertEquals("waterfall",plan.region)
        assertEquals("Warm",plan.shot.look)
    }
}
