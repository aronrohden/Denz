package dk.rohden.denz.testing

/**
 * The starter items of exercise-master-data D5, which installs from before the full default content already hold.
 * Their keys and values are binding.
 */
internal object StarterFixture {
    val muscleGroups: Map<String, String> =
        mapOf(
            "abs" to "Abs",
            "abductors" to "Abductors",
            "adductors" to "Adductors",
            "biceps" to "Biceps",
            "calves" to "Calves",
            "chest" to "Chest",
            "forearms" to "Forearms",
            "front_delts" to "Front delts",
            "glutes" to "Glutes",
            "hamstrings" to "Hamstrings",
            "lats" to "Lats",
            "lower_back" to "Lower back",
            "neck" to "Neck",
            "obliques" to "Obliques",
            "quads" to "Quads",
            "rear_delts" to "Rear delts",
            "side_delts" to "Side delts",
            "traps" to "Traps",
            "triceps" to "Triceps",
            "upper_back" to "Upper back",
        )

    /** Name, default convention, default increment and whether the name shows. */
    val equipment: Map<String, String> =
        mapOf(
            "barbell" to "Barbell|total_incl_bar|2.5|true",
            "dumbbell" to "Dumbbell|per_hand|2.0|true",
            "kettlebell" to "Kettlebell|single|4.0|true",
            "machine" to "Machine|stack|5.0|true",
            "cable" to "Cable|stack|5.0|true",
            "smith_machine" to "Smith Machine|total_incl_bar|2.5|true",
            "ez_bar" to "EZ Bar|total_incl_bar|2.5|true",
            "trap_bar" to "Trap Bar|total_incl_bar|2.5|true",
            "bodyweight" to "Bodyweight|bodyweight|2.5|false",
            "resistance_band" to "Resistance Band|assisted|null|true",
            "treadmill" to "Treadmill|bodyweight|null|true",
            "exercise_bike" to "Exercise Bike|bodyweight|null|true",
            "rowing_machine" to "Rowing Machine|bodyweight|null|false",
        )

    val variations: Map<String, String> =
        mapOf(
            "close_grip" to "Close-Grip",
            "decline" to "Decline",
            "eccentric" to "Eccentric",
            "incline" to "Incline",
            "neutral_grip" to "Neutral-Grip",
            "paused" to "Paused",
            "reverse_grip" to "Reverse-Grip",
            "seated" to "Seated",
            "single_arm" to "Single-Arm",
            "single_leg" to "Single-Leg",
            "standing" to "Standing",
            "wide_grip" to "Wide-Grip",
        )

    /** Variation, movement, alternate name, tracking type, muscles and `equipment:convention` options in order. */
    val exercises: Map<String, String> =
        mapOf(
            "chest_press" to
                "|Chest Press|Bench Press|reps_weight|chest,triceps,front_delts|" +
                "barbell:total_incl_bar,dumbbell:per_hand,smith_machine:total_incl_bar,machine:stack",
            "incline_chest_press" to
                "incline|Chest Press|Bench Press|reps_weight|chest,front_delts,triceps|" +
                "barbell:total_incl_bar,dumbbell:per_hand,smith_machine:total_incl_bar",
            "back_squat" to
                "|Back Squat||reps_weight|quads,glutes,adductors|" +
                "barbell:total_incl_bar,smith_machine:total_incl_bar",
            "deadlift" to
                "|Deadlift||reps_weight|hamstrings,glutes,lower_back|" +
                "barbell:total_incl_bar,trap_bar:total_incl_bar",
            "overhead_press" to
                "|Overhead Press||reps_weight|front_delts,triceps,side_delts|" +
                "barbell:total_incl_bar,dumbbell:per_hand",
            "pull_up" to
                "|Pull-Up||reps_weight|lats,biceps,upper_back|" +
                "bodyweight:bodyweight,bodyweight:weighted,machine:assisted,resistance_band:assisted",
            "lat_pulldown" to "|Lat Pulldown||reps_weight|lats,biceps,rear_delts|cable:stack,machine:stack",
            "biceps_curl" to
                "|Biceps Curl||reps_weight|biceps,forearms|" +
                "dumbbell:per_hand,barbell:total_incl_bar,ez_bar:total_incl_bar,cable:stack",
            "triceps_pushdown" to "|Triceps Pushdown||reps_weight|triceps|cable:stack",
            "goblet_squat" to "|Goblet Squat||reps_weight|quads,glutes|dumbbell:single,kettlebell:single",
            "calf_raise" to "|Calf Raise||reps_weight|calves|machine:stack,dumbbell:per_hand",
            "push_up" to "|Push-Up||reps_weight|chest,triceps,front_delts|bodyweight:bodyweight,bodyweight:weighted",
            "crunch" to "|Crunch||reps|abs,obliques|bodyweight:bodyweight",
            "plank" to "|Plank||duration|abs,obliques|bodyweight:bodyweight",
            "walking" to "|Walking||distance|calves,glutes|bodyweight:bodyweight,treadmill:bodyweight",
            "running" to
                "|Running||distance_duration|quads,hamstrings,calves|bodyweight:bodyweight,treadmill:bodyweight",
            "rowing" to "|Rowing||distance_duration|upper_back,lats,quads|rowing_machine:bodyweight",
            "farmers_carry" to
                "|Farmer's Carry||weight_distance|forearms,traps,abs|" +
                "dumbbell:per_hand,kettlebell:per_hand,trap_bar:total_incl_bar",
        )
}
