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

enum class StudentApprovalDecision(val status: AccountStatus) {
    APPROVE(AccountStatus.ACTIVE),
    REJECT(AccountStatus.REJECTED),
}
