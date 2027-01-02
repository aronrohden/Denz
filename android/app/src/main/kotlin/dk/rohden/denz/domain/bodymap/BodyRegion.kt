package dk.rohden.denz.domain.bodymap

enum class BodyView {
    FRONT,
    BACK,
}

/** How strongly a region is shown, weakest first. */
enum class Emphasis {
    NONE,
    LIGHT,
    MEDIUM,
    STRONG,
}

/** A part of the body map. Each one is the pair of the left and the right side on its view. */
enum class BodyRegion(
    val view: BodyView,
) {
    NECK_FRONT(BodyView.FRONT),
    SIDE_DELTS_FRONT(BodyView.FRONT),
    FRONT_DELTS(BodyView.FRONT),
    CHEST(BodyView.FRONT),
    BICEPS(BodyView.FRONT),
    FOREARMS_FRONT(BodyView.FRONT),
    ABS(BodyView.FRONT),
    OBLIQUES(BodyView.FRONT),
    OUTER_HIPS_FRONT(BodyView.FRONT),
    QUADS(BodyView.FRONT),
    INNER_THIGHS(BodyView.FRONT),
    NECK_BACK(BodyView.BACK),
    TRAPS(BodyView.BACK),
    SIDE_DELTS_BACK(BodyView.BACK),
    REAR_DELTS(BodyView.BACK),
    UPPER_BACK(BodyView.BACK),
    TRICEPS(BodyView.BACK),
    FOREARMS_BACK(BodyView.BACK),
    LATS(BodyView.BACK),
    LOWER_BACK(BodyView.BACK),
    OUTER_HIPS_BACK(BodyView.BACK),
    GLUTES(BodyView.BACK),
    HAMSTRINGS(BodyView.BACK),
    CALVES(BodyView.BACK),
}
