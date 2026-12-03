package ru.bookio.bookio.data.repository

import java.util.UUID
import ru.bookio.bookio.data.remote.RemoteApiFailure
import ru.bookio.bookio.data.remote.StudentRemoteDataSource
import ru.bookio.bookio.domain.model.StudentApprovalDecision
import ru.bookio.bookio.domain.model.StudentProfilePatch
import ru.bookio.bookio.domain.repository.StudentDirectoryQuery
import ru.bookio.bookio.domain.repository.StudentDirectoryRepository
import ru.bookio.bookio.domain.repository.StudentError
import ru.bookio.bookio.domain.repository.StudentListQuery
import ru.bookio.bookio.domain.repository.StudentRepository
import ru.bookio.bookio.domain.repository.StudentResult

internal class DefaultStudentRepository(
    private val remote: StudentRemoteDataSource,
    private val protectedRequests: ProtectedRequests,
) : StudentRepository, StudentDirectoryRepository {
    override suspend fun listStudents(query: StudentListQuery) =
        listStudents(StudentDirectoryQuery(accountStatus = query.accountStatus, limit = query.limit, offset = query.offset))

    override suspend fun listStudents(query: StudentDirectoryQuery) = withSession { token ->
        remote.list(token, query)
    }

    override suspend fun getStudent(studentId: UUID) =
        withSession { token -> remote.get(token, studentId) }

    override suspend fun updateStudent(studentId: UUID, patch: StudentProfilePatch) =
        withSession { token -> remote.update(token, studentId, patch) }

    override suspend fun updateStudentStatus(studentId: UUID, decision: StudentApprovalDecision) =
        withSession { token -> remote.updateStatus(token, studentId, decision) }

    private suspend fun <T> withSession(request: suspend (String) -> T): StudentResult<T> = try {
        StudentResult.Success(protectedRequests.run(request))
    } catch (failure: RemoteApiFailure) {
        StudentResult.Failure(failure.toStudentError())
    }

    private fun RemoteApiFailure.toStudentError(): StudentError = when {
        isTemporary -> StudentError.TEMPORARY_FAILURE
        httpStatus == 400 && apiCode == "INVALID_DATA" -> StudentError.INVALID_DATA
        isInvalidSession -> StudentError.INVALID_SESSION
        httpStatus == 403 && apiCode == "FORBIDDEN" -> StudentError.FORBIDDEN
        isAccountNotApproved -> StudentError.ACCOUNT_NOT_APPROVED
        httpStatus == 404 && apiCode == "STUDENT_NOT_FOUND" -> StudentError.STUDENT_NOT_FOUND
        httpStatus == 409 && apiCode == "INVALID_ACCOUNT_STATE" -> StudentError.INVALID_ACCOUNT_STATE
        else -> StudentError.UNKNOWN
    }
}
