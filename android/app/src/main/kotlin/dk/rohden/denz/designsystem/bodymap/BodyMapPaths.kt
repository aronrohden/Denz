package dk.rohden.denz.designsystem.bodymap

import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.vector.PathParser
import dk.rohden.denz.domain.bodymap.BodyRegion

internal const val VIEW_WIDTH = 100f
internal const val VIEW_HEIGHT = 200f
internal const val VIEW_GAP = 12f

// Own artwork. Each path draws the half left of the middle of one view; the other half is its mirror image.
private const val SILHOUETTE =
    "M50,2 C43,2 40,7 40,14 C40,19 42,23 44.5,26 L44.5,32 C42,35 36,37 30,38 C23,39 19.5,44 19,52 " +
        "C18,60 16,68 15,76 C12,84 10,94 9,106 C7,110 5.5,116 7,121 C8,124 11,123 12,120 C14,116 14,111 14,107 " +
        "C17,98 21,88 23,79 C25,72 27,66 29,58 C31,66 33,74 34,82 C33,88 30,94 30,102 C30,116 32,132 35.5,146 " +
        "C34,152 33,160 35,168 C36,176 38,183 39,189 C37,193 35,196 37,197.5 L45,197.5 C46.5,196 46,193 45.5,189 " +
        "C46.5,180 47.5,170 47,162 C46.5,156 46,152 46.5,147 C48,135 49,118 50,104 Z"

private const val SIDE_DELTS = "M26,40.5 C22.5,42 20.5,46 20.2,52 C20,55 20.2,57 20.8,59 C23,55 24.5,48 26,40.5 Z"
private const val SHOULDER_CAP =
    "M27,40.2 C30,39.2 32.5,39 34,39.3 C32,43 30.5,49 27,56 C25.5,57.5 24,58 22,59 " +
        "C24.5,54 26,47 27,40.2 Z"
private const val UPPER_ARM =
    "M23.5,60.5 C26,61 27,62.5 26.8,65 C26,70 23.5,75 21,77 C18.5,76 17,73 17.3,69 " +
        "C18,64.5 20.5,61.5 23.5,60.5 Z"
private const val FOREARM = "M17,79.5 C20,79.5 22,81 21.5,84 C20,91 16.5,99 13,105 L10.2,105 C10.5,96 12,86 17,79.5 Z"

