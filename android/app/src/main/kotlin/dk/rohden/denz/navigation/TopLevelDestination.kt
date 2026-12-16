package dk.rohden.denz.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons

enum class TopLevelDestination(
    val graph: TopLevelGraph,
    val root: TopLevelRoot,
    @DrawableRes val icon: Int,
    @DrawableRes val selectedIcon: Int,
    @StringRes val label: Int,
) {
    Home(HomeGraph, HomeRoute, DenzIcons.NavHome.drawable, DenzIcons.NavHomeSelected.drawable, R.string.home_title),
    Plan(PlanGraph, PlanRoute, DenzIcons.NavPlan.drawable, DenzIcons.NavPlanSelected.drawable, R.string.plan_title),
    Profile(
        ProfileGraph,
        ProfileRoute,
        DenzIcons.NavProfile.drawable,
        DenzIcons.NavProfileSelected.drawable,
        R.string.profile_title,
    ),
}
