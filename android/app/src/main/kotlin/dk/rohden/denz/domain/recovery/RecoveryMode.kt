package dk.rohden.denz.domain.recovery

enum class RecoveryMode(
    val code: String,
) {
    OFF("off"),
    WARN("warn"),
    REFUSE("refuse"),
    ;

    companion object {
        fun fromCode(code: String): RecoveryMode = entries.firstOrNull { it.code == code } ?: WARN
    }
}
