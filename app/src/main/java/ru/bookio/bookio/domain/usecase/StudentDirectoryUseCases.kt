package ru.bookio.bookio.domain.usecase

import java.util.UUID
import ru.bookio.bookio.domain.model.StudentProfilePatch
import ru.bookio.bookio.domain.repository.StudentDirectoryQuery
import ru.bookio.bookio.domain.repository.StudentDirectoryRepository

class ListStudents(private val repository: StudentDirectoryRepository) {
    suspend operator fun invoke(query: StudentDirectoryQuery = StudentDirectoryQuery()) =
        repository.listStudents(query)
}

class GetStudent(private val repository: StudentDirectoryRepository) {
    suspend operator fun invoke(studentId: UUID) = repository.getStudent(studentId)
}

class UpdateStudent(private val repository: StudentDirectoryRepository) {
    suspend operator fun invoke(studentId: UUID, patch: StudentProfilePatch) =
        repository.updateStudent(studentId, patch)
}
