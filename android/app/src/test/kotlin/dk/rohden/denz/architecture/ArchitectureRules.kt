package dk.rohden.denz.architecture

import com.lemonappdev.konsist.api.container.KoScope
import com.lemonappdev.konsist.api.declaration.KoClassDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoPropertyDeclaration
import dk.rohden.denz.data.sync.SyncEntityType
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.data.sync.nonSyncedTables

private const val ROOT_PACKAGE = "dk.rohden.denz"
private const val DESIGNSYSTEM_PACKAGE = "$ROOT_PACKAGE.designsystem"
private const val THEME_PACKAGE = "$DESIGNSYSTEM_PACKAGE.theme"
private const val DOMAIN_PACKAGE = "$ROOT_PACKAGE.domain"
private const val DATA_PACKAGE = "$ROOT_PACKAGE.data"

private const val ICON_REGISTRY_FILE = "DenzIcons"

private val drawableReference = Regex("""\bR\.drawable\.""")
private val rootPackageFiles = setOf("DenzApplication", "MainActivity", "StrictModeSetup", "StrictModeClassification")
private val allowedSubPackage =
    Regex(
        """^$ROOT_PACKAGE\.((navigation|designsystem)(\.\w+)*|""" +
            """domain(\.\w+)+|di|data(\.\w+)+|[a-z]+\.(ui|data)(\.\w+)*|notifications(\.\w+)*)$""",
    )
private val featurePackage =
    Regex("""^$ROOT_PACKAGE\.(?!navigation\.|designsystem\.|domain\.)([a-z]+)\.(ui|data)(\.|$)""")
private val uiPackage = Regex("""^$ROOT_PACKAGE\.[a-z]+\.ui(\.|$)""")
private val dataPackage = Regex("""^$ROOT_PACKAGE\.[a-z]+\.data(\.|$)""")
private val workoutPackage = Regex("""^$ROOT_PACKAGE\.(domain\.workout|data\.workout|workout|logdetail)(\.|$)""")
private val sharedDataPackage = Regex("""^$DATA_PACKAGE(\.|$)""")

private const val AUTH_PACKAGE = "$ROOT_PACKAGE.auth"
private const val PROFILE_UI_PACKAGE = "$ROOT_PACKAGE.profile.ui"
private const val SYNC_DATA_PACKAGE = "$ROOT_PACKAGE.sync.data"
private const val ACCOUNT_UI_PACKAGE = "$ROOT_PACKAGE.account.ui"
private const val ACCOUNT_DATA_PACKAGE = "$ROOT_PACKAGE.account.data"
private const val GENERATED_API_PACKAGE = "$DATA_PACKAGE.api"

private val usersOfRecordUi =
    setOf("$ROOT_PACKAGE.workout.ui", "$ROOT_PACKAGE.summary.ui", "$ROOT_PACKAGE.progress.ui")

private const val RECORDS_DOMAIN_PACKAGE = "$DOMAIN_PACKAGE.records"
private const val RECORDS_DATA_PACKAGE = "$DATA_PACKAGE.records"
private val pureRecordPackages = setOf(RECORDS_DOMAIN_PACKAGE, "$DOMAIN_PACKAGE.comparison")
private val importsOfRecordRules = listOf("java.time.", "kotlin.", "$DOMAIN_PACKAGE.")
private val packagesThatShowRecords =
    setOf(
        RECORDS_DOMAIN_PACKAGE,
        RECORDS_DATA_PACKAGE,
        "$DATA_PACKAGE.summary",
        "$ROOT_PACKAGE.records.ui",
        "$ROOT_PACKAGE.summary.ui",
    )

private val recordTable = Regex("""(^|_)(records?|pbs?)(_|$)""")

private val syncApiName = Regex("""\bSyncApi\b""")
private val deletionApiName = Regex("""\bAccountDeletionApi(?:Factory)?\b""")
private val workManagerName = Regex("""\bandroidx\.(?:hilt\.)?work\.[\w.*]+""")

// What Android and WorkManager read from the application class.
private val workNamesOfTheApplication = setOf("androidx.work.Configuration", "androidx.hilt.work.HiltWorkerFactory")

private const val ROW_STORE_FILE = "SyncRowStore"
private val roomQuery = Regex("""@Query\s*\(\s*(?:"{3}[\s\S]*?"{3}|"(?:\\.|[^"\\])*")\s*,?\s*\)""")

// SQL that names a registered table, as a word or through the table name of a registry entry.
private val sqlOnARegisteredTable =
    SyncRegistry().types.joinToString("|") { it.table }.let { tables ->
        Regex(
            """\b(?:FROM|INTO|UPDATE|JOIN|TABLE)\s+[`"]?(?:(?:$tables)\b|\$\{[\w.]*\btable\})""",
            RegexOption.IGNORE_CASE,
        )
    }

private const val GYM_DATA_PACKAGE = "$DATA_PACKAGE.gym"
private const val GYM_DOMAIN_PACKAGE = "$DOMAIN_PACKAGE.gym"
private val importsOfPureRules = listOf("java.", "kotlin.", "$DOMAIN_PACKAGE.")

private const val TIMER_DOMAIN_PACKAGE = "$DOMAIN_PACKAGE.timer"
private val timerSystemTime =
    Regex("""\b(?:Instant\.now|LocalDate\.now|ZoneId\.systemDefault)\s*\(""")

