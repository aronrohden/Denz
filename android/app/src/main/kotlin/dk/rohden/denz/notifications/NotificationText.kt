package dk.rohden.denz.notifications

private const val NAME_LENGTH = 60

/** A name as it may go into a notification: synced names are not trusted. */
internal fun notificationName(name: String): String = name.filterNot { it.isISOControl() }.take(NAME_LENGTH)
