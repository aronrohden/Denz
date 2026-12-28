package dk.rohden.denz.domain.program

private val Program.sessions: Sequence<Session>
    get() = phases.asSequence().flatMap { it.days }.flatMap { it.sessions }

fun Program.block(blockId: String): Block? = sessions.flatMap { it.blocks }.firstOrNull { it.id == blockId }

fun Program.sessionOfBlock(blockId: String): Session? =
    sessions.firstOrNull { session -> session.blocks.any { it.id == blockId } }

internal fun Program.mapSessions(change: (Session) -> Session) =
    mapDays { day -> day.copy(sessions = day.sessions.map(change)) }

internal fun Program.withBlock(
    blockId: String,
    change: (Block) -> Block,
) = mapSessions { session -> session.copy(blocks = session.blocks.map { if (it.id == blockId) change(it) else it }) }