private const val NOTIFICATIONS_PACKAGE = "$ROOT_PACKAGE.notifications"
private const val TIMER_DATA_PACKAGE = "$DATA_PACKAGE.timer"
private const val BODY_DATA_PACKAGE = "$DATA_PACKAGE.body"
private const val REMINDERS_PACKAGE = "$NOTIFICATIONS_PACKAGE.reminders"
private const val PENDING_INTENTS_FILE = "DenzPendingIntents"
private val systemSchedulingName = Regex("""\b(?:NotificationManager|NotificationManagerCompat|AlarmManager)\b""")
private val posterName = Regex("""\bNotificationPoster\b""")
private val pendingIntentCreation = Regex("""\bPendingIntent\s*\.\s*get\w+\s*\(|\bgetPendingIntent\s*\(""")
private val pureNotificationRules = setOf("ReminderRules", "PinnedCardRules")

private const val PROGRAM_DATA_PACKAGE = "$DATA_PACKAGE.program"
private const val PROGRAM_DOMAIN_PACKAGE = "$DOMAIN_PACKAGE.program"
private const val SCHEDULE_DATA_PACKAGE = "$DATA_PACKAGE.schedule"
private const val SCHEDULE_DOMAIN_PACKAGE = "$DOMAIN_PACKAGE.schedule"
private const val SCHEDULE_WRITER_FILE = "ScheduleWriter"
private const val RECOVERY_DOMAIN_PACKAGE = "$DOMAIN_PACKAGE.recovery"
private const val RECOVERY_DATA_PACKAGE = "$DATA_PACKAGE.recovery"
private const val RECOVERY_UI_PACKAGE = "$ROOT_PACKAGE.recovery.ui"
private const val PLAN_WRITER_FILE = "PlanWriter"

private val programDaoName = Regex("""\b(?:programDao|planDao|ProgramDao|PlanDao)\b""")
private val scheduleDaoName = Regex("""\b(?:programRunDao|scheduleDecisionDao|ProgramRunDao|ScheduleDecisionDao)\b""")
private val daoWrite = Regex("""\.\s*(?:insert|update)\w*\(""")
private val scheduleSystemTime = Regex("""\b(?:LocalDate\.now\s*\(|ZoneId\.systemDefault\s*\()""")

// A removal statement, or an annotation, on the rows of a gym that live and die with it.
private val childRowDeletion =
    Regex(
        """@Delete\b|\bDELETE\s+FROM\s+gym_(?:equipment|plate)\b|""" +
            """\bUPDATE\s+gym_(?:equipment|plate)\s+SET\b[^"]*\bdeleted_at\s*=""",
        RegexOption.IGNORE_CASE,
    )

