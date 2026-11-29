package ru.bookio.bookio.domain.usecase

import java.util.UUID
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.StudentApprovalDecision
import ru.bookio.bookio.domain.repository.StudentListQuery
import ru.bookio.bookio.domain.repository.StudentRepository

class LoadPendingStudents(private val repository: StudentRepository) {
    suspend operator fun invoke(limit: Int = 20, offset: Int = 0) =
        repository.listStudents(StudentListQuery(AccountStatus.PENDING, limit, offset))
}

class DecideStudentRegistration(private val repository: StudentRepository) {
    suspend operator fun invoke(studentId: UUID, decision: StudentApprovalDecision) =
        repository.updateStudentStatus(studentId, decision)
}
