package dk.rohden.denz.portable.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** An app update that adds default items raises this together with the bundle's `defaultsVersion`. */
internal const val DEFAULT_CONTENT_VERSION = 1

/** True when the bundle has a program, which Settings then offers to hide. */
const val DEFAULT_CONTENT_HAS_PROGRAMS = false

private const val BUNDLE_ASSET = "default_content/defaults.denz.json"

/** The default content file this app version ships. */
class DefaultBundle(
    val version: Int,
    val bytes: () -> ByteArray,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(DEFAULT_CONTENT_VERSION, { context.assets.open(BUNDLE_ASSET).use { it.readBytes() } })
}