private const val DEFAULT_IDS_FILE = "DefaultIds"
private val nameBasedUuid = Regex("""\bnameUUIDFromBytes\b|"SHA-?1"""")

private val defaultIdsName = Regex("""\bDefaultIds\b""")

// Sync asks for the account it works for and its tokens.
private val accountImportsOfSync = listOf("$AUTH_PACKAGE.data.AccountRepository", "$AUTH_PACKAGE.data.AccountState")

// Profile hosts the account section and the sync status.
private val featuresHostedByProfile = listOf("auth", "sync")

// Profile hosts the account section.
private val accountImportsOfProfile = listOf("$AUTH_PACKAGE.ui.") + accountImportsOfSync

private val userFacingLiteral = Regex("""\bText\(\s*(text\s*=\s*)?"|\b(contentDescription|label)\s*=\s*"""")
private val dynamicColourCall = Regex("""\bdynamic(Light|Dark)ColorScheme\s*\(""")
private val colourLiteral = Regex("""\bColor\(\s*0[xX]|\bColor\.(parseColor|rgb|argb)\b""")
private val experimentalMaterialOptIn = Regex("""@(file:)?OptIn\([^)]*Experimental(Material|Material3\w*)Api""")
private val blockingCall = Regex("""\brunBlocking\b|\bDispatchers\.IO\b""")
private val inferredStateFlow = Regex("""=[^=]*\.(asStateFlow|stateIn)\(""")
private val inferredMutableFlow = Regex("""=\s*Mutable\w*(<[^(]*>)?\(""")
private val explicitColumnInfo = Regex("""@ColumnInfo\s*\([^)]*\bname\s*=\s*"[^"]+"[^)]*\)""")
private val entityTable = Regex("""@Entity\s*\(\s*tableName\s*=\s*"([^"]+)"""")
private val queryMethod =
    Regex("""@Query\s*\(\s*(?:"{3}([\s\S]*?)"{3}|"([^"]+)")\s*,?\s*\)\s*(?:suspend\s+)?fun\s+(\w+)""")
private val deletedRowFilter = Regex("""\bdeleted_at\s+IS\s+NULL\b""", RegexOption.IGNORE_CASE)
private val forbiddenTimeOrIdCall =
    Regex(
        """\bInstant\.now\s*\(|\bSystem\.currentTimeMillis\s*\(|\bClock\.system\w*\s*\(|""" +
            """\bLocalDate\.now\s*\(\s*\)|\bZonedDateTime\.now\s*\(\s*\)|\bUUID\.randomUUID\s*\(""",
    )
private val loggingCall =
    Regex(
        """\bLog\s*\.\s*(?:v|d|i|w|e|wtf)\s*\(|\bSystem\s*\.\s*(?:out|err)\b|""" +
            """\bprintln\s*\(|\bTimber\s*\.\s*\w+\s*\(|\bLogger\s*\.\s*\w+\s*\(""",
    )

private const val MSAL_CLIENT_FILE = "MsalAuthClient"

// The configuration of MSAL's logger and the one forwarder that drops messages with personal data.
private val msalLogForwarding =
    Regex(
        """Logger\.getInstance\(\)\.(setEnableLogcatLog\(false\)|setEnablePII\(false\)|""" +
            """removeExternalLogger\(\)|setExternalLogger\b)|""" +
            """if \(forwardsMsalLog\(BuildConfig\.DEBUG, containsPii\)\) Log\.e\(LOG_TAG, message\.orEmpty\(\)\)""",
    )

// At the start of its line, so that a commented-out call does not count.
private val signInPrompt = Regex("""(?m)^\s*\.withPrompt\(Prompt\.LOGIN\)""")

private val elapsedTimeMeasurement =
    Regex(
        """\b(?:measureTime|measureTimedValue|measureTimeMillis|measureNanoTime|""" +
            """System\s*\.\s*nanoTime|TimeSource\s*\.\s*Monotonic)\b""",
    )
private val stringsAndComments = Regex(""""{3}[\s\S]*?"{3}|"(?:\\.|[^"\\\n])*"|//[^\n]*|/\*[\s\S]*?\*/""")

private val KoFileDeclaration.packageName: String get() = packagee?.name.orEmpty()

private val KoClassDeclaration.packageName: String get() = packagee?.name.orEmpty()

fun packageLayoutViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.hasAllowedPackage() }
        .map { "${it.path}: expected navigation, designsystem, domain.* or <feature>.ui/.data under $ROOT_PACKAGE" }

private fun KoFileDeclaration.hasAllowedPackage(): Boolean =
    if (packageName == ROOT_PACKAGE) name in rootPackageFiles else allowedSubPackage.matches(packageName)

fun domainPurityViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.packageName.startsWith(DOMAIN_PACKAGE) }
        .filter { file -> file.imports.any { isForbiddenInDomain(it.name) } }
        .map { "${it.path}: domain must not depend on Android, AndroidX, Compose or app packages outside domain" }

fun recoveryArchitectureViolations(scope: KoScope): List<String> {
    val recoveryPackages =
        mapOf(
            "RecoveryInputs" to RECOVERY_DOMAIN_PACKAGE,
            "RecoveryReport" to RECOVERY_DOMAIN_PACKAGE,
            "PlanRecoveryChecker" to RECOVERY_DOMAIN_PACKAGE,
            "Moment" to RECOVERY_DOMAIN_PACKAGE,
            "TimedRecoveryChecker" to RECOVERY_DOMAIN_PACKAGE,
            "RecoveryExecutionCheck" to RECOVERY_DOMAIN_PACKAGE,
            "SequenceCompiler" to RECOVERY_DOMAIN_PACKAGE,
            "RecoveryInputsReader" to RECOVERY_DATA_PACKAGE,
            "ProjectedSessionsSource" to RECOVERY_DATA_PACKAGE,
            "CrossProgramFindings" to RECOVERY_DATA_PACKAGE,
            "RecoveryPillMapper" to RECOVERY_UI_PACKAGE,
            "RecoveryWarningPill" to RECOVERY_UI_PACKAGE,
            "RecoveryEvaluator" to "$ROOT_PACKAGE.programs.ui",
        )
    val layout =
        scope.files
            .filter { it.name in recoveryPackages }
            .filter { it.packageName != recoveryPackages[it.name] }
            .map { "${it.path}: ${it.name} belongs in ${recoveryPackages[it.name]}" }
    val domainPurity =
        scope.files
            .filter { it.packageName == RECOVERY_DOMAIN_PACKAGE }
            .filter { file ->
                file.imports.any { import ->
                    val name = import.name
                    !name.startsWith("java.") && !name.startsWith("kotlin.") && !name.startsWith("$DOMAIN_PACKAGE.")
                }
            }.map { "${it.path}: domain.recovery may import only domain, Kotlin and JDK APIs" }
    val recoveryUiStorage =
        scope.files
            .filter { it.packageName == RECOVERY_UI_PACKAGE }
            .filter { file ->
                file.imports.any {
                    it.name.startsWith("androidx.room.") ||
                        it.name.substringAfterLast('.').let { name -> name.endsWith("Dao") || name.endsWith("Entity") }
                }
            }.map { "${it.path}: recovery.ui must not import Room, DAOs or entities" }
    val evaluatorUsage =
        scope.files
            .filter { Regex("\\bRecoveryEvaluator\\b").containsMatchIn(it.text) }
            .filterNot {
                it.name in setOf("RecoveryEvaluator", "ProgramEditorViewModel") ||
                    it.packageName == RECOVERY_DATA_PACKAGE
            }.map { "${it.path}: RecoveryEvaluator may be used only by ViewModels and data.recovery" }
    return layout + domainPurity + recoveryUiStorage + evaluatorUsage
}

private fun isForbiddenInDomain(import: String): Boolean =
    import.startsWith("android.") ||
        import.startsWith("androidx.") ||
        (import.startsWith("$ROOT_PACKAGE.") && !import.startsWith("$DOMAIN_PACKAGE."))

fun layerDirectionViolations(scope: KoScope): List<String> =
    scope.files.flatMap { file ->
        val imports = file.imports.map { it.name }
        val ownFeature = featurePackage.find(file.packageName)?.groupValues?.get(1)
        val importedUiFeatures =
            imports
                .mapNotNull { featurePackage.find(it)?.groupValues }
                .filter { it[2] == "ui" }
                .map { it[1] }
        buildList {
            if (file.packageName.startsWith(DESIGNSYSTEM_PACKAGE) && imports.any(featurePackage::containsMatchIn)) {
                add("designsystem must not depend on a feature package")
            }
            if (dataPackage.containsMatchIn(file.packageName) && importedUiFeatures.isNotEmpty()) {
                add("a feature data package must not import a ui package")
            }
            val hosted = if (file.packageName == PROFILE_UI_PACKAGE) featuresHostedByProfile else emptyList()
            val sharedRecords = if (file.packageName in usersOfRecordUi) listOf("records") else emptyList()
            val allowedUi =
                setOfNotNull(ownFeature) + hosted + sharedRecords + setOf("recovery", "schedule", "notifications")
            if (ownFeature != null && importedUiFeatures.any { it !in allowedUi }) {
                add("a feature must not import another feature's ui")
            }
        }.map { "${file.path}: $it" }
    }

/**
 * Only the auth feature, Hilt and the root wiring know accounts; account deletion works with them, and Profile and sync
 * data see a part of it only.
 */
fun accountBoundaryViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.knowsAccounts() }
        .filter { file ->
            val allowed =
                when (file.packageName) {
                    PROFILE_UI_PACKAGE -> accountImportsOfProfile
                    SYNC_DATA_PACKAGE -> accountImportsOfSync
                    ACCOUNT_UI_PACKAGE, ACCOUNT_DATA_PACKAGE -> listOf("$AUTH_PACKAGE.data.")
                    else -> emptyList()
                }
            file.imports
                .map { it.name }
                .filter { it.startsWith("$AUTH_PACKAGE.") }
                .any { !it.isOneOf(allowed) }
        }.map { "${it.path}: only account deletion, profile.ui and sync.data may use auth, each its own parts" }

