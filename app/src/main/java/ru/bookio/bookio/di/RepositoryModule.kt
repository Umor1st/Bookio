package ru.bookio.bookio.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import ru.bookio.bookio.data.local.AndroidBookCoverPreparer
import ru.bookio.bookio.data.local.EncryptedTokenStore
import ru.bookio.bookio.data.local.CatalogCache
import ru.bookio.bookio.data.remote.AuthRemoteDataSource
import ru.bookio.bookio.data.remote.BookRemoteDataSource
import ru.bookio.bookio.data.remote.ReservationRemoteDataSource
import ru.bookio.bookio.data.remote.StudentRemoteDataSource
import ru.bookio.bookio.data.repository.DefaultAuthRepository
import ru.bookio.bookio.data.repository.DefaultBookCoverRepository
import ru.bookio.bookio.data.repository.DefaultBookRepository
import ru.bookio.bookio.data.repository.DefaultReservationRepository
import ru.bookio.bookio.data.repository.DefaultReviewRepository
import ru.bookio.bookio.data.repository.DefaultStudentRepository
import ru.bookio.bookio.data.repository.ProtectedRequests
import ru.bookio.bookio.domain.repository.AuthRepository
import ru.bookio.bookio.domain.repository.BookCoverRepository
import ru.bookio.bookio.domain.repository.BookRepository
import ru.bookio.bookio.domain.repository.CatalogReader
import ru.bookio.bookio.domain.repository.CatalogStartup
import ru.bookio.bookio.domain.repository.FavoritesRepository
import ru.bookio.bookio.domain.repository.ReservationCirculation
import ru.bookio.bookio.domain.repository.ReservationCreator
import ru.bookio.bookio.domain.repository.ReservationDecisions
import ru.bookio.bookio.domain.repository.ReservationReader
import ru.bookio.bookio.domain.repository.ReviewRepository
import ru.bookio.bookio.domain.repository.StudentDirectoryRepository
import ru.bookio.bookio.domain.repository.StudentRepository

@Module
@InstallIn(SingletonComponent::class)
internal object RepositoryModule {
    @Provides
    @Singleton
    fun auth(remote: AuthRemoteDataSource, tokens: EncryptedTokenStore, cache: CatalogCache): DefaultAuthRepository =
        DefaultAuthRepository(remote, tokens, cache = cache)

    @Provides
    @Singleton
    fun protectedRequests(auth: DefaultAuthRepository): ProtectedRequests = ProtectedRequests(auth)

    @Provides
    @Singleton
    fun books(remote: BookRemoteDataSource, requests: ProtectedRequests, cache: CatalogCache): DefaultBookRepository =
        DefaultBookRepository(remote, requests, cache)

    @Provides
    fun catalogReader(repository: DefaultBookRepository): CatalogReader = repository

    @Provides
    fun catalogStartup(repository: DefaultAuthRepository): CatalogStartup = repository

    @Provides
    @Singleton
    fun students(remote: StudentRemoteDataSource, requests: ProtectedRequests): DefaultStudentRepository =
        DefaultStudentRepository(remote, requests)

    @Provides
    @Singleton
    fun reservations(remote: ReservationRemoteDataSource, requests: ProtectedRequests): DefaultReservationRepository =
        DefaultReservationRepository(remote, requests)

    @Provides
    fun coverPreparer(): AndroidBookCoverPreparer = AndroidBookCoverPreparer

    @Provides
    @Singleton
    fun covers(
        remote: BookRemoteDataSource,
        requests: ProtectedRequests,
        preparer: AndroidBookCoverPreparer,
    ): DefaultBookCoverRepository = DefaultBookCoverRepository(remote, requests, preparer::prepare)

    @Provides
    @Singleton
    fun reviews(remote: BookRemoteDataSource, requests: ProtectedRequests): DefaultReviewRepository =
        DefaultReviewRepository(remote, requests)
}

@Module
@InstallIn(SingletonComponent::class)
internal interface RepositoryBindings {
    @Binds
    fun authRepository(repository: DefaultAuthRepository): AuthRepository

    @Binds
    fun bookRepository(repository: DefaultBookRepository): BookRepository

    @Binds
    fun favoritesRepository(repository: DefaultBookRepository): FavoritesRepository

    @Binds
    fun studentRepository(repository: DefaultStudentRepository): StudentRepository

    @Binds
    fun studentDirectoryRepository(repository: DefaultStudentRepository): StudentDirectoryRepository

    @Binds
    fun reservationCreator(repository: DefaultReservationRepository): ReservationCreator

    @Binds
    fun reservationReader(repository: DefaultReservationRepository): ReservationReader

    @Binds
    fun reservationDecisions(repository: DefaultReservationRepository): ReservationDecisions

    @Binds
    fun reservationCirculation(repository: DefaultReservationRepository): ReservationCirculation

    @Binds
    fun bookCoverRepository(repository: DefaultBookCoverRepository): BookCoverRepository

    @Binds
    fun reviewRepository(repository: DefaultReviewRepository): ReviewRepository
}
