package dk.rohden.denz.auth.data

enum class FirstSignInOutcome {
    LinkKeepLocal,
    LinkReplaceLocal,
    AskCloudOrStay,
    AskUseOtherAccountData,
}

object FirstSignInRules {
    fun decide(
        previousAccountId: String?,
        newAccountId: String,
        hasCloudData: Boolean,
        hasLocalData: Boolean,
    ): FirstSignInOutcome =
        when {
            previousAccountId == newAccountId -> FirstSignInOutcome.LinkKeepLocal
            hasCloudData && hasLocalData -> FirstSignInOutcome.AskCloudOrStay
            hasCloudData -> FirstSignInOutcome.LinkReplaceLocal
            hasLocalData && previousAccountId != null -> FirstSignInOutcome.AskUseOtherAccountData
            else -> FirstSignInOutcome.LinkKeepLocal
        }
}
