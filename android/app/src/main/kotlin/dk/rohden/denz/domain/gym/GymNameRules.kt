package dk.rohden.denz.domain.gym

import dk.rohden.denz.domain.exercise.ExistingName
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.validateName

/**
 * The trimmed gym name, or why it cannot be stored. [others] are the names of the other live gyms. The rules are those
 * of the other names a user gives, and no gym is ever archived.
 */
fun validateGymName(
    input: String,
    others: List<String>,
): NameResult = validateName(input, others.map { ExistingName(it, archived = false) })
