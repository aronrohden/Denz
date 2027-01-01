package dk.rohden.denz.domain.timer

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.testing.MutableClock
import org.junit.Test
import java.time.Duration

class RestClockTest {
    private val clock = MutableClock()

    private fun timer(seconds: Int) =
        RestTimer(
            "set:0",
            "workout",
            "set",
            clock.instant(),
            clock.instant().plusSeconds(seconds.toLong()),
            seconds,
        )

    private fun left(timer: RestTimer) = RestClock.remaining(timer, clock.instant())

    private fun pass(seconds: Long) = clock.advance(Duration.ofSeconds(seconds))

    @Test
    fun theRemainingTimeRunsDownToZeroAndNoFurther() {
        val timer = timer(90)

        pass(60)
        assertThat(left(timer)).isEqualTo(Duration.ofSeconds(30))
        assertThat(RestClock.isOver(timer, clock.instant())).isFalse()

        pass(300)
        assertThat(left(timer)).isEqualTo(Duration.ZERO)
        assertThat(RestClock.isOver(timer, clock.instant())).isTrue()
    }

    @Test
    fun aClockMovedBackNeverShowsMoreThanTheLength() {
        val timer = timer(90)

        clock.advance(Duration.ofHours(-1))

        assertThat(left(timer)).isEqualTo(Duration.ofSeconds(90))
        assertThat(RestClock.fraction(timer, clock.instant())).isEqualTo(1f)
    }

    @Test
    fun theFractionIsThePartThatIsLeft() {
        val timer = timer(90)

        pass(18)

        assertThat(RestClock.fraction(timer, clock.instant())).isEqualTo(0.8f)
    }

    @Test
    fun extendingTwiceAddsAMinuteAndGrowsTheLengthOnlyWhenNeeded() {
        val timer = timer(90)
        pass(70)

        val extended = RestClock.extend(RestClock.extend(timer, clock.instant()), clock.instant())

        assertThat(left(extended)).isEqualTo(Duration.ofSeconds(80))
        assertThat(extended.lengthSeconds).isEqualTo(90)
        val longer = RestClock.extend(extended, clock.instant())
        assertThat(longer.lengthSeconds).isEqualTo(110)
        assertThat(longer.id).isEqualTo(timer.id)
    }

    @Test
    fun theRemainingTimeIsCappedAtTenMinutes() {
        val timer = timer(600)
        pass(15)

        val extended = RestClock.extend(timer, clock.instant())

        assertThat(left(extended)).isEqualTo(Duration.ofSeconds(600))
        assertThat(extended.lengthSeconds).isEqualTo(600)
    }

    @Test
    fun aPartOfASecondCountsAsASecond() {
        assertThat(RestClock.wholeSeconds(Duration.ofMillis(71_001))).isEqualTo(72)
        assertThat(RestClock.wholeSeconds(Duration.ofSeconds(72))).isEqualTo(72)
        assertThat(RestClock.wholeSeconds(Duration.ZERO)).isEqualTo(0)
    }
}
