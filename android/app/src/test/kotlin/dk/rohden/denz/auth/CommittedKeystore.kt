package dk.rohden.denz.auth

import java.io.File
import java.security.KeyStore
<<<<<<< HEAD
import java.security.MessageDigest
import java.security.cert.Certificate
import java.util.Base64
=======
import java.security.cert.Certificate
>>>>>>> origin/main

fun committedSigningCertificate(): Certificate? =
    KeyStore
        .getInstance(File("../keystores/debug.keystore"), "android".toCharArray())
        .getCertificate("androiddebugkey")
<<<<<<< HEAD

/** The form Android, MSAL and the app registration use: the base64 SHA-1 of the signing certificate. */
fun committedSignatureHash(): String {
    val certificate = checkNotNull(committedSigningCertificate()).encoded
    return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest(certificate))
}
=======
>>>>>>> origin/main