private fun KoFileDeclaration.knowsAccounts(): Boolean =
    packageName == ROOT_PACKAGE || packageName == "$ROOT_PACKAGE.di" || packageName.startsWith("$AUTH_PACKAGE.")

private fun String.isOneOf(imports: List<String>): Boolean =
    imports.any { this == it || startsWith(if (it.endsWith('.')) it else "$it.") }

fun dataPurityViolations(scope: KoScope): List<String> =
    scope.files
        .filter { sharedDataPackage.containsMatchIn(it.packageName) || dataPackage.containsMatchIn(it.packageName) }
        .filter { file ->
            file.imports.any { it.name.startsWith("androidx.compose.") || it.name.contains(".ui.") }
        }.map { "${it.path}: data packages must not depend on ui or Compose" }

fun uiStorageViolations(scope: KoScope): List<String> =
    scope.files
        .filter { uiPackage.containsMatchIn(it.packageName) }
        .filter { file ->
            file.imports.any {
                it.name.startsWith("androidx.room.") ||
                    it.name.substringAfterLast('.').let { importedName ->
                        importedName.endsWith("Dao") || importedName.endsWith("Entity")
                    }
            } ||
                Regex("""\b(?:androidx\.room\.)?\w+(?:Dao|Entity)\b""").containsMatchIn(file.text)
        }.map { "${it.path}: ui packages must use repositories, not Room, DAOs or entities" }

fun directClockOrUuidViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.packageName == "$ROOT_PACKAGE.di" }
        .filter { forbiddenTimeOrIdCall.containsMatchIn(it.text) }
        .map { "${it.path}: use the injected clock or id generator from di" }

fun loggingViolations(scope: KoScope): List<String> =
    scope.files
        .filter { file ->
            sharedDataPackage.containsMatchIn(file.packageName) ||
                file.handlesDenzFiles() ||
                file.handlesWorkouts() ||
                file.isNotificationCode() ||
                file.packageName in packagesThatShowRecords ||
                file.packageName in
                setOf(
                    "$ROOT_PACKAGE.home.ui",
                    "$ROOT_PACKAGE.profile.ui",
                    "$ROOT_PACKAGE.settings.ui",
                    "$ROOT_PACKAGE.plan.ui",
                    "$ROOT_PACKAGE.exercises.ui",
                    "$ROOT_PACKAGE.gyms.ui",
                    "$ROOT_PACKAGE.programs.ui",
                    "$ROOT_PACKAGE.progress.ui",
                )
        }.filter { file ->
            loggingCall.containsMatchIn(file.text) ||
                file.imports.any { it.name == "android.util.Log" || it.name.startsWith("org.slf4j.") }
        }.map { "${it.path}: logging is forbidden for local data and these ui packages" }

/** Workout names, exercises, values and notes must never reach a system log. */
private fun KoFileDeclaration.handlesWorkouts(): Boolean =
    workoutPackage.containsMatchIn(packageName) ||
        imports.any { workoutPackage.containsMatchIn(it.name) }

/** Auth code handles tokens and email addresses, so it logs nothing but MSAL's own messages without them. */
fun authLoggingViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.packageName.startsWith("$AUTH_PACKAGE.") }
        .filter { file ->
            val forwardsMsal = file.name == MSAL_CLIENT_FILE
            val code = if (forwardsMsal) msalLogForwarding.replace(file.text, "") else file.text
            loggingCall.containsMatchIn(code) ||
                code.contains("printStackTrace") ||
                file.imports.any {
                    it.name.startsWith("org.slf4j.") || (!forwardsMsal && it.name == "android.util.Log")
                }
        }.map { "${it.path}: auth code must not log, it could put a token, email or passcode in a log" }

/** Without the prompt the browser session of another person could be signed in without asking. */
fun signInPromptViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.name == MSAL_CLIENT_FILE && !signInPrompt.containsMatchIn(it.text) }
        .map { "${it.path}: interactive sign-in must use .withPrompt(Prompt.LOGIN)" }

private val replaceableByFakes =
    listOf(
        "AuthClient",
        "AccountApi",
        "AccountApiFactory",
        "SyncApi",
        "SyncApiFactory",
        "AccountDeletionApi",
        "AccountDeletionApiFactory",
    )
private val realImplementations =
    setOf(MSAL_CLIENT_FILE, "HttpAccountApiFactory", "HttpSyncApiFactory", "HttpAccountDeletionApiFactory")

