package ru.bookio.bookio.domain.model

import java.util.UUID

data class Student(
    val id: UUID,
    val login: String,
    val lastName: String,
    val firstName: String,
    val middleName: String?,
    val grade: Int,
    val classLetter: String,
    val status: AccountStatus,
    val hasOverdue: Boolean,
) {
    val role: UserRole get() = UserRole.STUDENT
}

data class StudentPage(
    val items: List<Student>,
    val total: Int,
    val limit: Int,
    val offset: Int,
)

data class StudentProfilePatch(
    val lastName: String? = null,
    val firstName: String? = null,
    val middleName: MiddleNamePatch = MiddleNamePatch.Unchanged,
    val grade: Int? = null,
    val classLetter: String? = null,
)

sealed interface MiddleNamePatch {
    data object Unchanged : MiddleNamePatch

    /** Значение null, пустая строка или строка из одних пробельных символов очищает отчество. */
    data class Set(val value: String?) : MiddleNamePatch
}

enum class StudentApprovalDecision(val status: AccountStatus) {
    APPROVE(AccountStatus.ACTIVE),
    REJECT(AccountStatus.REJECTED),
}
