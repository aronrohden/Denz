package dk.rohden.denz.testing

import java.io.File

/** A file of `backend/contracts`, which the app and the backend share. */
internal fun contract(path: String): File = File(checkNotNull(System.getProperty("denz.contracts")), path)
