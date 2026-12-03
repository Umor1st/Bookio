package ru.bookio.bookio.presentation.auth

import org.junit.Assert.*
import org.junit.Test

class AuthValidationTest {
    @Test fun loginRejectsInvalidFormatAndAcceptsValidCredentials() {
        assertFalse(AuthState(page = AuthPage.LOGIN, login = "имя", password = "Password1").canSubmit())
        assertFalse(AuthState(page = AuthPage.LOGIN, login = "student", password = "пароль123").canSubmit())
        assertTrue(AuthState(page = AuthPage.LOGIN, login = "student", password = "Password1").canSubmit())
    }
    @Test fun registrationRequiresValidClassMatchingPasswordsAndBothConsents() {
        val valid = AuthState(page = AuthPage.REGISTER, login = "student", password = "Password1", repeatPassword = "Password1", lastName = "Иванова", firstName = "Анна", schoolClass = "8А", acceptedTerms = true, acceptedDataProcessing = true)
        assertTrue(valid.canSubmit())
        assertFalse(valid.copy(schoolClass = "12А").canSubmit())
        assertFalse(valid.copy(repeatPassword = "Password2").canSubmit())
        assertFalse(valid.copy(acceptedDataProcessing = false).canSubmit())
        assertFalse(valid.copy(lastName = " ").canSubmit())
    }
}
