package dk.rohden.denz.di

import java.util.UUID

fun interface IdGenerator {
    fun newId(): String
}

class RandomUuidGenerator : IdGenerator {
    override fun newId(): String = UUID.randomUUID().toString()
}
