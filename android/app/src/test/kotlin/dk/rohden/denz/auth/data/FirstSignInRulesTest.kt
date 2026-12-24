package dk.rohden.denz.auth.data

import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.auth.data.FirstSignInOutcome.AskCloudOrStay
import dk.rohden.denz.auth.data.FirstSignInOutcome.AskUseOtherAccountData
import dk.rohden.denz.auth.data.FirstSignInOutcome.LinkKeepLocal
import dk.rohden.denz.auth.data.FirstSignInOutcome.LinkReplaceLocal
import org.junit.Test

class FirstSignInRulesTest {
    @Test
    fun everyCombinationOfPreviousAccountNewAccountCloudDataAndLocalDataHasItsOutcome() {
        val table =
            listOf(
                row(Previous.NONE, cloud = false, local = false, LinkKeepLocal),
                row(Previous.NONE, cloud = false, local = true, LinkKeepLocal),
                row(Previous.NONE, cloud = true, local = false, LinkReplaceLocal),
                row(Previous.NONE, cloud = true, local = true, AskCloudOrStay),
                row(Previous.SAME, cloud = false, local = false, LinkKeepLocal),
                row(Previous.SAME, cloud = false, local = true, LinkKeepLocal),
                row(Previous.SAME, cloud = true, local = false, LinkKeepLocal),
                row(Previous.SAME, cloud = true, local = true, LinkKeepLocal),
                row(Previous.OTHER, cloud = false, local = false, LinkKeepLocal),
                row(Previous.OTHER, cloud = false, local = true, AskUseOtherAccountData),
                row(Previous.OTHER, cloud = true, local = false, LinkReplaceLocal),
                row(Previous.OTHER, cloud = true, local = true, AskCloudOrStay),
            )
        assertThat(table.map { Triple(it.previous, it.cloud, it.local) }.distinct().size)
            .isEqualTo(Previous.entries.size * 2 * 2)

        for (newAccountId in listOf(ACCOUNT_A, ACCOUNT_B)) {
            for (row in table) {
                val previousAccountId =
                    when (row.previous) {
                        Previous.NONE -> null
                        Previous.SAME -> newAccountId
                        Previous.OTHER -> if (newAccountId == ACCOUNT_A) ACCOUNT_B else ACCOUNT_A
                    }

                val outcome = FirstSignInRules.decide(previousAccountId, newAccountId, row.cloud, row.local)

                assertThat(outcome, "previous=$previousAccountId new=$newAccountId $row").isEqualTo(row.outcome)
            }
        }
    }

    private fun row(
        previous: Previous,
        cloud: Boolean,
        local: Boolean,
        outcome: FirstSignInOutcome,
    ) = Row(previous, cloud, local, outcome)

    private enum class Previous {
        NONE,
        SAME,
        OTHER,
    }

    private data class Row(
        val previous: Previous,
        val cloud: Boolean,
        val local: Boolean,
        val outcome: FirstSignInOutcome,
    )

    private companion object {
        const val ACCOUNT_A = "account-a"
        const val ACCOUNT_B = "account-b"
    }
}