/** A stand-in for sign-in or the Denz API belongs to src/e2e, which no shipped build type compiles. */
fun fakeSignInViolations(scope: KoScope): List<String> =
    (scope.classes(includeNested = true) + scope.objects(includeNested = true))
        .filterNot { "/src/e2e/" in it.path.replace('\\', '/') }
        .filter { declaration ->
            declaration.name.startsWith("Fake") ||
                (
                    declaration.name !in realImplementations &&
                        replaceableByFakes.any { declaration.hasParentWithName(it) }
                )
        }.map { "${it.location}: ${it.name} stands in for sign-in, it must live in src/e2e" }

fun syncedQueryViolations(scope: KoScope): List<String> {
    val tableNames =
        scope.files
            .flatMap { entityTable.findAll(it.text).map { match -> match.groupValues[1] } }
            .toSet() - nonSyncedTables
    if (tableNames.isEmpty()) return emptyList()

    return scope.files.flatMap { file ->
        queryMethod.findAll(file.text).mapNotNull { match ->
            val query = match.groupValues[1] + match.groupValues[2]
            val method = match.groupValues[3]
            val namesSyncedTable =
                tableNames.any { table ->
                    Regex("""\b${Regex.escape(table)}\b""").containsMatchIn(query)
                }
            if (namesSyncedTable && !deletedRowFilter.containsMatchIn(query) && !method.endsWith("IncludingDeleted")) {
                "${file.path}: $method must hide tombstones or end in IncludingDeleted"
            } else {
                null
            }
        }
    }
}

fun hiltModuleLocationViolations(scope: KoScope): List<String> =
    scope
        .classes(includeNested = true)
        .filter { it.hasAnnotationWithName("Module") && it.packageName != "$ROOT_PACKAGE.di" }
        .map { "${it.location}: Hilt modules must live in dk.rohden.denz.di" }

fun entityColumnInfoViolations(scope: KoScope): List<String> =
    scope
        .classes(includeNested = true)
        .filter { it.name.endsWith("Entity") && sharedDataPackage.containsMatchIn(it.packageName) }
        .flatMap { entity ->
            entity.primaryConstructor
                ?.parameters
                .orEmpty()
                .filterNot { explicitColumnInfo.containsMatchIn(it.text) }
                .map { "${entity.location}: ${entity.name}.${it.name} must declare an explicit @ColumnInfo name" }
        }

fun viewModelViolations(scope: KoScope): List<String> =
    scope
        .classes(includeNested = true)
        .filter { it.name.endsWith("ViewModel") }
        .flatMap { viewModel ->
            buildList {
                if (!uiPackage.containsMatchIn(viewModel.packageName)) add("must live in a ui package")
                if (!viewModel.hasParentWithName("ViewModel")) add("must extend the AndroidX ViewModel")
                if (!viewModel.exposesPublicStateFlowNamedUiState()) add("must expose a public StateFlow named uiState")
                if (viewModel.exposesPublicMutableFlow()) add("must not expose public mutable flows")
                if (
                    viewModel.primaryConstructor
                        ?.parameters
                        .orEmpty()
                        .isNotEmpty() &&
                    !viewModel.hasAnnotationWithName("HiltViewModel")
                ) {
                    add("with injected constructor parameters must use @HiltViewModel")
                }
            }.map { "${viewModel.location}: ${viewModel.name} $it" }
        }

private fun KoClassDeclaration.exposesPublicStateFlowNamedUiState(): Boolean =
    properties().any { it.hasPublicOrDefaultModifier && it.name == "uiState" && it.isStateFlow() }

private fun KoClassDeclaration.exposesPublicMutableFlow(): Boolean =
    properties().any { it.hasPublicOrDefaultModifier && it.isMutableFlow() }

private fun KoPropertyDeclaration.isMutableFlow(): Boolean =
    type?.let { it.name.startsWith("Mutable") } ?: inferredMutableFlow.containsMatchIn(text)

private fun KoPropertyDeclaration.isStateFlow(): Boolean =
    type?.let { it.name.startsWith("StateFlow<") } ?: inferredStateFlow.containsMatchIn(text)

fun uiStateViolations(scope: KoScope): List<String> =
    scope
        .classes(includeNested = true)
        .filter { it.name.endsWith("UiState") }
        .filter { uiState ->
            !uiState.hasDataModifier ||
                uiState.primaryConstructor
                    ?.parameters
                    .orEmpty()
                    .any { it.isVar } ||
                uiState.properties().any { it.isVar }
        }.map { "${it.location}: ${it.name} must be a data class with only val properties" }

fun blockingIoInUiViolations(scope: KoScope): List<String> =
    scope.files
        .filter { uiPackage.containsMatchIn(it.packageName) }
        .filter { file -> blockingCall.containsMatchIn(file.text) || file.imports.any { isForbiddenInUi(it.name) } }
        .map { "${it.path}: blocking or I/O work is forbidden in ui packages" }

private fun isForbiddenInUi(import: String): Boolean =
    import == "java.io.File" || import.startsWith("java.net.") || import.startsWith("androidx.room.")

fun dynamicColourViolations(scope: KoScope): List<String> =
    scope.files
        .filter { dynamicColourCall.containsMatchIn(it.text) }
        .map { "${it.path}: dynamic colour is disabled, use the brand colour scheme" }

fun colourLiteralViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.packageName.startsWith(THEME_PACKAGE) }
        .filter { colourLiteral.containsMatchIn(it.text) }
        .map { "${it.path}: colour literal outside the designsystem theme, use a theme colour" }

fun materialIconsViolations(scope: KoScope): List<String> =
    scope.files
        .filter { file -> file.imports.any { it.name.startsWith("androidx.compose.material.icons") } }
        .map { "${it.path}: material-icons packages are forbidden, use DenzIcons drawables" }

fun drawableReferenceViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.name == ICON_REGISTRY_FILE }
        .filter { drawableReference.containsMatchIn(it.text) }
        .map { "${it.path}: drawables are only referenced from the icon registry, use DenzIcons" }

