package io.github.silverbullet522.diica

import io.github.silverbullet522.diica.ui.faceAngle
import io.github.silverbullet522.diica.ui.turnScale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewMotionTest {
    @Test fun flipFacesOnlyMeetAtTheThinEdge() {
        assertEquals(0f, faceAngle(0f, false), 0f)
        assertEquals(0f, faceAngle(1f, true), 0f)
        assertEquals(90f, faceAngle(0.5f, false), 0f)
        assertEquals(-90f, faceAngle(0.5f, true), 0f)
        for (i in 0..100) {
            val progress = i / 100f
            assertEquals(progress < 0.5f, abs(faceAngle(progress, false)) < 90f)
            assertEquals(progress > 0.5f, abs(faceAngle(progress, true)) < 90f)
        }
    }

    @Test fun allCornersStayInFrameThroughRepeatedQuarterTurns() {
        for ((width, height) in listOf(360f to 660f, 800f to 260f, 400f to 400f)) {
            for (ratio in listOf(0.636f, 1f, 1.55f)) {
                for (turns in 1..5) {
                    val fitted = if (turns % 2 == 0) minOf(width / ratio, height) else minOf(height / ratio, width)
                    for (angle in (turns - 1) * 90..turns * 90 step 5) {
                        val length = fitted * turnScale(width, height, ratio, angle.toFloat(), turns)
                        val c = abs(cos(angle * PI / 180.0))
                        val s = abs(sin(angle * PI / 180.0))
                        val coverage = maxOf(length * (ratio * c + s) / width, length * (ratio * s + c) / height)
                        assertEquals(1.0, coverage, 0.0001)
                    }
                    assertEquals(1f, turnScale(width, height, ratio, turns * 90f, turns), 0f)
                }
            }
        }
    }

    @Test fun anotherTapDuringRotationKeepsTheCurrentSize() {
        val first = turnScale(360f, 720f, 0.64f, 44f, 1) * 360f
        val second = turnScale(360f, 720f, 0.64f, 44f, 2) * (360f / 0.64f)
        assertEquals(first, second, 0.001f)
    }

    @Test fun invalidOrUnmeasuredImagesNeverApplyInvalidTransforms() {
        assertTrue(turnScale(360f, 0f, 0.64f, 22f, 1) == 1f)
        assertTrue(turnScale(360f, 680f, Float.NaN, 22f, 1) == 1f)
    }
}
