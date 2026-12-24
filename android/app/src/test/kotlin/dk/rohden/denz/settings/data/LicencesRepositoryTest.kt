package dk.rohden.denz.settings.data

import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsAtLeast
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import assertk.assertions.isNull
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
class LicencesRepositoryTest {
    private val ioDispatcher = RecordingDispatcher()
    private val repository = LicencesRepository(ApplicationProvider.getApplicationContext(), ioDispatcher)

    @Test
    fun listsTheBundledComponentsIncludingMaterialSymbolsAndTheBundledFonts() =
        runTest {
            val names = repository.components().map { it.name }

            assertThat(
                names,
            ).containsAtLeast("Material Symbols", "Fraunces font", "Inter font", "AndroidX and Jetpack Compose")
        }

    @Test
    fun readsTheIndexOnTheIoDispatcherOnceAndKeepsItInMemory() =
        runTest {
            val first = repository.components()
            val dispatchesAfterFirstRead = ioDispatcher.dispatches
            val second = repository.components()

            assertThat(dispatchesAfterFirstRead).isEqualTo(1)
            assertThat(ioDispatcher.dispatches).isEqualTo(1)
            assertThat(second).isSameInstanceAs(first)
        }

    @Test
    fun everyLicenceHasItsFullTextReadOnTheIoDispatcher() =
        runTest {
            Licence.entries.forEach { licence ->
                val dispatchesBefore = ioDispatcher.dispatches

                val text = repository.licenceText(licence)

                assertThat(text).isNotEmpty()
                assertThat(ioDispatcher.dispatches).isEqualTo(dispatchesBefore + 1)
            }
            val apache = repository.licenceText(Licence.APACHE_2_0)
            assertThat(apache).contains("Version 2.0, January 2004")
            assertThat(apache).contains("END OF TERMS AND CONDITIONS")
            assertThat(repository.licenceText(Licence.OFL_1_1_INTER)).contains("The Inter Project Authors")
            assertThat(repository.licenceText(Licence.OFL_1_1_FRAUNCES)).contains("The Fraunces Project Authors")
            assertThat(repository.licenceText(Licence.MIT_MICROSOFT)).contains("Copyright (c) Microsoft Corporation")
            assertThat(repository.licenceText(Licence.MIT_SLF4J)).contains("QOS.ch")
            assertThat(repository.licenceText(Licence.ANDROID_SDK))
                .contains("Android Software Development Kit License Agreement")
        }

    @Test
    fun everyIndexedComponentUsesALicenceWithBundledText() =
        runTest {
            repository.components().forEach { component ->
                assertThat(repository.licenceText(component.licence).isNotBlank(), name = component.name).isTrue()
            }
        }

    @Test
    fun findsAComponentByItsIdentifierAndReturnsNullForAnUnknownOne() =
        runTest {
            assertThat(repository.component("res/font/inter.ttf")?.licence).isEqualTo(Licence.OFL_1_1_INTER)
            assertThat(repository.component("com.example:unknown")).isNull()
        }

    private class RecordingDispatcher : CoroutineDispatcher() {
        var dispatches = 0
            private set

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            dispatches += 1
            block.run()
        }
    }
}
