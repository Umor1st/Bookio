package ru.bookio.bookio.di

import ru.bookio.bookio.domain.repository.StudentDirectoryRepository
import ru.bookio.bookio.domain.usecase.GetStudent
import ru.bookio.bookio.domain.usecase.ListStudents
import ru.bookio.bookio.domain.usecase.UpdateStudent

class StudentDirectoryDependencies(repository: StudentDirectoryRepository = FakeStudentRepository()) {
    val listStudents = ListStudents(repository)
    val getStudent = GetStudent(repository)
    val updateStudent = UpdateStudent(repository)
}
