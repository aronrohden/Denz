package dk.rohden.denz.testing

import org.robolectric.RuntimeEnvironment

data class FontScaleCase(
    val name: String,
    val widthDp: Int,
    val heightDp: Int,
    val fontScale: Float,
) {
    fun applyToEnvironment() {
        RuntimeEnvironment.setQualifiers("w${widthDp}dp-h${heightDp}dp")
        RuntimeEnvironment.setFontScale(fontScale)
    }

    override fun toString(): String = name

    companion object {
        private const val SMALLEST = 0.85f
        private const val LARGEST = 2.0f

        val all: List<FontScaleCase> =
            listOf(
                FontScaleCase("phone_portrait_85", 411, 891, SMALLEST),
                FontScaleCase("phone_portrait_200", 411, 891, LARGEST),
                FontScaleCase("phone_landscape_85", 891, 411, SMALLEST),
                FontScaleCase("phone_landscape_200", 891, 411, LARGEST),
                FontScaleCase("tablet_85", 1280, 800, SMALLEST),
                FontScaleCase("tablet_200", 1280, 800, LARGEST),
            )
    }
}
