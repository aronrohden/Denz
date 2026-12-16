package dk.rohden.denz.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import dk.rohden.denz.R

enum class TopLevelDestination(
    val graph: TopLevelGraph,
    val root: TopLevelRoot,
    @DrawableRes val icon: Int,
    @DrawableRes val selectedIcon: Int,
    @StringRes val label: Int,
) {
    Home(HomeGraph, HomeRoute, R.drawable.ic_nav_home, R.drawable.ic_nav_home_selected, R.string.home_title),
    Plan(PlanGraph, PlanRoute, R.drawable.ic_nav_plan, R.drawable.ic_nav_plan_selected, R.string.plan_title),
    Profile(
        ProfileGraph,
        ProfileRoute,
        R.drawable.ic_nav_profile,
        R.drawable.ic_nav_profile_selected,
        R.string.profile_title,
    ),
}