fun experimentalOptInViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.packageName.startsWith(DESIGNSYSTEM_PACKAGE) }
        .filter { experimentalMaterialOptIn.containsMatchIn(it.text) }
        .map { "${it.path}: experimental Material 3 opt-in is only allowed in designsystem" }

fun hardCodedTextViolations(scope: KoScope): List<String> =
    scope
        .functions(includeNested = true, includeLocal = true)
        .filterNot { it.hasAnnotationWithName("Preview") }
        .filter { userFacingLiteral.containsMatchIn(it.text) }
        .map { "${it.location}: user-facing text literal in ${it.name}, use a string resource" }
        .distinct()

/** One sync path: only sync data calls the sync endpoints; Hilt binds them. */
fun syncApiViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.packageName in setOf(SYNC_DATA_PACKAGE, "$ROOT_PACKAGE.di", GENERATED_API_PACKAGE) }
        .filter { syncApiName.containsMatchIn(it.text) }
        .map { "${it.path}: only sync.data may use SyncApi" }

/** Nothing else deletes an account by accident: only account data calls the deletion operation; Hilt binds it. */
fun deletionApiViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.packageName in setOf(ACCOUNT_DATA_PACKAGE, "$ROOT_PACKAGE.di", GENERATED_API_PACKAGE) }
        .filter { deletionApiName.containsMatchIn(it.text) }
        .map { "${it.path}: only account.data may use AccountDeletionApi" }

/** WorkManager is used by sync data, account deletion and reminders, and configured by the application class. */
fun workManagerViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.packageName in setOf(SYNC_DATA_PACKAGE, ACCOUNT_DATA_PACKAGE, REMINDERS_PACKAGE) }
        .filter { file ->
            val allowed =
                if (file.packageName == ROOT_PACKAGE && file.name == "DenzApplication") {
                    workNamesOfTheApplication
                } else {
                    emptySet()
                }
            workManagerName.findAll(file.text).any { it.value !in allowed }
        }.map { "${it.path}: only sync.data, account.data and notifications.reminders may use WorkManager" }

/** Tombstone-aware access to synced tables stays in one place; DAO queries have their own rule. */
fun rawSqlViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.name == ROW_STORE_FILE && it.packageName == "$DATA_PACKAGE.sync" }
        .filter { sqlOnARegisteredTable.containsMatchIn(roomQuery.replace(it.text, "")) }
        .map { "${it.path}: raw SQL on a synced table belongs in data.sync.SyncRowStore" }

/** One identity rule for default content. */
fun nameBasedUuidViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.name == DEFAULT_IDS_FILE && it.packageName == "$DATA_PACKAGE.sync" }
        .filter { nameBasedUuid.containsMatchIn(it.text) }
        .map { "${it.path}: only data.sync.DefaultIds creates name-based ids" }

private val packagesThatDeriveIds =
    setOf(
        "$ROOT_PACKAGE.portable.data",
        "$DATA_PACKAGE.sync",
        "$DATA_PACKAGE.workout",
        GYM_DATA_PACKAGE,
        PROGRAM_DATA_PACKAGE,
    )

/** Name-based ids go to default content and shared rows only, so that nothing else takes such an identity. */
fun defaultIdsCallerViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.packageName in packagesThatDeriveIds }
        .filter { defaultIdsName.containsMatchIn(it.text) }
        .map { "${it.path}: only portable.data, data.gym, data.program and data.workout use DefaultIds" }

private val movementAccess = Regex("""\.movement\b""")

// Where the parts of a name may be read; everything else shows the generated name.
private val packagesThatReadMovements =
    setOf(
        "$DATA_PACKAGE.masterdata",
        "$DOMAIN_PACKAGE.exercise",
        "$DOMAIN_PACKAGE.portable",
        "$ROOT_PACKAGE.exercises.ui",
        "$ROOT_PACKAGE.portable.data",
        "$ROOT_PACKAGE.portable.ui",
    )

/** One name everywhere: only `ExerciseNames` and the code that gives it the parts read a movement. */
fun movementViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.packageName in packagesThatReadMovements }
        .filter { movementAccess.containsMatchIn(it.text) }
        .map { "${it.path}: show the generated ExerciseName, never put a name together from the movement" }

/** Sync handles the user's values and tokens, so it logs nothing. */
fun syncLoggingViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.packageName.startsWith("$ROOT_PACKAGE.sync.") }
        .filter { file ->
            loggingCall.containsMatchIn(file.text) ||
                file.text.contains("printStackTrace") ||
                file.imports.any { it.name == "android.util.Log" || it.name.startsWith("org.slf4j.") }
        }.map { "${it.path}: sync must not log, it could put a value or token in a log" }

private const val PORTABLE_DOMAIN_PACKAGE = "$DOMAIN_PACKAGE.portable"
private const val PORTABLE_PACKAGE = "$ROOT_PACKAGE.portable"
private const val PORTABLE_JSON_FILE = "PortableJson"
private const val PORTABLE_READER_FILE = "PortableReader"

// The share target of the journeys copies a file the app shared, and reads nothing into the app.
private const val E2E_SHARE_TARGET = "/src/e2e/kotlin/dk/rohden/denz/portable/data/SaveToDeviceActivity.kt"

// The only code that writes files, each under a name the app chose.
private val portableFileStores = setOf("ImportCache", "ShareFileStore")
private val jsonConfiguration = Regex("""\bJson\s*[({.]""")
private val fileConstruction = Regex("""\bFile\s*\(|\bFile\.createTempFile\b""")
private val streamOpening = Regex("""\bopenInputStream\b""")
private val untypedJson =
    Regex("""\bJson(Element|Object|Array|Primitive|ContentPolymorphicSerializer|ClassDiscriminator)\b|@Polymorphic\b""")

