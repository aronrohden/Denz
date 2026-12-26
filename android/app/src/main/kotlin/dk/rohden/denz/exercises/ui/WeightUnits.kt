package dk.rohden.denz.exercises.ui

import android.os.LocaleList
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.units.defaultUnitsFor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal fun UserPreferencesRepository.observeWeightUnit(): Flow<WeightUnit> =
    observe().map { it?.weightUnit ?: defaultUnitsFor(LocaleList.getDefault()[0].country).weightUnit }
