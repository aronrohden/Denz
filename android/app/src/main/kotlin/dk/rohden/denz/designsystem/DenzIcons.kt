package dk.rohden.denz.designsystem

import androidx.annotation.DrawableRes
import dk.rohden.denz.R

enum class DenzIcons(
    @DrawableRes val drawable: Int,
) {
    NavHome(R.drawable.ic_nav_home),
    NavHomeSelected(R.drawable.ic_nav_home_selected),
    NavPlan(R.drawable.ic_nav_plan),
    NavPlanSelected(R.drawable.ic_nav_plan_selected),
    NavProfile(R.drawable.ic_nav_profile),
    NavProfileSelected(R.drawable.ic_nav_profile_selected),
    Settings(R.drawable.ic_settings),
    NavigateUp(R.drawable.ic_navigate_up),
    StatusRecord(R.drawable.ic_status_record),
    StatusGoalAchieved(R.drawable.ic_status_goal_achieved),
    StatusMissed(R.drawable.ic_status_missed),
    StatusProgress(R.drawable.ic_status_progress),
    MoreOptions(R.drawable.ic_more_options),
    Delete(R.drawable.ic_delete),
    Search(R.drawable.ic_search),
    Sort(R.drawable.ic_sort),
    Person(R.drawable.ic_person),
    Edit(R.drawable.ic_edit),
    LocalOnly(R.drawable.ic_local_only),
    SignedIn(R.drawable.ic_signed_in),
    SignInAgain(R.drawable.ic_sign_in_again),
    AccountBusy(R.drawable.ic_account_busy),
    OpenInBrowser(R.drawable.ic_open_in_browser),
    Warning(R.drawable.ic_warning),
    Add(R.drawable.ic_add),
    Remove(R.drawable.ic_remove),
    Close(R.drawable.ic_close),
    Archived(R.drawable.ic_archived),
    UpdateNeeded(R.drawable.ic_update_needed),
    ExerciseRepsWeight(R.drawable.ic_exercise_reps_weight),
    ExerciseReps(R.drawable.ic_exercise_reps),
    ExerciseDuration(R.drawable.ic_exercise_duration),
    ExerciseDistance(R.drawable.ic_exercise_distance),
    ExerciseDistanceDuration(R.drawable.ic_exercise_distance_duration),
    ExerciseWeightDistance(R.drawable.ic_exercise_weight_distance),
}
