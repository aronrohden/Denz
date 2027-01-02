package dk.rohden.denz.screenshot

import org.robolectric.RuntimeEnvironment

enum class Device(
    val widthDp: Int,
    val heightDp: Int,
) {
    Phone(411, 891),
    Tablet(1280, 800),

    /** An unfolded phone, where two panes fit. Only screens with panes are captured on it. */
    Unfolded(840, 900),

    /** A phone on its side, less its system bars. Only Home and the screens of a workout are captured on it. */
    Landscape(891, 363),
}

data class MatrixCase(
    val device: Device,
    val dark: Boolean,
    val fontScale: Float,
) {
    val name: String
        get() = "${device.name.lowercase()}_${if (dark) "dark" else "light"}_${(fontScale * 100).toInt()}"

    fun applyToEnvironment() {
        val night = if (dark) "night" else "notnight"
        RuntimeEnvironment.setQualifiers("w${device.widthDp}dp-h${device.heightDp}dp-$night")
        RuntimeEnvironment.setFontScale(fontScale)
    }

    override fun toString(): String = name

    companion object {
        val all: List<MatrixCase> =
            of(Device.Phone, Device.Tablet)

        fun of(vararg devices: Device): List<MatrixCase> =
            devices.flatMap { device ->
                listOf(false, true).flatMap { dark ->
                    listOf(0.85f, 2.0f).map { fontScale -> MatrixCase(device, dark, fontScale) }
                }
            }
    }
}
