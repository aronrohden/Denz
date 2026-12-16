package dk.rohden.denz.screenshot

import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import org.junit.Test

class MatrixCoverageTest {
    @Test
    fun theMatrixCoversPhoneAndTabletLightAndDarkAtBothFontScaleEndpoints() {
        assertThat(MatrixCase.all.map(MatrixCase::name)).containsExactlyInAnyOrder(
            "phone_light_85",
            "phone_light_200",
            "phone_dark_85",
            "phone_dark_200",
            "tablet_light_85",
            "tablet_light_200",
            "tablet_dark_85",
            "tablet_dark_200",
        )
    }
}
