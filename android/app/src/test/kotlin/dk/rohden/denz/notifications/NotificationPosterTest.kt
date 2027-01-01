package dk.rohden.denz.notifications

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.MainActivity
import dk.rohden.denz.R
import dk.rohden.denz.sync.data.FirstFrame
import dk.rohden.denz.testing.MemoryDataStore
import dk.rohden.denz.testing.TestProcess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

private const val WAIT_MILLIS = 5_000L

@RunWith(RobolectricTestRunner::class)
class NotificationPosterTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val prefs = NotificationPrefs(MemoryDataStore())
    private val gate = NotificationGate(context, prefs, TestProcess().lifecycle, Dispatchers.IO)
    private val channels = NotificationChannels(context)
    private val poster = NotificationPoster(context, prefs, gate, channels, Dispatchers.IO)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After
    fun stop() = scope.cancel()

    private fun start() {
        val firstFrame = FirstFrame()
        NotificationStartup(firstFrame, channels, poster, scope, Dispatchers.IO).start()
        firstFrame.report()
    }

    private fun await(condition: () -> Boolean) {
        val until = System.currentTimeMillis() + WAIT_MILLIS
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Nothing happened" }
            Thread.sleep(10)
        }
    }

    private fun post(
        category: NotificationCategory,
        build: NotificationDraft.() -> Unit = { title = "Push is planned today" },
    ): Boolean = runBlocking { poster.post(category, build) }

    private fun switch(
        category: NotificationCategory,
        on: Boolean,
    ) = runBlocking { prefs.setSwitchedOn(category, on) }

    private fun shown(category: NotificationCategory): Notification? =
        shadowOf(manager).getNotification(category.notificationId)

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    private fun bodyMetrics(): Boolean =
        post(NotificationCategory.BODY_METRICS) {
            title = "Time to weigh in"
            text = "Log this week's weight"
            publicVersion = R.string.notification_category_body_metrics
            contentIntent = DenzPendingIntents(context).content("body/entry")
        }

    @Test
    fun onceDenzHasBeenOpenedAndroidListsTheSixCategories() {
        start()

        await { manager.notificationChannels.size == 6 }
        assertThat(manager.notificationChannels.map { it.name.toString() }.sorted()).containsExactly(
            "Body metrics",
            "Cooldown finished",
            "Missed sessions",
            "Pin before start",
            "Pinned session",
            "Workout reminders",
        )
    }

    @Test
    fun eachChannelHasItsImportanceAndHidesItsContentOnALockedScreen() {
        channels.ensure()

        val made = NotificationCategory.entries.associateWith { manager.getNotificationChannel(it.channelId) }

        assertThat(made.map { (_, channel) -> channel.importance }).containsExactly(
            NotificationManager.IMPORTANCE_DEFAULT,
            NotificationManager.IMPORTANCE_LOW,
            NotificationManager.IMPORTANCE_LOW,
            NotificationManager.IMPORTANCE_HIGH,
            NotificationManager.IMPORTANCE_DEFAULT,
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        made.values.forEach { assertThat(it.lockscreenVisibility).isEqualTo(Notification.VISIBILITY_PRIVATE) }
        assertThat(made.getValue(NotificationCategory.PINNED_SESSION).sound).isNull()
        assertThat(made.getValue(NotificationCategory.COOLDOWN_FINISHED).sound).isNull()
        assertThat(made.getValue(NotificationCategory.COOLDOWN_FINISHED).shouldVibrate()).isTrue()
    }

    @Test
    fun aCategoryThatIsOnPostsOnItsChannelWithItsFixedId() {
        assertThat(post(NotificationCategory.COOLDOWN_FINISHED)).isTrue()

        val posted = checkNotNull(shown(NotificationCategory.COOLDOWN_FINISHED))
        assertThat(posted.channelId).isEqualTo("cooldown_finished")
        assertThat(posted.title()).isEqualTo("Push is planned today")
        assertThat(NotificationCategory.entries.map { it.notificationId }).containsExactly(3, 1, 4, 2, 5, 6)
    }

    @Test
    fun aChannelTurnedOffInAndroidPostsNothing() {
        channels.ensure()
        manager.getNotificationChannel("cooldown_finished").importance = NotificationManager.IMPORTANCE_NONE

        assertThat(post(NotificationCategory.COOLDOWN_FINISHED)).isFalse()
        assertThat(shadowOf(manager).allNotifications).isEmpty()
    }

    @Test
    fun aCategoryThatIsOffInDenzPostsNothing() {
        switch(NotificationCategory.PINNED_SESSION, false)

        assertThat(post(NotificationCategory.PINNED_SESSION)).isFalse()
        assertThat(shadowOf(manager).allNotifications).isEmpty()
    }

    @Test
    fun withRemindersOffNoReminderIsPosted() {
        runBlocking { prefs.setReminderStyle(ReminderStyle.OFF) }

        assertThat(post(NotificationCategory.WORKOUT_REMINDERS)).isFalse()
        assertThat(shadowOf(manager).allNotifications).isEmpty()
    }

    @Test
    fun whileDenzMayNotPostNothingIsPosted() {
        shadowOf(manager).setNotificationsEnabled(false)

        assertThat(post(NotificationCategory.COOLDOWN_FINISHED)).isFalse()
        assertThat(shadowOf(manager).allNotifications).isEmpty()
    }

    @Test
    fun theGateFollowsTheSettingTheChannelAndThePermission() {
        val enabled = { runBlocking { gate.observeEnabled(NotificationCategory.BODY_METRICS).first() } }
        channels.ensure()
        assertThat(enabled()).isFalse()

        switch(NotificationCategory.BODY_METRICS, true)
        assertThat(enabled()).isTrue()

        shadowOf(manager).setNotificationsEnabled(false)
        assertThat(enabled()).isFalse()

        shadowOf(manager).setNotificationsEnabled(true)
        manager.getNotificationChannel("body_metrics").importance = NotificationManager.IMPORTANCE_NONE
        assertThat(enabled()).isFalse()
    }

    @Test
    fun aLockedScreenShowsOnlyTheFixedTextOfTheCategory() {
        NotificationCategory.entries.filter { it.publicVersion != null }.forEach { category ->
            switch(category, true)

            post(category) {
                title = "Push · Bench press"
                text = "Set 2 of 3"
            }

            val posted = checkNotNull(shown(category))
            assertThat(posted.visibility).isEqualTo(Notification.VISIBILITY_PRIVATE)
            assertThat(posted.publicVersion.title()).isEqualTo(context.getString(checkNotNull(category.publicVersion)))
            assertThat(posted.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT)).isNull()
        }
        assertThat(
            NotificationCategory.entries.mapNotNull { it.publicVersion }.map(context::getString),
        ).containsExactly(
            "Workout reminder",
            "Workout in progress",
            "Next workout today",
            "Rest over",
            "Missed session",
        )
    }

    @Test
    fun whatElseADraftHasCannotChangeItsChannelOrItsPrivacy() {
        post(NotificationCategory.COOLDOWN_FINISHED) {
            configure {
                setChannelId("pinned_session")
                setVisibility(Notification.VISIBILITY_PUBLIC)
                setAutoCancel(true)
            }
        }

        val posted = checkNotNull(shown(NotificationCategory.COOLDOWN_FINISHED))
        assertThat(posted.channelId).isEqualTo("cooldown_finished")
        assertThat(posted.visibility).isEqualTo(Notification.VISIBILITY_PRIVATE)
        assertThat(posted.flags and Notification.FLAG_AUTO_CANCEL).isEqualTo(Notification.FLAG_AUTO_CANCEL)
    }

    @Test
    fun aNotificationWithoutAPublicVersionIsNotPosted() {
        switch(NotificationCategory.BODY_METRICS, true)

        assertThat(post(NotificationCategory.BODY_METRICS) { title = "Time to weigh in" }).isFalse()
        assertThat(shadowOf(manager).allNotifications).isEmpty()
    }

    @Test
    fun bodyMetricsPostsThroughThePosterWithItsOwnTextsAndContentIntent() {
        switch(NotificationCategory.BODY_METRICS, true)

        assertThat(bodyMetrics()).isTrue()

        val posted = checkNotNull(shown(NotificationCategory.BODY_METRICS))
        assertThat(posted.channelId).isEqualTo("body_metrics")
        assertThat(posted.publicVersion.title()).isEqualTo("Body metrics")
        val intent = shadowOf(posted.contentIntent)
        assertThat(intent.isImmutable).isTrue()
        assertThat(intent.savedIntent.component?.className).isEqualTo(MainActivity::class.java.name)
        assertThat(intent.savedIntent.getStringExtra(DenzPendingIntents.EXTRA_ROUTE)).isEqualTo("body/entry")
    }

    @Test
    fun withBodyMetricsOffADueWeighInPostsNothing() {
        assertThat(bodyMetrics()).isFalse()
        assertThat(shadowOf(manager).allNotifications).isEmpty()
    }

    @Test
    fun turningACategoryOffRemovesItsShownNotification() {
        switch(NotificationCategory.BODY_METRICS, true)
        start()
        bodyMetrics()
        post(NotificationCategory.COOLDOWN_FINISHED)
        assertThat(shown(NotificationCategory.BODY_METRICS)).isNotNull()

        switch(NotificationCategory.BODY_METRICS, false)

        await { shown(NotificationCategory.BODY_METRICS) == null }
        assertThat(shown(NotificationCategory.COOLDOWN_FINISHED)).isNotNull()
    }

    @Test
    fun aCancelledNotificationIsRemoved() {
        post(NotificationCategory.COOLDOWN_FINISHED)

        runBlocking { poster.cancel(NotificationCategory.COOLDOWN_FINISHED) }

        assertThat(shadowOf(manager).allNotifications).isEmpty()
    }

    @Test
    fun startingDenzWithBodyMetricsOnPostsNothing() {
        switch(NotificationCategory.BODY_METRICS, true)

        start()

        await { manager.notificationChannels.size == 6 }
        assertThat(shadowOf(manager).allNotifications).isEmpty()
    }
}
