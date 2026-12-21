package dk.rohden.denz.testing

import dk.rohden.denz.data.device.DevicePreferences
import dk.rohden.denz.data.user.LocalUser
import dk.rohden.denz.data.user.UserPreferences
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.home.ui.HomeStores
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * In-memory stand-ins for the three stores behind Home's welcome card. A store only emits after
 * [emitAll] or its own `emit…` call, so tests can hold one back to prove the card stays hidden.
 */
internal class FakeHomeStores(
    private var displayName: String? = null,
    private var weightUnit: WeightUnit = WeightUnit.KG,
    private var distanceUnit: DistanceUnit = DistanceUnit.KM,
    private var welcomeHandled: Boolean = false,
    emitInitially: Boolean = true,
) : HomeStores {
    private val user = MutableSharedFlow<LocalUser?>(replay = 1)
    private val preferences = MutableSharedFlow<UserPreferences?>(replay = 1)
    private val device = MutableSharedFlow<DevicePreferences>(replay = 1)

    val nameWrites = mutableListOf<String?>()
    val weightWrites = mutableListOf<WeightUnit>()
    val distanceWrites = mutableListOf<DistanceUnit>()
    val handledWrites = mutableListOf<Boolean>()
    var failure: Exception? = null
    var gate: CompletableDeferred<Unit>? = null

    val storedName: String? get() = displayName
    val storedWeightUnit: WeightUnit get() = weightUnit
    val storedDistanceUnit: DistanceUnit get() = distanceUnit
    val storedWelcomeHandled: Boolean get() = welcomeHandled

    init {
        if (emitInitially) emitAll()
    }

    fun emitAll() {
        emitUser()
        emitPreferences()
        emitDevice()
    }

    fun emitUser(stored: LocalUser? = LocalUser("local-user", displayName)) {
        user.tryEmit(stored)
    }

    fun emitPreferences(stored: UserPreferences? = UserPreferences(weightUnit, distanceUnit)) {
        preferences.tryEmit(stored)
    }

    fun emitDevice() {
        device.tryEmit(DevicePreferences(welcomeCardHandled = welcomeHandled))
    }

    fun changeNameElsewhere(name: String?) {
        displayName = name
        emitUser()
    }

    override fun observeUser(): Flow<LocalUser?> = user

    override fun observePreferences(): Flow<UserPreferences?> = preferences

    override fun observeDevice(): Flow<DevicePreferences> = device

    override suspend fun setDisplayName(displayName: String?) {
        nameWrites += displayName
        enter()
        this.displayName = displayName
        emitUser()
    }

    override suspend fun setWeightUnit(weightUnit: WeightUnit) {
        weightWrites += weightUnit
        enter()
        this.weightUnit = weightUnit
        emitPreferences()
    }

    override suspend fun setDistanceUnit(distanceUnit: DistanceUnit) {
        distanceWrites += distanceUnit
        enter()
        this.distanceUnit = distanceUnit
        emitPreferences()
    }

    override suspend fun setWelcomeCardHandled(handled: Boolean) {
        handledWrites += handled
        enter()
        welcomeHandled = handled
        emitDevice()
    }

    private suspend fun enter() {
        gate?.await()
        failure?.let { throw it }
    }
}
