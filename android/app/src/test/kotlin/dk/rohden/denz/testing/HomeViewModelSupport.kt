package dk.rohden.denz.testing

import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.home.ui.HomeStores
import dk.rohden.denz.home.ui.HomeViewModel
import dk.rohden.denz.home.ui.WelcomeActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

internal fun newHomeViewModel(
    stores: HomeStores = FakeHomeStores(welcomeHandled = true),
    scope: CoroutineScope,
): HomeViewModel = HomeViewModel(stores, scope, observationScope = scope)

internal val NoWelcomeActions =
    WelcomeActions(
        onNameChange = { DisplayNameResult.Accepted(null) },
        onWeightUnitSelect = {},
        onDistanceUnitSelect = {},
        onHandled = {},
    )

internal fun newTestScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