private val outlines: Map<BodyRegion, String> =
    mapOf(
        BodyRegion.NECK_FRONT to "M45.5,27 C47,28 48,28.5 49.2,28.5 L49.2,36 C47.5,35.5 46,33.5 45.5,32 Z",
        BodyRegion.SIDE_DELTS_FRONT to SIDE_DELTS,
        BodyRegion.SIDE_DELTS_BACK to SIDE_DELTS,
        BodyRegion.FRONT_DELTS to SHOULDER_CAP,
        BodyRegion.REAR_DELTS to SHOULDER_CAP,
        BodyRegion.CHEST to
            "M35.5,40 C40,39.5 46,40.5 49.2,42 L49.2,58 C45,61 39,62 34,60 C31.5,58.8 30,57.5 29,56.5 " +
            "C32,50 33.5,44 35.5,40 Z",
        BodyRegion.BICEPS to UPPER_ARM,
        BodyRegion.TRICEPS to UPPER_ARM,
        BodyRegion.FOREARMS_FRONT to FOREARM,
        BodyRegion.FOREARMS_BACK to FOREARM,
        BodyRegion.ABS to
            "M43,63.5 C45,62.5 47,62.5 49.2,63 L49.2,71.5 L43,71.5 Z " +
            "M43,73 L49.2,73 L49.2,81.5 L43,81.5 Z " +
            "M43,83 L49.2,83 L49.2,97 C46.5,96.5 44,93 43,88 Z",
        BodyRegion.OBLIQUES to "M33,63.5 C36,65 39,66 41.5,66 L41.5,90 C39,88.5 36.5,86 35.8,82 C35,75 34,69 33,63.5 Z",
        BodyRegion.OUTER_HIPS_FRONT to
            "M33.8,89 C35.8,91 37.5,94 38,97 C37,102 34.5,106 31.3,110 C31,103 31.5,95 33.8,89 Z",
        BodyRegion.QUADS to
            "M39.5,98.5 C42,103 43.5,110 44.3,122 C44.5,131 44,139 42,143.5 C40,145 38,144 36.5,142 " +
            "C34,134 32,124 32.3,115 C33.5,108 36.5,103 39.5,98.5 Z",
        BodyRegion.INNER_THIGHS to
            "M43,100.5 C45,102 47.5,104 49,106 C48.6,115 47.8,125 46.5,133 C45.8,122 45,110 43,100.5 Z",
        BodyRegion.NECK_BACK to "M45.5,26.5 C47,27 48,27.2 49.2,27.2 L49.2,33.5 C48,33.5 46.5,33 45.5,32 Z",
        BodyRegion.TRAPS to
            "M45,34.5 C46.5,35.5 48,35.8 49.2,35.8 L49.2,62 C46,55 42,46 34,39.8 C38,38.5 42.5,36.8 45,34.5 Z",
        BodyRegion.UPPER_BACK to
            "M33,42.5 C39,46.5 44,54 47.5,62 C43,62.5 38,61.5 34,59.5 C31.5,58 30,57 29,56.5 " +
            "C31,52 32,47 33,42.5 Z",
        BodyRegion.LATS to
            "M32.5,62 C37,65 42,65.5 48,64.5 C46,72 44,79 42,84.5 C39.5,83 37,79.5 35.5,76 " +
            "C34,71 33,66.5 32.5,62 Z",
        BodyRegion.LOWER_BACK to "M49.2,68 L49.2,91 C46.5,91 44,90 42,88.5 C45,83 47.5,75 49.2,68 Z",
        BodyRegion.OUTER_HIPS_BACK to "M34,87 C36,89 38,90.5 40,91.5 C36.5,94 33,99 30.8,106 C30.8,99 32,92 34,87 Z",
        BodyRegion.GLUTES to
            "M42,93 C45,93 47,94 49.2,95.5 L49.2,109 C46,113.5 40,114.5 35,112 C32.8,108 33,103 35.5,99.5 " +
            "C37.5,96.5 40,94 42,93 Z",
        BodyRegion.HAMSTRINGS to
            "M34,116 C39,118 44,118 48,115 C48,125 46.5,136 45,145 C42.5,142 40,142 37.5,145 " +
            "C35,136 33.5,126 34,116 Z",
        BodyRegion.CALVES to
            "M37,151 C40,149 43,149 45,151 C46.5,157 46.5,165 44,175 C42.5,171 40.5,171 38.5,176 " +
            "C35.5,170 34,159 37,151 Z",
    )

/** The artwork in the units of one view, both sides. */
internal class BodyShapes(
    val silhouette: Path,
    val regions: Map<BodyRegion, Path>,
)

/** Parsed once for the whole app, and then never changed. */
private val shapes: BodyShapes by lazy {
    BodyShapes(
        silhouette = whole(SILHOUETTE, joined = true),
        regions = BodyRegion.entries.associateWith { whole(outlines.getValue(it), joined = false) },
    )
}

/** Call off the main thread to have the artwork ready before it is first drawn. */
fun warmBodyMap() {
    bodyShapes()
}

internal fun bodyShapes(): BodyShapes = shapes

private fun whole(
    half: String,
    joined: Boolean,
): Path {
    val left = PathParser().parsePathString(half).toPath()
    val right =
        Path().apply {
            addPath(left)
            transform(
                Matrix().apply {
                    translate(x = VIEW_WIDTH)
                    scale(x = -1f)
                },
            )
        }
    // The two halves of the silhouette become one outline, without a line down the middle.
    if (joined) return Path.combine(PathOperation.Union, left, right)
    return left.apply { addPath(right) }
}
