# MSAL's JWT library (nimbus-jose-jwt) has optional Edwards-curve and XChaCha algorithms that need Google Tink,
# which MSAL does not depend on and never calls.
-dontwarn com.google.crypto.tink.subtle.Ed25519Sign$KeyPair
-dontwarn com.google.crypto.tink.subtle.Ed25519Sign
-dontwarn com.google.crypto.tink.subtle.Ed25519Verify
-dontwarn com.google.crypto.tink.subtle.X25519
-dontwarn com.google.crypto.tink.subtle.XChaCha20Poly1305
