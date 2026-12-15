package com.rehearsecam.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UserFrameTest {

    /** Every combination of camera, analysis mirroring, preview mirroring and facing direction. */
    private val allFrames: List<UserFrame> = buildList {
        for (front in listOf(false, true))
            for (am in listOf(false, true))
                for (pm in listOf(false, true))
                    for (facing in listOf(true, false))
                        add(UserFrame(frontCamera = front, analysisMirrored = am, previewMirrored = pm, facingCamera = facing))
    }

    /**
     * Independent oracle from top-down geometry: camera at the origin looking along +Z, whose unmirrored
     * image-right is world +X. The person stands in front of it, facing −Z (toward the camera) or +Z (away).
     * The person's right-hand direction is their facing vector turned clockwise: (fz, −fx).
     */
    private fun oracleImageSideOfUserRight(f: UserFrame, mirrored: Boolean): ImageSide {
        val fz = if (f.facingCamera) -1.0 else 1.0
        val rightX = fz // (fz, −fx) with fx = 0
        val unmirrored = if (rightX > 0) ImageSide.RIGHT else ImageSide.LEFT
        return if (mirrored) unmirrored.opposite() else unmirrored
    }

    @Test
    fun imageSidesMatchGeometryForEveryCombination() {
        for (f in allFrames) {
            val userRightAt = oracleImageSideOfUserRight(f, f.analysisMirrored)
            assertEquals(userRightAt, f.imageSide(UserSide.RIGHT), "$f")
            assertEquals(userRightAt.opposite(), f.imageSide(UserSide.LEFT), "$f")
            assertEquals(UserSide.RIGHT, f.userSide(userRightAt), "$f")
            assertEquals(UserSide.LEFT, f.userSide(userRightAt.opposite()), "$f")
        }
    }

    @Test
    fun userSideAndImageSideAreInverse() {
        for (f in allFrames) {
            for (s in ImageSide.entries) assertEquals(s, f.imageSide(f.userSide(s)), "$f $s")
            for (u in UserSide.entries) assertEquals(u, f.userSide(f.imageSide(u)), "$f $u")
        }
    }

    @Test
    fun moveDirectionFollowsTheImageShiftForEveryCombination() {
        for (f in allFrames) {
            assertEquals(f.userSide(ImageSide.RIGHT), f.moveDirection(0.1f), "$f")
            assertEquals(f.userSide(ImageSide.LEFT), f.moveDirection(-0.1f), "$f")
            assertNull(f.moveDirection(0f))
        }
    }

    @Test
    fun screenArrowMatchesWhatTheUserSeesForEveryCombination() {
        for (f in allFrames) {
            // On the screen, the user's right is where the oracle puts it in the *displayed* (preview) image.
            val userRightOnScreen = oracleImageSideOfUserRight(f, f.previewMirrored)
            val expectRight = if (userRightOnScreen == ImageSide.RIGHT) ScreenArrow.RIGHT else ScreenArrow.LEFT
            val expectLeft = if (expectRight == ScreenArrow.RIGHT) ScreenArrow.LEFT else ScreenArrow.RIGHT
            assertEquals(expectRight, f.screenArrow(UserSide.RIGHT), "$f")
            assertEquals(expectLeft, f.screenArrow(UserSide.LEFT), "$f")
        }
    }

    @Test
    fun exitSideUsesTheNearestEdge() {
        for (f in allFrames) {
            assertEquals(f.userSide(ImageSide.LEFT), f.exitSide(-0.05f), "$f")
            assertEquals(f.userSide(ImageSide.RIGHT), f.exitSide(1.07f), "$f")
        }
    }

    @Test
    fun bodySideLabelsSwapOnlyWhenTheAnalysisImageIsMirrored() {
        for (f in allFrames) {
            val left = f.bodySide(labelledLeft = true)
            assertEquals(if (f.analysisMirrored) UserSide.RIGHT else UserSide.LEFT, left, "$f")
            assertEquals(left.opposite(), f.bodySide(labelledLeft = false), "$f")
        }
    }

    // ---- The concrete cases the report and the app rely on (default assumptions) ----

    @Test
    fun rearCameraShiftTowardImageLeftIsSpokenAsYourRight() {
        // Report §5.3: "a needed shift toward image-left is spoken as 'move to your right'".
        assertEquals(UserSide.RIGHT, UserFrame.REAR.moveDirection(-0.2f))
        assertEquals(UserSide.LEFT, UserFrame.REAR.moveDirection(0.2f))
    }

    @Test
    fun frontCameraVoiceMatchesRearBecauseAnalysisFramesAreUnmirrored() {
        assertEquals(UserSide.RIGHT, UserFrame.FRONT.moveDirection(-0.2f))
        assertEquals(UserSide.LEFT, UserFrame.FRONT.moveDirection(0.2f))
    }

    @Test
    fun handLeavingTheImageLeftEdgeLeavesOnTheUsersRight() {
        assertEquals(UserSide.RIGHT, UserFrame.REAR.exitSide(-0.03f))
        assertEquals(UserSide.LEFT, UserFrame.REAR.exitSide(1.03f))
        assertEquals(UserSide.RIGHT, UserFrame.FRONT.exitSide(-0.03f))
    }

    @Test
    fun frontCameraArrowsPointTheWayTheUserMovesInTheMirroredPreview() {
        // Sign mode: the user watches a mirrored preview, so "move to your right" is an arrow to the right.
        assertEquals(ScreenArrow.RIGHT, UserFrame.FRONT.screenArrow(UserSide.RIGHT))
        assertEquals(ScreenArrow.LEFT, UserFrame.FRONT.screenArrow(UserSide.LEFT))
    }

    @Test
    fun rearCameraArrowsMatchTheUnmirroredPreview() {
        // Someone looking at the rear preview sees the user's right on the screen's left.
        assertEquals(ScreenArrow.LEFT, UserFrame.REAR.screenArrow(UserSide.RIGHT))
        assertEquals(ScreenArrow.RIGHT, UserFrame.REAR.screenArrow(UserSide.LEFT))
    }

    @Test
    fun subjectWithBackToRearCameraHasRightOnImageRight() {
        val back = UserFrame(frontCamera = false, facingCamera = false)
        assertEquals(ImageSide.RIGHT, back.imageSide(UserSide.RIGHT))
        assertEquals(UserSide.RIGHT, back.moveDirection(0.2f))
    }

    @Test
    fun forCameraPicksTheDefaults() {
        assertEquals(UserFrame.FRONT, UserFrame.forCamera(true))
        assertEquals(UserFrame.REAR, UserFrame.forCamera(false))
    }
}
