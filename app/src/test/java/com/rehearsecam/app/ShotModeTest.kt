package com.rehearsecam.app

import com.rehearsecam.contracts.*
import org.junit.Assert.*
import org.junit.Test

class ShotModeTest {
    private val dance = ShotSpec(Profile.DANCE, emptyList(), emptyMap(), true)

    @Test fun fullBodyIsTravelForPhotosAndDanceForVideo() {
        val photo = dance.inMode(ShotMode.FULL_BODY, photo = true)
        assertEquals(Profile.TRAVEL, photo.profile)
        assertTrue(photo.isPhoto)
        assertEquals(ShotMode.FULL_BODY, ShotMode.of(photo, sceneMode = false))
        assertEquals(Profile.DANCE, photo.inMode(ShotMode.FULL_BODY, photo = false).profile)
    }

    @Test fun tabletopIsProductForPhotosAndCookingForVideo() {
        assertEquals(Profile.PRODUCT, dance.inMode(ShotMode.TABLETOP, photo = true).profile)
        assertEquals(Profile.COOKING, dance.inMode(ShotMode.TABLETOP, photo = false).profile)
    }

    @Test fun selectedProductStaysSelectedWhenSwitchingToVideo() {
        val region = NormRect(.2f,.3f,.7f,.8f)
        val photo = dance.inMode(ShotMode.TABLETOP, true).copy(objectRegion = region)
        val video = photo.inMode(ShotMode.TABLETOP, false)
        assertEquals(Profile.PRODUCT, video.profile)
        assertEquals(region, video.objectRegion)
        assertFalse(video.isPhoto)
    }

    @Test fun signIsItsOwnVisualOnlyVideoMode() {
        val talk = dance.inMode(ShotMode.PORTRAIT, photo = false)
        assertEquals(Profile.TALK, talk.profile)
        assertFalse(ShotMode.SIGN.startsAsPhoto(current = true))
        val sign = talk.inMode(ShotMode.SIGN, photo = false)
        assertEquals(Profile.SIGN, sign.profile)
        assertEquals(ShotMode.SIGN, ShotMode.of(sign, sceneMode = false))
        assertEquals(Guidance.VISUAL, sign.guidance)
        assertEquals(Guidance.SPOKEN, sign.inMode(ShotMode.PORTRAIT, photo = false).guidance)
    }

    @Test fun sceneIsAPhotoOfTheTravelProfile() {
        val scene = dance.inMode(ShotMode.SCENE, photo = true)
        assertEquals(Profile.TRAVEL, scene.profile)
        assertEquals(ShotMode.SCENE, ShotMode.of(scene, sceneMode = true))
        assertEquals(ShotMode.FULL_BODY, ShotMode.of(scene, sceneMode = false))
    }

    @Test fun keepingTheSameProfileKeepsTheUsersChoices() {
        val travel = dance.inMode(ShotMode.FULL_BODY, photo = true).copy(look = "Warm")
        assertEquals("Warm", travel.inMode(ShotMode.FULL_BODY, photo = true).look)
    }
}
