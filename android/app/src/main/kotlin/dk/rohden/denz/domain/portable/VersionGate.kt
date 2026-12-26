package dk.rohden.denz.domain.portable

/**
 * Null when a file with [probe] can be read as a [format] file: its version is one of [versions] and, when it shares a
 * unit, the unit's type is in [importable].
 */
fun versionGate(
    probe: Probe,
    format: String,
    versions: Set<Int>,
    importable: Set<UnitType>,
): PortableError? {
    val version = probe.schemaVersion
    val unit = probe.rootType?.let(UnitType::fromCode)
    return when {
        probe.format != format || version == null -> PortableError.NotDenz
        version > versions.max() -> PortableError.NewerVersion
        versions.none { it.toLong() == version } -> PortableError.NotDenz
        unit != null && unit !in importable -> PortableError.UnsupportedUnit(unit)
        else -> null
    }
}
