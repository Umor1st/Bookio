package ru.bookio.bookio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import ru.bookio.bookio.di.AndroidAuthDependencies
import ru.bookio.bookio.data.local.selectedBookCover
import ru.bookio.bookio.presentation.auth.AuthRoute
import ru.bookio.bookio.presentation.auth.AuthViewModel
import ru.bookio.bookio.presentation.auth.AuthIntent
import ru.bookio.bookio.presentation.catalog.CatalogRoute
import ru.bookio.bookio.presentation.catalog.CatalogViewModel
import ru.bookio.bookio.presentation.catalog.CatalogIntent
import ru.bookio.bookio.presentation.studentapproval.StudentApprovalRoute
import ru.bookio.bookio.presentation.studentapproval.StudentApprovalViewModel
import ru.bookio.bookio.domain.model.UserRole
import ru.bookio.bookio.presentation.ui.theme.BookioTheme
import ru.bookio.bookio.presentation.reservations.ReservationViewModel
import ru.bookio.bookio.presentation.reservations.ReservationIntent
import ru.bookio.bookio.presentation.reservations.ReservationRoute
import ru.bookio.bookio.domain.model.ReservationGroup
import ru.bookio.bookio.presentation.reservationdecisions.LibrarianRequestsViewModel
import ru.bookio.bookio.presentation.reservationdecisions.LibrarianRequestsRoute
import ru.bookio.bookio.presentation.reservationdecisions.LibrarianRequestsIntent
import ru.bookio.bookio.presentation.studentdirectory.StudentDirectoryViewModel
import ru.bookio.bookio.presentation.studentdirectory.StudentDirectoryRoute
import ru.bookio.bookio.presentation.favorites.FavoritesRoute
import ru.bookio.bookio.presentation.favorites.FavoritesViewModel
import ru.bookio.bookio.presentation.reviews.ReviewsViewModel

class MainActivity : ComponentActivity() {
    companion object {
        internal var stagingTestModelFactory: ViewModelProvider.Factory? = null
    }

