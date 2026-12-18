package com.sinjunyoung.omega.esde

/**
 * Which frame of a GIF or Lottie animation to show when: the pacing, frame skipping, direction and iteration rules of ES-DE's
 * GIFAnimComponent and LottieAnimComponent (update() and the frame choice in render()), which are the same for both.
 *
 * Two places differ from ES-DE on purpose:
 * - A frame time of 0 (a GIF whose first frame has no delay, or one under 20 ms or over 1000 ms that ES-DE leaves at 0) makes
 *   ES-DE's frame skipping loop forever; 100 ms is used instead, as browsers do for such GIFs.
 * - When the iterations are done ES-DE asks for the frame after the last one (an empty texture for a GIF); the frame on
 *   screen is kept instead.
 */
class AnimationClock(
    val totalFrames: Int,
    /** Milliseconds per frame at speed 1. */
    frameTime: Double,
    speed: Float,
    /** `reverse` or `alternateReverse`. */
    private val startReverse: Boolean,
    /** `alternate` or `alternateReverse`. */
    private val alternate: Boolean,
    iterationCount: Int,
) {
    /** mTargetPacing: milliseconds between frames. */
    val targetPacing: Int = (frameTime / speed.coerceIn(0.2f, 3f)).toInt().coerceAtLeast(1)

    /** Passes over the frames before stopping; 0 for no end. An alternating pass back counts as one. */
    private val iterationLimit = iterationCount.coerceIn(0, 10) * (if (alternate) 2 else 1)

    var frameNum: Int = if (startReverse) totalFrames - 1 else 0
        private set
    private var reverse = startReverse
    private var timeAccumulator = 0
    private var holdFrame = true
    private var playCount = 0

    /** Stopped after the last iteration, or paused from outside (setPauseAnimation). */
    var paused: Boolean = false
        private set

    /** resetComponent(): back to the first frame of the first iteration, playing. */
    fun reset() {
        paused = false
        playCount = 0
        timeAccumulator = 0
        reverse = startReverse
        frameNum = if (startReverse) totalFrames - 1 else 0
        holdFrame = true
    }

    fun pause() {
        paused = true
    }

    /** update(): [deltaTime] milliseconds since the last update. */
    fun update(deltaTime: Int) {
        if (paused || totalFrames <= 0) {
            return
        }
        // A long gap (the app was in the background) would otherwise never be caught up.
        if (timeAccumulator > deltaTime * 200) {
            timeAccumulator = 0
        }
        if (timeAccumulator + deltaTime < targetPacing) {
            holdFrame = true
            timeAccumulator += deltaTime
        } else {
            holdFrame = false
            timeAccumulator = timeAccumulator - targetPacing + deltaTime
        }
        while (timeAccumulator - deltaTime > targetPacing) {
            if (reverse) frameNum-- else frameNum++
            timeAccumulator -= targetPacing
        }
    }

    /**
     * render(): wraps the frame number at the end of a pass, then, unless the frame is held, offers frame [frameNum] to
     * [present]; it moves on only when [present] took it (a Lottie frame still being rendered isn't taken yet).
     */
    fun render(present: (Int) -> Boolean) {
        if (paused || totalFrames <= 0) {
            holdFrame = true
            return
        }
        if ((!reverse && frameNum >= totalFrames) || (reverse && frameNum < 0)) {
            if (alternate) {
                reverse = !reverse
            }
            timeAccumulator = 0
            playCount++
            frameNum = when {
                reverse && alternate -> totalFrames - 2
                reverse -> totalFrames - 1
                alternate -> 1
                else -> 0
            }
            if (iterationLimit != 0 && playCount >= iterationLimit) {
                playCount = 0
                paused = true
                frameNum = totalFrames
                holdFrame = true
                return
            }
        }
        if (!holdFrame && present(frameNum.coerceIn(0, totalFrames - 1))) {
            if (reverse) frameNum-- else frameNum++
        }
        holdFrame = true
    }

    companion object {
        /** GIFAnimComponent's frame time: the first frame's, when it's 20 to 1000 ms. */
        fun gifFrameTime(firstFrameTime: Int): Double = if (firstFrameTime in 20..1000) firstFrameTime.toDouble() else 100.0
    }
}
