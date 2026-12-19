package dk.rohden.denz.data.user

import dk.rohden.denz.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

class LocalUserInitializer
    @Inject
    constructor(
        @ApplicationScope private val applicationScope: CoroutineScope,
        private val localUserRepository: LocalUserRepository,
    ) {
        fun initialize() {
            applicationScope.launch {
                localUserRepository.ensureLocalUser()
            }
        }
    }
