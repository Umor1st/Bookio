package ru.bookio.bookio.di

import ru.bookio.bookio.domain.repository.AuthRepository
import ru.bookio.bookio.domain.repository.StudentRepository
import ru.bookio.bookio.domain.usecase.DecideStudentRegistration
import ru.bookio.bookio.domain.usecase.DeleteOwnAccount
import ru.bookio.bookio.domain.usecase.GetCurrentSession
import ru.bookio.bookio.domain.usecase.LoadPendingStudents
import ru.bookio.bookio.domain.usecase.Login
import ru.bookio.bookio.domain.usecase.Logout
import ru.bookio.bookio.domain.usecase.ObserveAuthSession
import ru.bookio.bookio.domain.usecase.RegisterStudent
import ru.bookio.bookio.domain.usecase.RestoreSession

class AuthDependencies(
    repository: AuthRepository = FakeAuthRepository(),
    studentRepository: StudentRepository = FakeStudentRepository(),
) {
    val registerStudent = RegisterStudent(repository)
    val login = Login(repository)
    val logout = Logout(repository)
    val deleteOwnAccount = DeleteOwnAccount(repository)
    val getCurrentSession = GetCurrentSession(repository)
    val restoreSession = RestoreSession(repository)
    val observeAuthSession = ObserveAuthSession(repository)
    val loadPendingStudents = LoadPendingStudents(studentRepository)
    val decideStudentRegistration = DecideStudentRegistration(studentRepository)
}
