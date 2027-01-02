package dk.rohden.denz.domain.bodymap

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import org.junit.Test
import java.io.File

class MuscleRegionsTest {
    private val starterKeys =
        listOf(
            "abs",
            "abductors",
            "adductors",
            "biceps",
            "calves",
            "chest",
            "forearms",
            "front_delts",
            "glutes",
            "hamstrings",
            "lats",
            "lower_back",
            "neck",
            "obliques",
            "quads",
            "rear_delts",
            "side_delts",
            "traps",
            "triceps",
            "upper_back",
        ).map { "muscle.$it" }

    @Test
    fun everyDefaultMuscleGroupHasARegion() {
        val bundled = File("src/main/assets/default_content/defaults.denz.json").readText()
        val bundledKeys = Regex(""""(muscle\.[a-z_]+)"""").findAll(bundled).map { it.groupValues[1] }.toSet()

        assertThat(bundledKeys).containsExactlyInAnyOrder(*starterKeys.toTypedArray())
        assertThat(MuscleRegions.defaultKeys).containsExactlyInAnyOrder(*starterKeys.toTypedArray())
        starterKeys.forEach { assertThat(MuscleRegions.of(it), name = it).isNotEmpty() }
    }

    @Test
    fun everyRegionBelongsToAMuscleGroup() {
        assertThat(MuscleRegions.defaultKeys.flatMap(MuscleRegions::of).toSet())
            .containsExactlyInAnyOrder(*BodyRegion.entries.toTypedArray())
    }

    @Test
    fun chestIsOnTheFrontLatsOnTheBackAndSideDeltsOnBoth() {
        fun views(key: String) = MuscleRegions.of(key).map { it.view }

        assertThat(views("muscle.chest")).containsExactlyInAnyOrder(BodyView.FRONT)
        assertThat(views("muscle.lats")).containsExactlyInAnyOrder(BodyView.BACK)
        assertThat(views("muscle.side_delts")).containsExactlyInAnyOrder(BodyView.FRONT, BodyView.BACK)
    }

    @Test
    fun aGroupWithoutAKnownKeyHasNoRegion() {
        assertThat(MuscleRegions.of(null)).isEmpty()
        assertThat(MuscleRegions.of("muscle.serratus")).isEmpty()
    }

    @Test
    fun levelsGiveEachRegionOfAKeyItsEmphasisAndTheRestNone() {
        val levels =
            BodyMapLevels.from(
                mapOf(
                    "muscle.side_delts" to Emphasis.STRONG,
                    "muscle.triceps" to Emphasis.LIGHT,
                    "muscle.chest" to Emphasis.NONE,
                    "muscle.serratus" to Emphasis.STRONG,
                ),
            )

        assertThat(BodyRegion.entries.associateWith { levels[it] }.filterValues { it != Emphasis.NONE })
            .isEqualTo(
                mapOf(
                    BodyRegion.SIDE_DELTS_FRONT to Emphasis.STRONG,
                    BodyRegion.SIDE_DELTS_BACK to Emphasis.STRONG,
                    BodyRegion.TRICEPS to Emphasis.LIGHT,
                ),
            )
    }

    @Test
    fun aMediumRegionIsKeptAndTheStrongestWinsWhereKeysShareOne() {
        val levels =
            BodyMapLevels.from(
                mapOf("muscle.chest" to Emphasis.MEDIUM, "muscle.abs" to Emphasis.LIGHT),
            )

        assertThat(levels[BodyRegion.CHEST]).isEqualTo(Emphasis.MEDIUM)
        assertThat(levels[BodyRegion.ABS]).isEqualTo(Emphasis.LIGHT)
        assertThat(Emphasis.entries).containsExactly(Emphasis.NONE, Emphasis.LIGHT, Emphasis.MEDIUM, Emphasis.STRONG)
    }

    @Test
    fun theSameLevelsAreEqual() {
        val levels = { BodyMapLevels.from(mapOf("muscle.abs" to Emphasis.LIGHT)) }

        assertThat(levels()).isEqualTo(levels())
    }
}