    private fun screenModels(factory: ViewModelProvider.Factory): ViewModelProvider {
        val testFactory = if (BuildConfig.DEBUG && BuildConfig.BUILD_TYPE == "staging") {
            stagingTestModelFactory
        } else null
        return ViewModelProvider(this, testFactory ?: factory)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val dependencies = AndroidAuthDependencies.get(applicationContext)
        val auth = screenModels(object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass == AuthViewModel::class.java)
                return AuthViewModel(
                    dependencies.login, dependencies.registerStudent, dependencies.restoreSession,
                    dependencies.logout, dependencies.observeAuthSession, dependencies.deleteOwnAccount,
                ) as T
            }
        })[AuthViewModel::class.java]
        setContent {
            BookioTheme {
                var showingApprovals by rememberSaveable { mutableStateOf(false) }
                var showingDirectory by rememberSaveable { mutableStateOf(false) }
                var showingFavorites by rememberSaveable { mutableStateOf(false) }
                var showingReservations by rememberSaveable { mutableStateOf(false) }
                var showingRequests by rememberSaveable { mutableStateOf(false) }
                var bookOpenedFromFavorites by rememberSaveable { mutableStateOf(false) }
                var resetCatalog by rememberSaveable { mutableStateOf(false) }
                val profileState = rememberSaveable { mutableStateOf(false) }
                var history by rememberSaveable { mutableStateOf("") }
                fun currentScreen(): String = when {
                    profileState.value -> "profile"
                    showingApprovals -> "approvals"
                    showingDirectory -> "directory"
                    showingRequests -> "requests"
                    showingFavorites -> "favorites"
                    showingReservations -> "reservations"
                    else -> "catalog"
                }
                fun showScreen(screen: String) {
                    profileState.value = screen == "profile"
                    showingApprovals = screen == "approvals"
                    showingDirectory = screen == "directory"
                    showingRequests = screen == "requests"
                    showingFavorites = screen == "favorites"
                    showingReservations = screen == "reservations"
                }
                fun navigate(screen: String) {
                    val current = currentScreen()
                    if (current != screen) {
                        history = listOf(history, current).filter { it.isNotEmpty() }.joinToString(",")
                        showScreen(screen)
                    }
                }
                fun goBack() {
                    val previous = history.substringAfterLast(',', history).ifEmpty { "catalog" }
                    history = history.substringBeforeLast(',', "")
                    showScreen(previous)
                }
                AuthRoute(auth, onAuthenticated = { showingApprovals = false; showingDirectory = false; showingReservations = false; showingRequests = false; showingFavorites = false; history = ""; profileState.value = false }, onStudents = { navigate("directory") }, onReservations = { navigate("reservations") }, onFavorites = { navigate("favorites") }, onRequests = { navigate("requests") }, profileState = profileState, onProfileBack = { goBack() }, onCatalog = { resetCatalog = true; bookOpenedFromFavorites = false; navigate("catalog") }, activeContent = { session, onProfile ->
                    run {
                        BackHandler(enabled = history.isNotEmpty()) { goBack() }
                        val catalogDependencies = AndroidAuthDependencies.getCatalog(applicationContext)
                        val catalog = screenModels(object : ViewModelProvider.Factory {
                            @Suppress("UNCHECKED_CAST")
                            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                require(modelClass == CatalogViewModel::class.java)
                                return CatalogViewModel(catalogDependencies.listBooks, catalogDependencies.getBook, catalogDependencies.listGenres, catalogDependencies.createBook, catalogDependencies.updateBook, catalogDependencies.archiveBook, catalogDependencies.restoreBook, AndroidAuthDependencies.getUploadBookCover(applicationContext), AndroidAuthDependencies.getFavorites(applicationContext).addFavorite, AndroidAuthDependencies.getFavorites(applicationContext).removeFavorite) as T
                            }
                        }).get("catalog-${session.user.id}", CatalogViewModel::class.java)
                        if (resetCatalog) {
                            LaunchedEffect(Unit) {
                                catalog.accept(CatalogIntent.CloseBook)
                                resetCatalog = false
                            }
                        }
                        val reviewDependencies = AndroidAuthDependencies.getReviews(applicationContext)
                        val reviews = screenModels(object : ViewModelProvider.Factory {
                            @Suppress("UNCHECKED_CAST")
                            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                require(modelClass == ReviewsViewModel::class.java)
                                return ReviewsViewModel(reviewDependencies.listBookReviews, reviewDependencies.saveMyReview, reviewDependencies.deleteMyReview) as T
                            }
                        }).get("reviews-${session.user.id}", ReviewsViewModel::class.java)
                        val reservationDependencies = AndroidAuthDependencies.getReservations(applicationContext)
                        val decisions = AndroidAuthDependencies.getReservationDecisions(applicationContext)
                        val reservations = screenModels(object : ViewModelProvider.Factory {
                            @Suppress("UNCHECKED_CAST")
                            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                require(modelClass == ReservationViewModel::class.java)
                                return ReservationViewModel(reservationDependencies.createReservation, reservationDependencies.listMyReservations, decisions.cancelReservation, reservationDependencies.getReservation) as T
                            }
                        }).get("reservations-${session.user.id}", ReservationViewModel::class.java)
                        val issuedBooks by reservations.issuedBooks.collectAsState()
                        val requestedBooks by reservations.requestedBooks.collectAsState()
                        val issuedBooksStatus by reservations.issuedBooksStatus.collectAsState()
                        val catalogState by catalog.state.collectAsState()
                        LaunchedEffect(showingReservations, showingFavorites, profileState.value, catalogState.detailOpen, catalogState.detail?.summary?.id) {
                            if (session.user.role == UserRole.STUDENT && !showingReservations && !showingFavorites && !profileState.value) reservations.refreshIssuedBooks()
                        }
                        LaunchedEffect(showingReservations) {
                            if (showingReservations && reservations.state.value.book == null) reservations.accept(ReservationIntent.Load(ReservationGroup.ACTIVE))
                        }
                        if (session.user.role == UserRole.LIBRARIAN && showingApprovals) {
                            val approvals = screenModels(object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    require(modelClass == StudentApprovalViewModel::class.java)
                                    return StudentApprovalViewModel(dependencies.loadPendingStudents, dependencies.decideStudentRegistration) as T
                                }
                            }).get("approvals-${session.user.id}", StudentApprovalViewModel::class.java)
                            StudentApprovalRoute(approvals, onBack = { goBack() }, onSignInRequired = { showingApprovals = false; auth.accept(AuthIntent.Restore) }, onProfile = { navigate("profile") }, onRequests = { navigate("requests") }, onCatalog = { navigate("catalog") })
                        } else if (session.user.role == UserRole.LIBRARIAN && showingDirectory) {
                            val directory = AndroidAuthDependencies.getStudentDirectory(applicationContext)
                            val students = screenModels(object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    require(modelClass == StudentDirectoryViewModel::class.java)
                                    return StudentDirectoryViewModel(directory.listStudents, directory.getStudent, directory.updateStudent) as T
                                }
                            }).get("directory-${session.user.id}", StudentDirectoryViewModel::class.java)
                            StudentDirectoryRoute(students, onCatalog = { navigate("catalog") }, onRequests = { navigate("requests") }, onProfile = { navigate("profile") }, onApprovals = { navigate("approvals") }, onSignInRequired = { showingDirectory = false; auth.accept(AuthIntent.Restore) })
                        } else if (session.user.role == UserRole.LIBRARIAN && showingRequests) {
                            val requests = screenModels(object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    require(modelClass == LibrarianRequestsViewModel::class.java)
                                    val circulation = AndroidAuthDependencies.getReservationCirculation(applicationContext)
                                    return LibrarianRequestsViewModel(reservationDependencies.listReservations, reservationDependencies.getReservation, decisions.approveReservation, decisions.rejectReservation, decisions.cancelReservation, circulation.issueReservation, circulation.completeReservation) as T
                                }
                            }).get("requests-${session.user.id}", LibrarianRequestsViewModel::class.java)
                            LaunchedEffect(requests) { requests.accept(LibrarianRequestsIntent.OpenList) }
                            LibrarianRequestsRoute(requests, onCatalog = { navigate("catalog"); catalog.accept(CatalogIntent.Retry) }, onStudents = { navigate("directory") }, onProfile = { navigate("profile") }, onSignInRequired = { showingRequests = false; auth.accept(AuthIntent.Restore) })
                        } else if (session.user.role == UserRole.STUDENT && showingFavorites) {
                            val favoritesDependencies = AndroidAuthDependencies.getFavorites(applicationContext)
                            val favorites = screenModels(object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    require(modelClass == FavoritesViewModel::class.java)
                                    return FavoritesViewModel(favoritesDependencies.listFavorites) as T
                                }
                            }).get("favorites-${session.user.id}", FavoritesViewModel::class.java)
                            FavoritesRoute(favorites, onCatalog = { bookOpenedFromFavorites = false; navigate("catalog"); catalog.accept(CatalogIntent.CloseBook) }, onProfile = { navigate("profile") }, onReservations = { navigate("reservations") }, onBook = { id -> navigate("catalog"); bookOpenedFromFavorites = true; catalog.accept(CatalogIntent.OpenBook(id)) }, onSignInRequired = { showingFavorites = false; auth.accept(AuthIntent.Restore) })
                        } else if (session.user.role == UserRole.STUDENT && showingReservations) {
                            ReservationRoute(reservations, onBack = { goBack(); catalog.accept(CatalogIntent.RetryBook); catalog.accept(CatalogIntent.Retry) }, onProfile = { navigate("profile") }, onSignInRequired = { showingReservations = false; auth.accept(AuthIntent.Restore) }, onFavorites = { navigate("favorites") }, reviewsViewModel = reviews, onCatalog = { bookOpenedFromFavorites = false; catalog.accept(CatalogIntent.CloseBook); navigate("catalog") })
                        } else {
                            CatalogRoute(catalog, librarian = session.user.role == UserRole.LIBRARIAN, onProfile = { navigate("profile") }, onSignInRequired = { auth.accept(AuthIntent.Restore) }, onStudents = { navigate("directory") }, onReserve = { reservations.accept(ReservationIntent.OpenCreate(it)); navigate("reservations") }, onReservations = { reservations.accept(ReservationIntent.Load(ReservationGroup.ACTIVE)); navigate("reservations") }, selectedCover = { uri -> applicationContext.contentResolver.selectedBookCover(uri) }, onRequests = { navigate("requests") }, onFavorites = { navigate("favorites") }, reviewsViewModel = reviews, onCloseBook = { if (bookOpenedFromFavorites) { bookOpenedFromFavorites = false; goBack() } }, issuedBookIds = issuedBooks, requestedBookIds = requestedBooks, onCatalogTab = { bookOpenedFromFavorites = false; catalog.accept(CatalogIntent.CloseBook) }, issuedBooksStatus = issuedBooksStatus, onRetryIssuedBooks = reservations::refreshIssuedBooks)
                        }
                    }
                })
            }
        }
    }
}
