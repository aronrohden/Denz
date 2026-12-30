package dk.rohden.denz.exercises.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.testing.generatedLibrary
import org.junit.Test

class ExerciseFilterTest {
    @Test
    fun aSearchWithFiltersFindsTheOneMatchAmongAThousandRows() {
        val index = indexLibrary(generatedLibrary(1_000))
        val filters = ExerciseFilters(muscleIds = setOf("chest"), equipmentIds = setOf("barbell"))

        assertThat(index.matching("movement 0999 barbell", filters).rows.size).isEqualTo(1)
    }
}
