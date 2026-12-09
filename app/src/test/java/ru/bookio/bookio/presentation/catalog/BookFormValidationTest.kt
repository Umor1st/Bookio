package ru.bookio.bookio.presentation.catalog

import org.junit.Assert.*
import org.junit.Test

class BookFormValidationTest {
    private val valid = BookForm(title = "Книга", authors = "Иван Иванов", genres = "Сказка", publisher = "АСТ", year = "2022", copies = "2")

    @Test fun requiredFieldsAndRangesControlSaving() {
        assertTrue(valid.isValid())
        assertFalse(valid.copy(title = " ").isValid())
        assertFalse(valid.copy(authors = "Автор, ").isValid())
        assertFalse(valid.copy(year = "2101").isValid())
        assertFalse(valid.copy(copies = "-1").isValid())
        assertFalse(valid.copy(isbn = "не ISBN").isValid())
    }

    @Test fun optionalFieldsMayBeEmptyAndZeroCopiesAllowed() {
        assertTrue(valid.copy(copies = "0", isbn = "", series = "", description = "").isValid())
    }
}
