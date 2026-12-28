package dk.rohden.denz.di

import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import dagger.multibindings.IntoSet
import dagger.multibindings.StringKey
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.ExerciseReferenceCheck
import dk.rohden.denz.data.program.PlanEditing
import dk.rohden.denz.data.program.PlanImports
import dk.rohden.denz.data.program.PlanShare
import dk.rohden.denz.data.program.PlanSharing
import dk.rohden.denz.data.program.PlanSource
import dk.rohden.denz.data.program.PlanUnitHandler
import dk.rohden.denz.data.program.PlanWriter
import dk.rohden.denz.data.program.ProgramExerciseReferenceCheck
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.domain.portable.UnitType
import dk.rohden.denz.portable.data.UnitHandler
import dk.rohden.denz.programs.ui.ResourceSessionWording
import dk.rohden.denz.programs.ui.SessionWording

@Module
@InstallIn(SingletonComponent::class)
abstract class ProgramModule {
    @Binds
    abstract fun bindPlanSource(repository: ProgramRepository): PlanSource

    @Binds
    abstract fun bindPlanEditing(writer: PlanWriter): PlanEditing

    @Binds
    abstract fun bindPlanShare(sharing: PlanSharing): PlanShare

    @Binds
    abstract fun bindSessionWording(wording: ResourceSessionWording): SessionWording

    @Binds
    @IntoSet
    abstract fun bindExerciseReferenceCheck(check: ProgramExerciseReferenceCheck): ExerciseReferenceCheck

    companion object {
        @Provides
        @IntoMap
        @StringKey("exercise_block")
        fun exerciseBlockHandler(
            @ApplicationContext context: Context,
            database: DenzDatabase,
            imports: PlanImports,
            ids: IdGenerator,
        ): UnitHandler = PlanUnitHandler(UnitType.EXERCISE_BLOCK, context, database, imports, ids)

        @Provides
        @IntoMap
        @StringKey("session")
        fun sessionHandler(
            @ApplicationContext context: Context,
            database: DenzDatabase,
            imports: PlanImports,
            ids: IdGenerator,
        ): UnitHandler = PlanUnitHandler(UnitType.SESSION, context, database, imports, ids)

        @Provides
        @IntoMap
        @StringKey("routine")
        fun routineHandler(
            @ApplicationContext context: Context,
            database: DenzDatabase,
            imports: PlanImports,
            ids: IdGenerator,
        ): UnitHandler = PlanUnitHandler(UnitType.ROUTINE, context, database, imports, ids)

        @Provides
        @IntoMap
        @StringKey("program")
        fun programHandler(
            @ApplicationContext context: Context,
            database: DenzDatabase,
            imports: PlanImports,
            ids: IdGenerator,
        ): UnitHandler = PlanUnitHandler(UnitType.PROGRAM, context, database, imports, ids)
    }
}
