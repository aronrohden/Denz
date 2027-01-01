package dk.rohden.denz.sync.data

/** What else looks at the data after a sync run, also in a process that never draws. */
fun interface AfterSync {
    suspend fun run()
}
