package dk.rohden.denz.testing

/** The bytes of a committed file under `test/resources/portable`. */
fun portableResource(path: String): ByteArray =
    checkNotNull(Thread.currentThread().contextClassLoader?.getResourceAsStream("portable/$path")) { "No $path" }
        .use { it.readBytes() }