private fun KoFileDeclaration.handlesDenzFiles(): Boolean =
    packageName == PORTABLE_DOMAIN_PACKAGE || packageName.startsWith("$PORTABLE_PACKAGE.")

/** One strict configuration reads and writes Denz files. */
fun portableJsonViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.handlesDenzFiles() && it.name != PORTABLE_JSON_FILE }
        .filter { jsonConfiguration.containsMatchIn(it.text) }
        .map { "${it.path}: Denz files are read and written through PortableJson" }

/** No path is ever built from a file or a provider. */
fun portableFileViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.handlesDenzFiles() && it.name !in portableFileStores }
        .filter { fileConstruction.containsMatchIn(it.text) }
        .map { "${it.path}: only ImportCache and ShareFileStore make files" }

/** One bounded reading path for what comes from outside. */
fun streamOpeningViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.name == PORTABLE_READER_FILE && it.packageName == "$PORTABLE_PACKAGE.data" }
        .filterNot { it.path.replace('\\', '/').endsWith(E2E_SHARE_TARGET) }
        .filter { streamOpening.containsMatchIn(it.text) }
        .map { "${it.path}: only PortableReader opens a content stream" }

/** Every value of a file has the one type its field declares. */
fun portableDtoViolations(scope: KoScope): List<String> {
    val types =
        scope.classes(includeNested = true).map { Triple(it.text, it.hasSealedModifier, it.containingFile) } +
            scope.interfaces(includeNested = true).map { Triple(it.text, it.hasSealedModifier, it.containingFile) }
    return types
        .filter { (text, sealed, file) ->
            file.handlesDenzFiles() && "@Serializable" in text && (sealed || untypedJson.containsMatchIn(text))
        }.map { (_, _, file) -> "${file.path}: Denz file DTOs have no untyped or polymorphic values" }
}

/** The gym rules are pure Kotlin that the later features can use. */
fun gymDomainViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.packageName == GYM_DOMAIN_PACKAGE }
        .filter { file -> file.importsMoreThanPureRules() }
        .map { "${it.path}: domain.gym imports only domain packages, java and kotlin" }

private fun KoFileDeclaration.importsMoreThanPureRules(): Boolean =
    imports.any { import -> importsOfPureRules.none { import.name.startsWith(it) } }

/** The rest rules are pure Kotlin that every surface of a rest timer shares, and get the time as an input. */
fun timerDomainViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.packageName == TIMER_DOMAIN_PACKAGE }
        .filter { file -> file.importsMoreThanPureRules() || timerSystemTime.containsMatchIn(file.text) }
        .map { "${it.path}: domain.timer imports only domain, java and kotlin, and receives the time as an input" }

private const val BODY_MAP_DOMAIN_PACKAGE = "$DOMAIN_PACKAGE.bodymap"
private val importsOfBodyMapRules = listOf("kotlin.", "$BODY_MAP_DOMAIN_PACKAGE.")

// Home's pure mapping, which is told the time like the domain.
private val pureHomeFiles = setOf("HomeMapper", "TargetMuscles")

/** The body map rules are plain Kotlin that Home and the progress views share. */
fun bodyMapViolations(scope: KoScope): List<String> =
    scope.files
        .filter { file ->
            val plain = file.packageName == BODY_MAP_DOMAIN_PACKAGE
            val impure =
                plain && file.imports.any { import -> importsOfBodyMapRules.none { import.name.startsWith(it) } }
            val readsTheClock =
                (plain || (file.name in pureHomeFiles && file.packageName == "$ROOT_PACKAGE.home.ui")) &&
                    timerSystemTime.containsMatchIn(file.text)
            impure || readsTheClock
        }.map { "${it.path}: the body map and Home's mapping are pure and are told the time" }

private const val PROGRESS_DOMAIN_PACKAGE = "$DOMAIN_PACKAGE.progress"
private const val PROGRESS_DATA_PACKAGE = "$DATA_PACKAGE.progress"
private val importsOfProgressRules = listOf("java.time.", "kotlin.", "$DOMAIN_PACKAGE.")
private val storedOrWritten =
    Regex(
        """@(?:Entity|Insert|Update|Delete|Upsert)\b|\bSync(?:Registry|EntityType)\b|\bexecSQL\b|""" +
            """\.\s*(?:insert|update|delete|upsert)\w*\(|\b(?:INSERT\s+INTO|DELETE\s+FROM|UPDATE\s+\w+\s+SET)\b""",
    )

private const val CHART_PACKAGE = "$DESIGNSYSTEM_PACKAGE.chart"
private val chartLibraryName = Regex("""\bcom\.patrykandpatrick\.vico\b""")

/** One seam to the chart library, so that every chart is styled and read the same way. */
fun chartLibraryViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.packageName != CHART_PACKAGE && chartLibraryName.containsMatchIn(it.text) }
        .map { "${it.path}: only designsystem.chart uses Vico" }

/** The progress rules are pure Kotlin that is told the time. */
fun progressDomainViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.packageName == PROGRESS_DOMAIN_PACKAGE }
        .filter { file ->
            file.imports.any { import -> importsOfProgressRules.none { import.name.startsWith(it) } } ||
                timerSystemTime.containsMatchIn(file.text)
        }.map { "${it.path}: domain.progress imports only domain, java.time and kotlin, and is told the time" }

/** Progress is worked out from the logs: nothing of it is written, stored or synced. */
fun progressDataViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.packageName == PROGRESS_DATA_PACKAGE }
        .filter { storedOrWritten.containsMatchIn(it.text) }
        .map { "${it.path}: data.progress only reads, with no entity and nothing synced" }

