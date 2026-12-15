package com.rehearsecam.core

/** The user's own left or right. */
enum class UserSide { LEFT, RIGHT;
    fun opposite() = if (this == LEFT) RIGHT else LEFT
}

/** A side of the analysis image as stored in FrameObs (x = 0 is LEFT). */
enum class ImageSide { LEFT, RIGHT;
    fun opposite() = if (this == LEFT) RIGHT else LEFT
}

/** Which way an arrow on the phone screen points. */
enum class ScreenArrow { LEFT, RIGHT }

/**
 * The single place that converts image directions into the user's frame of reference (report §5.3).
 * No other module, and never the LLM, computes left/right for speech or arrows.
 *
 * Assumptions, by default (see notes/B.md):
 *  - FrameObs coordinates are upright and **not mirrored**, i.e. as the sensor sees, for both cameras
 *    (CameraX ImageAnalysis delivers unmirrored frames). Set [analysisMirrored] if Track A ever mirrors them.
 *  - The front-camera preview the user looks at **is mirrored** (CameraX PreviewView default), the rear one is not.
 *  - The subject faces the camera. Set [facingCamera] = false for poses with the back to the camera.
 *
 * For a subject facing an unmirrored camera, the user's right appears on the image left, so a needed shift
 * toward image-left is spoken as "move to your right".
 */
data class UserFrame(
    val frontCamera: Boolean,
    val analysisMirrored: Boolean = false,
    val previewMirrored: Boolean = frontCamera,
    val facingCamera: Boolean = true,
) {
    /** In the analysis image, does the image's right side hold the user's right side? */
    private val imageRightIsUserRight: Boolean = analysisMirrored != !facingCamera

    /** On the screen the user sees, does the screen's right side hold the user's right side? */
    private val screenRightIsUserRight: Boolean = previewMirrored != !facingCamera

    /** The user's side that appears on [imageSide] of the analysis image. */
    fun userSide(imageSide: ImageSide): UserSide = when (imageSide) {
        ImageSide.RIGHT -> if (imageRightIsUserRight) UserSide.RIGHT else UserSide.LEFT
        ImageSide.LEFT -> if (imageRightIsUserRight) UserSide.LEFT else UserSide.RIGHT
    }

    /** The image side where the user's [side] appears. */
    fun imageSide(side: UserSide): ImageSide = when (side) {
        UserSide.RIGHT -> if (imageRightIsUserRight) ImageSide.RIGHT else ImageSide.LEFT
        UserSide.LEFT -> if (imageRightIsUserRight) ImageSide.LEFT else ImageSide.RIGHT
    }

    /**
     * Which way the user should move so that they appear shifted by [imageDx] in the image
     * (positive = toward image right). Null when [imageDx] is zero.
     */
    fun moveDirection(imageDx: Float): UserSide? = when {
        imageDx > 0f -> userSide(ImageSide.RIGHT)
        imageDx < 0f -> userSide(ImageSide.LEFT)
        else -> null
    }

    /** The user's side on which an out-of-frame point at image x has left the frame. */
    fun exitSide(imageX: Float): UserSide = userSide(if (imageX < 0.5f) ImageSide.LEFT else ImageSide.RIGHT)

    /**
     * Which of the user's body sides a landmark belongs to, given MediaPipe labelled it "left" or not.
     * MediaPipe labels the body as it appears, so mirroring the analysis image swaps the labels.
     */
    fun bodySide(labelledLeft: Boolean): UserSide {
        val anatomicalLeft = if (analysisMirrored) !labelledLeft else labelledLeft
        return if (anatomicalLeft) UserSide.LEFT else UserSide.RIGHT
    }

    /** The on-screen arrow for "move to your [side]": the way the user's image moves on the screen they see. */
    fun screenArrow(side: UserSide): ScreenArrow {
        val toScreenRight = (side == UserSide.RIGHT) == screenRightIsUserRight
        return if (toScreenRight) ScreenArrow.RIGHT else ScreenArrow.LEFT
    }

    companion object {
        val REAR = UserFrame(frontCamera = false)
        val FRONT = UserFrame(frontCamera = true)

        /** The default frame for a FrameObs, from its camera flag. */
        fun forCamera(frontCamera: Boolean) = if (frontCamera) FRONT else REAR
    }
}
