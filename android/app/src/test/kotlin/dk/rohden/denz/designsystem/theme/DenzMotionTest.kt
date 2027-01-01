package dk.rohden.denz.designsystem.theme

import androidx.compose.animation.core.CubicBezierEasing
import assertk.assertThat
import assertk.assertions.containsAtLeast
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThanOrEqualTo
import org.junit.Test
import java.lang.reflect.Modifier

class DenzMotionTest {
    private val durationTokens: Map<String, Int> =
        DenzMotion::class.java.declaredFields
            .filter { it.type == Int::class.javaPrimitiveType && Modifier.isStatic(it.modifiers) }
            .filter { it.name.endsWith("_MILLIS") }
            .associate { it.name to it.apply { isAccessible = true }.getInt(null) }

    @Test
    fun everyDurationTokenIsAtMost300Milliseconds() {
        assertThat(
            durationTokens.keys,
        ).containsAtLeast("NAVIGATION_MILLIS", "TOP_LEVEL_SWITCH_MILLIS", "COMPONENT_MILLIS")
        durationTokens.forEach { (_, millis) -> assertThat(millis).isLessThanOrEqualTo(300) }
    }

    @Test
    fun durationTokensMatchTheDesignValues() {
        assertThat(durationTokens["NAVIGATION_MILLIS"]).isEqualTo(250)
        assertThat(durationTokens["TOP_LEVEL_SWITCH_MILLIS"]).isEqualTo(200)
        assertThat(durationTokens["COMPONENT_MILLIS"]).isEqualTo(150)
        assertThat(durationTokens["CELEBRATION_MILLIS"]).isEqualTo(300)
        assertThat(durationTokens["CELEBRATION_SETTLE_MILLIS"]).isEqualTo(200)
        assertThat(DenzMotion.CELEBRATION_SCALE).isEqualTo(0.92f)
    }

    @Test
    fun enteringDeceleratesAndLeavingAcceleratesWithTheM3EmphasisedCurves() {
        assertThat(DenzMotion.EmphasizedDecelerate).isEqualTo(CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f))
        assertThat(DenzMotion.EmphasizedAccelerate).isEqualTo(CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f))
    }
}
