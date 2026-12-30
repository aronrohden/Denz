package dk.rohden.denz.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DenzDatabaseMigrationTest {
    @get:Rule
    val helper =
        MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(),
            DenzDatabase::class.java,
        )

    @Test
    fun opensCommittedVersionOneSchemaAsMigrationBaseline() {
        val database = helper.createDatabase(TEST_DATABASE_NAME, 1)
        try {
            val tableNames =
                database.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { cursor ->
                    buildSet {
                        while (cursor.moveToNext()) {
                            add(cursor.getString(0))
                        }
                    }
                }

            assertThat(database.version).isEqualTo(1)
            assertThat(tableNames.containsAll(setOf("user_profile", "user_preferences"))).isTrue()
        } finally {
            database.close()
        }
    }

    @Test
    fun versionOneDataSurvivesTheMigrationToTheSyncTables() {
        helper.createDatabase(TEST_DATABASE_NAME, 1).use { database ->
            database.execSQL(
                "INSERT INTO user_profile (id, created_at, updated_at, local_revision, display_name, " +
                    "display_name_changed_at) VALUES ('profile', 1, 2, 2, 'Aron', 2)",
            )
        }

        helper.runMigrationsAndValidate(TEST_DATABASE_NAME, 2, true).use { database ->
            database.query("SELECT display_name, local_revision, synced_revision FROM user_profile").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getString(0)).isEqualTo("Aron")
                assertThat(cursor.getLong(1)).isEqualTo(2L)
                assertThat(cursor.getLong(2)).isEqualTo(0L)
            }
            database.query("SELECT COUNT(*) FROM sync_state").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getInt(0)).isEqualTo(0)
            }
        }
    }

    @Test
    fun versionTwoDataSurvivesTheMigrationToTheMuscleGroups() {
        helper.createDatabase(TEST_DATABASE_NAME, 2).use { database ->
            database.execSQL(
                "INSERT INTO user_profile (id, created_at, updated_at, local_revision, synced_revision, " +
                    "display_name, display_name_changed_at) VALUES ('profile', 1, 2, 3, 2, 'Aron', 2)",
            )
        }

        helper.runMigrationsAndValidate(TEST_DATABASE_NAME, 3, true).use { database ->
            database.query("SELECT display_name, local_revision, synced_revision FROM user_profile").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getString(0)).isEqualTo("Aron")
                assertThat(cursor.getLong(1)).isEqualTo(3L)
                assertThat(cursor.getLong(2)).isEqualTo(2L)
            }
            database.query("SELECT COUNT(*) FROM muscle_group").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getInt(0)).isEqualTo(0)
            }
        }
    }

    @Test
    fun versionTwoDataSurvivesTheMigrationToTheEquipmentAndVariations() {
        helper.createDatabase(TEST_DATABASE_NAME, 2).use { database ->
            database.execSQL(
                "INSERT INTO user_profile (id, created_at, updated_at, local_revision, synced_revision, " +
                    "display_name, display_name_changed_at) VALUES ('profile', 1, 2, 3, 2, 'Aron', 2)",
            )
        }

        helper.runMigrationsAndValidate(TEST_DATABASE_NAME, 3, true).use { database ->
            database.query("SELECT display_name FROM user_profile").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getString(0)).isEqualTo("Aron")
            }
            listOf("equipment", "variation").forEach { table ->
                database.query("SELECT COUNT(*) FROM $table").use { cursor ->
                    assertThat(cursor.moveToFirst()).isTrue()
                    assertThat(cursor.getInt(0)).isEqualTo(0)
                }
            }
        }
    }

    @Test
    fun versionTwoDataSurvivesTheMigrationToTheExercises() {
        helper.createDatabase(TEST_DATABASE_NAME, 2).use { database ->
            database.execSQL(
                "INSERT INTO user_profile (id, created_at, updated_at, local_revision, synced_revision, " +
                    "display_name, display_name_changed_at) VALUES ('profile', 1, 2, 3, 2, 'Aron', 2)",
            )
        }

        helper.runMigrationsAndValidate(TEST_DATABASE_NAME, 3, true).use { database ->
            database.query("SELECT display_name FROM user_profile").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getString(0)).isEqualTo("Aron")
            }
            listOf("exercise", "exercise_equipment_option").forEach { table ->
                database.query("SELECT COUNT(*) FROM $table").use { cursor ->
                    assertThat(cursor.moveToFirst()).isTrue()
                    assertThat(cursor.getInt(0)).isEqualTo(0)
                }
            }
        }
    }

    @Test
    fun theStoredPreferencesGetAPbMinimumRepsOfOneThatNobodyChose() {
        helper.createDatabase(TEST_DATABASE_NAME, 2).use { database ->
            database.execSQL(
                "INSERT INTO user_preferences (id, created_at, updated_at, local_revision, synced_revision, " +
                    "weight_unit, weight_unit_changed_at, distance_unit, distance_unit_changed_at) " +
                    "VALUES ('preferences', 1, 2, 3, 2, 'lb', 2, 'mi', 2)",
            )
        }

        helper.runMigrationsAndValidate(TEST_DATABASE_NAME, 3, true).use { database ->
            database
                .query(
                    "SELECT weight_unit, pb_min_reps_default, pb_min_reps_default_changed_at, local_revision " +
                        "FROM user_preferences",
                ).use { cursor ->
                    assertThat(cursor.moveToFirst()).isTrue()
                    assertThat(cursor.getString(0)).isEqualTo("lb")
                    assertThat(cursor.getInt(1)).isEqualTo(1)
                    assertThat(cursor.getLong(2)).isEqualTo(0L)
                    assertThat(cursor.getLong(3)).isEqualTo(3L)
                }
        }
    }

    @Test
    fun theStoredPreferencesShowDefaultContentWhichNobodyChose() {
        helper.createDatabase(TEST_DATABASE_NAME, 3).use { database ->
            database.execSQL(
                "INSERT INTO user_preferences (id, created_at, updated_at, local_revision, synced_revision, " +
                    "weight_unit, weight_unit_changed_at, distance_unit, distance_unit_changed_at, " +
                    "pb_min_reps_default, pb_min_reps_default_changed_at) " +
                    "VALUES ('preferences', 1, 2, 3, 2, 'lb', 2, 'mi', 2, 5, 2)",
            )
        }

        helper.runMigrationsAndValidate(TEST_DATABASE_NAME, 4, true).use { database ->
            database
                .query(
                    "SELECT show_default_exercises, show_default_exercises_changed_at, show_default_programs, " +
                        "show_default_programs_changed_at, weight_unit, pb_min_reps_default, local_revision, " +
                        "synced_revision FROM user_preferences",
                ).use { cursor ->
                    assertThat(cursor.moveToFirst()).isTrue()
                    assertThat(cursor.getInt(0)).isEqualTo(1)
                    assertThat(cursor.getLong(1)).isEqualTo(0L)
                    assertThat(cursor.getInt(2)).isEqualTo(1)
                    assertThat(cursor.getLong(3)).isEqualTo(0L)
                    assertThat(cursor.getString(4)).isEqualTo("lb")
                    assertThat(cursor.getInt(5)).isEqualTo(5)
                    assertThat(cursor.getLong(6)).isEqualTo(3L)
                    assertThat(cursor.getLong(7)).isEqualTo(2L)
                }
        }
    }

    @Test
    fun versionFourDataSurvivesTheMigrationToTheGymsAndNoDefaultIsChosen() {
        helper.createDatabase(TEST_DATABASE_NAME, 4).use { database ->
            database.execSQL(
                "INSERT INTO user_preferences (id, created_at, updated_at, local_revision, synced_revision, " +
                    "weight_unit, weight_unit_changed_at, distance_unit, distance_unit_changed_at, " +
                    "pb_min_reps_default, pb_min_reps_default_changed_at, show_default_exercises, " +
                    "show_default_exercises_changed_at, show_default_programs, show_default_programs_changed_at) " +
                    "VALUES ('preferences', 1, 2, 3, 2, 'lb', 2, 'mi', 2, 5, 2, 0, 2, 1, 0)",
            )
        }

        helper.runMigrationsAndValidate(TEST_DATABASE_NAME, 5, true).use { database ->
            database
                .query(
                    "SELECT default_gym_id, default_gym_id_changed_at, weight_unit, show_default_exercises, " +
                        "local_revision, synced_revision FROM user_preferences",
                ).use { cursor ->
                    assertThat(cursor.moveToFirst()).isTrue()
                    assertThat(cursor.isNull(0)).isTrue()
                    assertThat(cursor.getLong(1)).isEqualTo(0L)
                    assertThat(cursor.getString(2)).isEqualTo("lb")
                    assertThat(cursor.getInt(3)).isEqualTo(0)
                    assertThat(cursor.getLong(4)).isEqualTo(3L)
                    assertThat(cursor.getLong(5)).isEqualTo(2L)
                }
            listOf("gym", "gym_equipment", "gym_plate").forEach { table ->
                database.query("SELECT COUNT(*) FROM $table").use { cursor ->
                    assertThat(cursor.moveToFirst()).isTrue()
                    assertThat(cursor.getInt(0)).isEqualTo(0)
                }
            }
        }
    }

    @Test
    fun versionFiveDataSurvivesTheMigrationToThePrograms() {
        helper.createDatabase(TEST_DATABASE_NAME, 5).use { database ->
            database.execSQL(
                "INSERT INTO gym (id, created_at, updated_at, local_revision, synced_revision, name, " +
                    "name_changed_at, everything_available, everything_available_changed_at, plates_unlimited, " +
                    "plates_unlimited_changed_at, default_key, default_key_changed_at) " +
                    "VALUES ('gym', 1, 2, 3, 2, 'Home', 2, 1, 2, 1, 2, NULL, 0)",
            )
        }

        helper.runMigrationsAndValidate(TEST_DATABASE_NAME, 6, true).use { database ->
            database.query("SELECT name, local_revision, synced_revision FROM gym").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getString(0)).isEqualTo("Home")
                assertThat(cursor.getLong(1)).isEqualTo(3L)
                assertThat(cursor.getLong(2)).isEqualTo(2L)
            }
            listOf(
                "program",
                "program_phase",
                "program_day",
                "program_session",
                "program_block",
                "program_set",
            ).forEach { table ->
                database.query("SELECT COUNT(*) FROM $table").use { cursor ->
                    assertThat(cursor.moveToFirst()).isTrue()
                    assertThat(cursor.getInt(0)).isEqualTo(0)
                }
            }
        }
    }

    @Test
    fun versionSixPreferencesGainUnchosenRecoveryDefaults() {
        helper.createDatabase(TEST_DATABASE_NAME, 6).use { database ->
            database.execSQL(
                "INSERT INTO user_preferences (id, created_at, updated_at, local_revision, synced_revision, " +
                    "weight_unit, weight_unit_changed_at, distance_unit, distance_unit_changed_at, " +
                    "pb_min_reps_default, pb_min_reps_default_changed_at, show_default_exercises, " +
                    "show_default_exercises_changed_at, show_default_programs, show_default_programs_changed_at) " +
                    "VALUES ('preferences', 1, 2, 3, 2, 'lb', 2, 'mi', 2, 5, 2, 0, 2, 1, 0)",
            )
        }

        helper.runMigrationsAndValidate(TEST_DATABASE_NAME, 7, true).use { database ->
            database
                .query(
                    "SELECT recovery_mode, recovery_mode_changed_at, cross_program_recovery, " +
                        "cross_program_recovery_changed_at, local_revision, synced_revision FROM user_preferences",
                ).use { cursor ->
                    assertThat(cursor.moveToFirst()).isTrue()
                    assertThat(cursor.getString(0)).isEqualTo("warn")
                    assertThat(cursor.getLong(1)).isEqualTo(0L)
                    assertThat(cursor.getInt(2)).isEqualTo(0)
                    assertThat(cursor.getLong(3)).isEqualTo(0L)
                    assertThat(cursor.getLong(4)).isEqualTo(3L)
                    assertThat(cursor.getLong(5)).isEqualTo(2L)
                }
        }
    }

    @Test
    fun versionSevenDataSurvivesTheMigrationToProgramRuns() {
        helper.createDatabase(TEST_DATABASE_NAME, 7).use { database ->
            database.execSQL(
                "INSERT INTO user_profile (id, created_at, updated_at, local_revision, synced_revision, " +
                    "display_name, display_name_changed_at) VALUES ('profile', 1, 2, 3, 2, 'Aron', 2)",
            )
        }

        helper.runMigrationsAndValidate(TEST_DATABASE_NAME, 8, true).use { database ->
            database.query("SELECT display_name, local_revision, synced_revision FROM user_profile").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getString(0)).isEqualTo("Aron")
                assertThat(cursor.getLong(1)).isEqualTo(3L)
                assertThat(cursor.getLong(2)).isEqualTo(2L)
            }
            database.query("SELECT program_id, start_day FROM program_run").use { cursor ->
                assertThat(cursor.moveToNext()).isFalse()
            }
        }
    }

    @Test
    fun versionEightDataSurvivesTheMigrationToScheduleDecisions() {
        helper.createDatabase(TEST_DATABASE_NAME, 8).use { database ->
            database.execSQL(
                "INSERT INTO user_profile (id, created_at, updated_at, local_revision, synced_revision, " +
                    "display_name, display_name_changed_at) VALUES ('profile', 1, 2, 3, 2, 'Aron', 2)",
            )
        }

        helper.runMigrationsAndValidate(TEST_DATABASE_NAME, 9, true).use { database ->
            database.query("SELECT display_name, local_revision, synced_revision FROM user_profile").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getString(0)).isEqualTo("Aron")
                assertThat(cursor.getLong(1)).isEqualTo(3L)
                assertThat(cursor.getLong(2)).isEqualTo(2L)
            }
            database.query("SELECT id FROM schedule_decision").use { cursor ->
                assertThat(cursor.moveToNext()).isFalse()
            }
            database.query("PRAGMA index_list('schedule_decision')").use { cursor ->
                val indexes =
                    buildSet {
                        while (cursor.moveToNext()) {
                            cursor.getString(1).takeUnless { it.startsWith("sqlite_autoindex_") }?.let(::add)
                        }
                    }
                assertThat(indexes).isEqualTo(
                    setOf("index_schedule_decision_program_id", "index_schedule_decision_run_id"),
                )
            }
        }
    }

    @Test
    fun versionNinePreferencesGainAutoFinishDefaultsAndTheWorkoutTablesAreEmpty() {
        helper.createDatabase(TEST_DATABASE_NAME, 9).use { database ->
            database.execSQL(
                "INSERT INTO user_preferences (id, created_at, updated_at, local_revision, synced_revision, " +
                    "weight_unit, weight_unit_changed_at, distance_unit, distance_unit_changed_at, " +
                    "pb_min_reps_default, pb_min_reps_default_changed_at, show_default_exercises, " +
                    "show_default_exercises_changed_at, show_default_programs, show_default_programs_changed_at) " +
                    "VALUES ('preferences', 1, 2, 3, 2, 'lb', 2, 'mi', 2, 5, 2, 0, 2, 1, 0)",
            )
        }

        helper.runMigrationsAndValidate(TEST_DATABASE_NAME, 10, true).use { database ->
            database
                .query(
                    "SELECT weight_unit, auto_finish_inactivity, auto_finish_inactivity_seconds, " +
                        "auto_finish_midnight, auto_finish_new_start, auto_finish_new_start_changed_at, " +
                        "local_revision, synced_revision FROM user_preferences",
                ).use { cursor ->
                    assertThat(cursor.moveToFirst()).isTrue()
                    assertThat(cursor.getString(0)).isEqualTo("lb")
                    assertThat(cursor.getInt(1)).isEqualTo(1)
                    assertThat(cursor.getDouble(2)).isEqualTo(10_800.0)
                    assertThat(cursor.getInt(3)).isEqualTo(1)
                    assertThat(cursor.getInt(4)).isEqualTo(1)
                    assertThat(cursor.getLong(5)).isEqualTo(0L)
                    assertThat(cursor.getLong(6)).isEqualTo(3L)
                    assertThat(cursor.getLong(7)).isEqualTo(2L)
                }
            listOf("workout_log", "workout_exercise", "workout_set", "machine_setting_note").forEach { table ->
                database.query("SELECT id FROM $table").use { cursor -> assertThat(cursor.moveToNext()).isFalse() }
            }
        }
    }

    private companion object {
        const val TEST_DATABASE_NAME = "migration-test"
    }
}
