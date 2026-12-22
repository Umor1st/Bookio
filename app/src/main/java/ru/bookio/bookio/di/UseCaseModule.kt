package ru.bookio.bookio.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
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
import ru.bookio.bookio.domain.usecase.AddFavorite
import ru.bookio.bookio.domain.usecase.ApproveReservation
import ru.bookio.bookio.domain.usecase.ArchiveBook
import ru.bookio.bookio.domain.usecase.CancelReservation
import ru.bookio.bookio.domain.usecase.CompleteReservation
import ru.bookio.bookio.domain.usecase.CreateBook
import ru.bookio.bookio.domain.usecase.CreateReservation
import ru.bookio.bookio.domain.usecase.DecideStudentRegistration
import ru.bookio.bookio.domain.usecase.DeleteMyReview
import ru.bookio.bookio.domain.usecase.DeleteOwnAccount
import ru.bookio.bookio.domain.usecase.GetBook
import ru.bookio.bookio.domain.usecase.GetCurrentSession
import ru.bookio.bookio.domain.usecase.GetReservation
import ru.bookio.bookio.domain.usecase.GetStudent
import ru.bookio.bookio.domain.usecase.IssueReservation
import ru.bookio.bookio.domain.usecase.ListBookReviews
import ru.bookio.bookio.domain.usecase.ListBooks
import ru.bookio.bookio.domain.usecase.ListFavorites
import ru.bookio.bookio.domain.usecase.ListGenres
import ru.bookio.bookio.domain.usecase.ListMyReservations
import ru.bookio.bookio.domain.usecase.ListReservations
import ru.bookio.bookio.domain.usecase.ListStudents
import ru.bookio.bookio.domain.usecase.LoadPendingStudents
import ru.bookio.bookio.domain.usecase.Login
import ru.bookio.bookio.domain.usecase.Logout
import ru.bookio.bookio.domain.usecase.ObserveAuthSession
import ru.bookio.bookio.domain.usecase.ReadCatalogBook
import ru.bookio.bookio.domain.usecase.ReadCatalogBooks
import ru.bookio.bookio.domain.usecase.ReadCatalogGenres
import ru.bookio.bookio.domain.usecase.RegisterStudent
import ru.bookio.bookio.domain.usecase.RejectReservation
import ru.bookio.bookio.domain.usecase.RemoveFavorite
import ru.bookio.bookio.domain.usecase.RestoreBook
import ru.bookio.bookio.domain.usecase.RestoreCatalog
import ru.bookio.bookio.domain.usecase.RestoreSession
import ru.bookio.bookio.domain.usecase.SaveMyReview
import ru.bookio.bookio.domain.usecase.UpdateBook
import ru.bookio.bookio.domain.usecase.UpdateStudent
import ru.bookio.bookio.domain.usecase.UploadBookCover

@Module
@InstallIn(SingletonComponent::class)
internal object UseCaseModule {
    @Provides
    fun readCatalogBook(catalog: CatalogReader): ReadCatalogBook = ReadCatalogBook(catalog)

    @Provides
    fun readCatalogBooks(catalog: CatalogReader): ReadCatalogBooks = ReadCatalogBooks(catalog)

    @Provides
    fun readCatalogGenres(catalog: CatalogReader): ReadCatalogGenres = ReadCatalogGenres(catalog)

    @Provides
    fun restoreCatalog(startup: CatalogStartup): RestoreCatalog = RestoreCatalog(startup)

    @Provides
    fun registerStudent(repository: AuthRepository): RegisterStudent = RegisterStudent(repository)

    @Provides
    fun login(repository: AuthRepository): Login = Login(repository)

    @Provides
    fun logout(repository: AuthRepository): Logout = Logout(repository)

    @Provides
    fun deleteOwnAccount(repository: AuthRepository): DeleteOwnAccount = DeleteOwnAccount(repository)

    @Provides
    fun restoreSession(repository: AuthRepository): RestoreSession = RestoreSession(repository)

    @Provides
    fun getCurrentSession(repository: AuthRepository): GetCurrentSession = GetCurrentSession(repository)

    @Provides
    fun observeAuthSession(repository: AuthRepository): ObserveAuthSession = ObserveAuthSession(repository)

    @Provides
    fun loadPendingStudents(repository: StudentRepository): LoadPendingStudents = LoadPendingStudents(repository)

    @Provides
    fun decideStudentRegistration(repository: StudentRepository): DecideStudentRegistration = DecideStudentRegistration(repository)

    @Provides
    fun listStudents(repository: StudentDirectoryRepository): ListStudents = ListStudents(repository)

    @Provides
    fun getStudent(repository: StudentDirectoryRepository): GetStudent = GetStudent(repository)

    @Provides
    fun updateStudent(repository: StudentDirectoryRepository): UpdateStudent = UpdateStudent(repository)

    @Provides
    fun listBooks(repository: BookRepository): ListBooks = ListBooks(repository)

    @Provides
    fun getBook(repository: BookRepository): GetBook = GetBook(repository)

    @Provides
    fun listGenres(repository: BookRepository): ListGenres = ListGenres(repository)

    @Provides
    fun createBook(repository: BookRepository): CreateBook = CreateBook(repository)

    @Provides
    fun updateBook(repository: BookRepository): UpdateBook = UpdateBook(repository)

    @Provides
    fun archiveBook(repository: BookRepository): ArchiveBook = ArchiveBook(repository)

    @Provides
    fun restoreBook(repository: BookRepository): RestoreBook = RestoreBook(repository)

    @Provides
    fun listFavorites(repository: FavoritesRepository): ListFavorites = ListFavorites(repository)

    @Provides
    fun addFavorite(repository: FavoritesRepository): AddFavorite = AddFavorite(repository)

    @Provides
    fun removeFavorite(repository: FavoritesRepository): RemoveFavorite = RemoveFavorite(repository)

    @Provides
    fun listBookReviews(repository: ReviewRepository): ListBookReviews = ListBookReviews(repository)

    @Provides
    fun saveMyReview(repository: ReviewRepository): SaveMyReview = SaveMyReview(repository)

    @Provides
    fun deleteMyReview(repository: ReviewRepository): DeleteMyReview = DeleteMyReview(repository)

    @Provides
    fun uploadBookCover(repository: BookCoverRepository): UploadBookCover = UploadBookCover(repository)

    @Provides
    fun createReservation(repository: ReservationCreator): CreateReservation = CreateReservation(repository)

    @Provides
    fun listMyReservations(repository: ReservationReader): ListMyReservations = ListMyReservations(repository)

    @Provides
    fun listReservations(repository: ReservationReader): ListReservations = ListReservations(repository)

    @Provides
    fun getReservation(repository: ReservationReader): GetReservation = GetReservation(repository)

    @Provides
    fun approveReservation(repository: ReservationDecisions): ApproveReservation = ApproveReservation(repository)

    @Provides
    fun rejectReservation(repository: ReservationDecisions): RejectReservation = RejectReservation(repository)

    @Provides
    fun cancelReservation(repository: ReservationDecisions): CancelReservation = CancelReservation(repository)

    @Provides
    fun issueReservation(repository: ReservationCirculation): IssueReservation = IssueReservation(repository)

    @Provides
    fun completeReservation(repository: ReservationCirculation): CompleteReservation = CompleteReservation(repository)
}
