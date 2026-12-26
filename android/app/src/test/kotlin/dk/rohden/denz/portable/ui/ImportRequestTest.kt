package dk.rohden.denz.portable.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.MainActivity
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val URI = "content://files/shared.denz.json"

@RunWith(RobolectricTestRunner::class)
class ImportRequestTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun view(uri: String) = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(uri), "application/json")

    private fun send(uri: String) =
        Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, Uri.parse(uri))

    @Test
    fun anOpenedFileIsAskedFor() {
        assertThat(importRequest(view(URI), null)).isEqualTo(ImportRequest(URI))
    }

    @Test
    fun aSharedFileIsAskedForAndOtherExtrasAreIgnored() {
        val intent = send(URI).putExtra(Intent.EXTRA_TEXT, "content://other/file")

        assertThat(importRequest(intent, null)).isEqualTo(ImportRequest(URI))
    }

    @Test
    fun aUriThatIsNotContentIsNotKept() {
        val intents =
            listOf(
                view("file:///data/data/dk.rohden.denz/databases/denz.db"),
                send("file:///sdcard/a.json"),
                Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, URI),
                Intent(Intent.ACTION_VIEW),
            )

        for (intent in intents) assertThat(importRequest(intent, null)).isEqualTo(ImportRequest(null))
    }

    @Test
    fun otherIntentsAskForNothing() {
        assertThat(importRequest(Intent(Intent.ACTION_MAIN), null)).isNull()
        assertThat(importRequest(Intent(Intent.ACTION_SEND_MULTIPLE), null)).isNull()
    }

    @Test
    fun aRecreatedScreenDoesNotOpenTheImportAgain() {
        assertThat(importRequest(view(URI), Bundle())).isNull()
    }

    @Test
    fun denzIsOfferedForJsonContentThatIsOpenedOrSharedAndNothingElse() {
        fun offered(intent: Intent) =
            context.packageManager
                .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                .map { it.activityInfo.name }

        val denz = MainActivity::class.java.name
        assertThat(offered(view(URI))).contains(denz)
        assertThat(offered(send(URI))).contains(denz)
        assertThat(offered(view("file:///sdcard/a.json"))).doesNotContain(denz)
        assertThat(offered(Intent(Intent.ACTION_SEND_MULTIPLE).setType("application/json"))).doesNotContain(denz)
        assertThat(offered(Intent(Intent.ACTION_SEND).setType("application/octet-stream"))).doesNotContain(denz)
    }
}
