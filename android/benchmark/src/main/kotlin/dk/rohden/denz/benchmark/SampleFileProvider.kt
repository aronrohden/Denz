package dk.rohden.denz.benchmark

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor

private const val MIME_TYPE = "application/json"

// One new exercise on one default muscle group and equipment type.
private const val SAMPLE_FILE = """
{
  "format": "denz.share",
  "schemaVersion": 1,
  "root": {"type": "exercise", "ref": "x1"},
  "muscleGroups": [{"ref": "m1", "defaultKey": "muscle.chest", "name": "Chest", "recoverySeconds": 172800}],
  "equipment": [{"ref": "q1", "defaultKey": "equipment.barbell", "name": "Barbell",
    "defaultConvention": "total_incl_bar", "defaultIncrementKg": 2.5, "showInName": true}],
  "exercises": [{"ref": "x1", "movement": "Landmine Press", "variations": [], "trackingType": "reps_weight",
    "muscles": ["m1"], "cooldownSeconds": 90, "options": [{"equipment": "q1", "convention": "total_incl_bar"}]}]
}
"""

const val LARGE_PROGRAM_FILE_NAME = "large-program.denz.json"

/** Hands the app Denz files: a small one for the journey through the import preview, and the
 * large and the calendar programs to seed. */
class SampleFileProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(
        uri: Uri,
        mode: String,
    ): ParcelFileDescriptor =
        openPipeHelper(
            uri,
            MIME_TYPE,
            null,
            fileNamed(uri.lastPathSegment),
        ) { output, _, _, _, file ->
            ParcelFileDescriptor.AutoCloseOutputStream(output).use { it.write(file.orEmpty().toByteArray()) }
        }

    private fun fileNamed(name: String?): String =
        if (name == LARGE_PROGRAM_FILE_NAME) {
            largeProgramFile()
        } else {
            calendarProgramNumber(name)?.let(::calendarProgramFile) ?: SAMPLE_FILE
        }

    override fun getType(uri: Uri) = MIME_TYPE

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0
}
