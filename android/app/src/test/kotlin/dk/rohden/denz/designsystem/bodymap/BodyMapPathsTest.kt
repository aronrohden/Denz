package dk.rohden.denz.designsystem.bodymap

import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import assertk.assertThat
import assertk.assertions.isBetween
import assertk.assertions.isCloseTo
import assertk.assertions.isFalse
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import dk.rohden.denz.domain.bodymap.BodyRegion
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BodyMapPathsTest {
    private val shapes = bodyShapes()

    @Test
    fun everyPathIsParsedOnceAndFillsBothSidesInsideItsView() {
        warmBodyMap()
        assertThat(bodyShapes()).isSameInstanceAs(shapes)
        (BodyRegion.entries.map { shapes.regions.getValue(it) } + shapes.silhouette).forEach { path ->
            val bounds = path.getBounds()
            assertThat(path.isEmpty).isFalse()
            assertThat(bounds.left).isBetween(0f, VIEW_WIDTH / 2)
            assertThat(bounds.top).isBetween(0f, VIEW_HEIGHT)
            assertThat(bounds.bottom).isBetween(0f, VIEW_HEIGHT)
            assertThat(bounds.left + bounds.right).isCloseTo(VIEW_WIDTH, 0.01f)
        }
    }

    @Test
    fun everyRegionLiesInsideTheSilhouette() {
        BodyRegion.entries.forEach { region ->
            val outside = Path.combine(PathOperation.Difference, shapes.regions.getValue(region), shapes.silhouette)
            assertThat(outside.isEmpty, name = region.name).isTrue()
        }
    }

    @Test
    fun noRegionOverlapsAnotherOnItsView() {
        BodyRegion.entries.forEach { region ->
            BodyRegion.entries.filter { it.view == region.view && it > region }.forEach { other ->
                val both =
                    Path.combine(
                        PathOperation.Intersect,
                        shapes.regions.getValue(region),
                        shapes.regions.getValue(other),
                    )
                assertThat(both.isEmpty, name = "$region and $other").isTrue()
            }
        }
    }
}
