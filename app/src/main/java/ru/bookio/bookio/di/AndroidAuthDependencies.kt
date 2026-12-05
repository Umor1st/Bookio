package ru.bookio.bookio.di

import android.content.Context
import java.io.File
import ru.bookio.bookio.BuildConfig
import ru.bookio.bookio.data.local.AndroidBookCoverPreparer
import ru.bookio.bookio.data.local.AndroidSessionKey
import ru.bookio.bookio.data.local.EncryptedTokenStore
import ru.bookio.bookio.data.remote.AuthRemoteDataSource
import ru.bookio.bookio.data.remote.BookRemoteDataSource
import ru.bookio.bookio.data.remote.ReservationRemoteDataSource
import ru.bookio.bookio.data.remote.StudentRemoteDataSource
import ru.bookio.bookio.data.remote.createBookioHttpClient
import ru.bookio.bookio.data.repository.DefaultAuthRepository
import ru.bookio.bookio.data.repository.DefaultBookCoverRepository
import ru.bookio.bookio.data.repository.DefaultBookRepository
import ru.bookio.bookio.data.repository.DefaultReservationRepository
import ru.bookio.bookio.data.repository.DefaultReviewRepository
import ru.bookio.bookio.data.repository.DefaultStudentRepository
import ru.bookio.bookio.data.repository.ProtectedRequests
import ru.bookio.bookio.domain.usecase.UploadBookCover

object AndroidAuthDependencies {
    private class Dependencies(
        val auth: AuthDependencies,
        val studentDirectory: StudentDirectoryDependencies,
        val catalog: CatalogDependencies,
        val favorites: FavoritesDependencies,
        val uploadBookCover: UploadBookCover,
        val reservations: ReservationDependencies,
        val reservationDecisions: ReservationDecisionDependencies,
        val reservationCirculation: ReservationCirculationDependencies,
        val reviews: ReviewDependencies,
    )

    private var instance: Dependencies? = null

    fun get(context: Context): AuthDependencies = dependencies(context).auth

    fun getStudentDirectory(context: Context): StudentDirectoryDependencies = dependencies(context).studentDirectory

    fun getCatalog(context: Context): CatalogDependencies = dependencies(context).catalog

    fun getFavorites(context: Context): FavoritesDependencies = dependencies(context).favorites

    fun getReviews(context: Context): ReviewDependencies = dependencies(context).reviews

    fun getUploadBookCover(context: Context): UploadBookCover = dependencies(context).uploadBookCover

    fun getReservations(context: Context): ReservationDependencies = dependencies(context).reservations

    fun getReservationDecisions(context: Context): ReservationDecisionDependencies =
        dependencies(context).reservationDecisions

    fun getReservationCirculation(context: Context): ReservationCirculationDependencies =
        dependencies(context).reservationCirculation

    @Synchronized
    private fun dependencies(context: Context): Dependencies =
        instance ?: createDependencies(context.applicationContext).also { instance = it }

    private fun createDependencies(context: Context): Dependencies {
        val origin = BuildConfig.API_ORIGIN
        val tokens = EncryptedTokenStore(
            File(context.noBackupFilesDir, "bookio-auth-session"),
            AndroidSessionKey(),
            origin,
        )
        val client = createBookioHttpClient()
        val auth = DefaultAuthRepository(AuthRemoteDataSource(client, origin), tokens)
        val protectedRequests = ProtectedRequests(auth)
        val students = DefaultStudentRepository(StudentRemoteDataSource(client, origin), protectedRequests)
        val bookRemote = BookRemoteDataSource(client, origin)
        val books = DefaultBookRepository(bookRemote, protectedRequests)
        val covers = DefaultBookCoverRepository(bookRemote, protectedRequests, AndroidBookCoverPreparer::prepare)
        val reservations = DefaultReservationRepository(ReservationRemoteDataSource(client, origin), protectedRequests)
        return Dependencies(
            auth = AuthDependencies(auth, students),
            studentDirectory = StudentDirectoryDependencies(students),
            catalog = CatalogDependencies(books),
            favorites = FavoritesDependencies(books),
            uploadBookCover = UploadBookCover(covers),
            reservations = ReservationDependencies(creator = reservations, reader = reservations),
            reservationDecisions = ReservationDecisionDependencies(reservations),
            reservationCirculation = ReservationCirculationDependencies(reservations),
            reviews = ReviewDependencies(DefaultReviewRepository(bookRemote, protectedRequests)),
        )
    }
}
