package dk.rohden.denz.auth

import java.io.File
import java.security.KeyStore
import java.security.cert.Certificate

fun committedSigningCertificate(): Certificate? =
    KeyStore
        .getInstance(File("../keystores/debug.keystore"), "android".toCharArray())
        .getCertificate("androiddebugkey")
