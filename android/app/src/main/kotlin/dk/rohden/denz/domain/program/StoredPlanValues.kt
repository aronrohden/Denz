package dk.rohden.denz.domain.program

import dk.rohden.denz.domain.exercise.COOLDOWN_SECONDS

// Stored and synced values come from anywhere, so they are checked again where they are used.

fun isStoredReps(reps: Int): Boolean = reps in REPS

fun isStoredWeight(kilograms: Double): Boolean = kilograms in 0.0..MAX_WEIGHT_KG

fun isStoredTime(seconds: Double): Boolean = seconds >= SET_TIME_SECONDS.first && seconds <= SET_TIME_SECONDS.last

fun isStoredDistance(metres: Double): Boolean = metres > 0 && metres <= MAX_DISTANCE_M

fun isStoredCooldown(seconds: Double): Boolean = seconds >= COOLDOWN_SECONDS.first && seconds <= COOLDOWN_SECONDS.last
