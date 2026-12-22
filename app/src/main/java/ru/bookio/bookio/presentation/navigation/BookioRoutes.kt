package ru.bookio.bookio.presentation.navigation

internal object BookioRoutes {
    const val CATALOG = "catalog"
    const val BOOK = "book/{bookId}"
    const val FAVORITES = "favorites"
    const val RESERVATIONS = "reservations"
    const val REQUESTS = "requests"
    const val STUDENTS = "directory"
    const val APPROVALS = "approvals"
    const val PROFILE = "profile"

    fun book(id: java.util.UUID): String = "book/$id"
}