private val progressPackage = Regex("""\.progress(\.|$)""")
private val notificationName = Regex("""\bNotification(?:Manager|ManagerCompat|Compat|Poster)?\b""")

/** Milestones are celebrated on the Progress view and never notified. */
fun progressNotificationViolations(scope: KoScope): List<String> =
    scope.files
        .filter { file -> file.packageName.let { it != null && progressPackage.containsMatchIn(it) } }
        .filter { notificationName.containsMatchIn(it.text) }
        .map { "${it.path}: nothing of progress notifies" }

private fun KoFileDeclaration.isNotificationCode(): Boolean =
    packageName == NOTIFICATIONS_PACKAGE || packageName.startsWith("$NOTIFICATIONS_PACKAGE.")

/** One gate for what is shown and scheduled, so that nothing else can post past the user's settings. */
fun notificationApiViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.isNotificationCode() || it.packageName == TIMER_DATA_PACKAGE }
        .filter { systemSchedulingName.containsMatchIn(it.text) }
        .map { "${it.path}: only notifications and data.timer use NotificationManager and AlarmManager" }

/** A card inside Denz never notifies: only the owners of the notification rules post. */
fun notificationPosterViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot {
            it.isNotificationCode() || it.packageName in setOf(TIMER_DATA_PACKAGE, BODY_DATA_PACKAGE)
        }.filter { posterName.containsMatchIn(it.text) }
        .map { "${it.path}: only notifications, data.timer and data.body use NotificationPoster" }

/** One maker keeps every pending intent immutable and explicit. */
fun pendingIntentViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.name == PENDING_INTENTS_FILE && it.packageName == NOTIFICATIONS_PACKAGE }
        .filter { pendingIntentCreation.containsMatchIn(it.text) }
        .map { "${it.path}: only DenzPendingIntents creates a PendingIntent" }

/** The reminder and card rules get the time as an input and know nothing of Android. */
fun notificationRuleViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.name in pureNotificationRules }
        .filter { file ->
            file.imports.any { it.name.startsWith("android.") || it.name.startsWith("androidx.") } ||
                timerSystemTime.containsMatchIn(file.text)
        }.map { "${it.path}: the notification rules are pure Kotlin and receive the time as an input" }

/** The plan rules are pure Kotlin that training can use. */
fun programDomainViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.packageName == PROGRAM_DOMAIN_PACKAGE }
        .filter { file -> file.importsMoreThanPureRules() }
        .map { "${it.path}: domain.program imports only domain packages, java and kotlin" }

/** One writer keeps the order of the writes and the rules on which programs may change. */
fun programWriteViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.name == PLAN_WRITER_FILE && it.packageName == PROGRAM_DATA_PACKAGE }
        .filter { programDaoName.containsMatchIn(it.text) && daoWrite.containsMatchIn(it.text) }
        .map { "${it.path}: only PlanWriter writes the program tables" }

/** Schedule rows have one writer, apart from the program lifecycle transaction in PlanWriter. */
fun scheduleWriteViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot {
            (it.name == PLAN_WRITER_FILE && it.packageName == PROGRAM_DATA_PACKAGE) ||
                (it.name == SCHEDULE_WRITER_FILE && it.packageName == SCHEDULE_DATA_PACKAGE)
        }.filter { scheduleDaoName.containsMatchIn(it.text) && daoWrite.containsMatchIn(it.text) }
        .map { "${it.path}: only PlanWriter and ScheduleWriter write schedule tables" }

/** Pure scheduling calculations receive the date and zone from their caller. */
fun scheduleTimeSourceViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.packageName == SCHEDULE_DOMAIN_PACKAGE }
        .filter { scheduleSystemTime.containsMatchIn(it.text) }
        .map { "${it.path}: domain.schedule must receive the date and zone as inputs" }

/** Timing bounds run at the release performance gate only; a deadline that stops a hung test measures nothing. */
fun timingOutsideTimingTestViolations(scope: KoScope): List<String> =
    scope.files
        // Gradle selects by class name, so the file name alone does not keep a class off pull requests.
        .filterNot { file ->
            file.name.endsWith("TimingTest") &&
                file.classes(includeNested = false).all { it.name.endsWith("TimingTest") }
        }.filter { elapsedTimeMeasurement.containsMatchIn(stringsAndComments.replace(it.text, "")) }
        .map { "${it.path}: only a *TimingTest measures elapsed time" }

/** A child row's id is derived, and a deleted one could never come back, so removal is a change of a field. */
fun gymChildDeletionViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.packageName == GYM_DATA_PACKAGE && childRowDeletion.containsMatchIn(it.text) }
        .map { "${it.path}: a gym's equipment and plate rows are only deleted together with the gym" }

/** The record and comparison rules are pure Kotlin that gets the time as an input. */
fun recordDomainViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.packageName in pureRecordPackages }
        .filter { file ->
            file.imports.any { import -> importsOfRecordRules.none { import.name.startsWith(it) } } ||
                timerSystemTime.containsMatchIn(file.text)
        }.map { "${it.path}: records and comparisons import only domain, Kotlin and java.time, and read no clock" }

/** Records are worked out from the logs and never stored. */
fun recordEntityViolations(scope: KoScope): List<String> =
    scope
        .classes(includeNested = true)
        .filter { it.packageName == RECORDS_DOMAIN_PACKAGE || it.packageName == RECORDS_DATA_PACKAGE }
        .filter { it.hasAnnotationWithName("Entity") }
        .map { "${it.location}: ${it.name} must not be stored, records are worked out from the logs" }

/** Nor synced: each device works out its own. */
fun recordSyncViolations(types: List<SyncEntityType>): List<String> =
    types
        .filter { recordTable.containsMatchIn(it.table) }
        .map { "${it.table}: records are never synced" }
