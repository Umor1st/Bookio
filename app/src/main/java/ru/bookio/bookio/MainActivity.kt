package ru.bookio.bookio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import ru.bookio.bookio.data.local.selectedBookCover
import ru.bookio.bookio.di.AndroidAuthDependencies
import ru.bookio.bookio.domain.model.UserRole
import ru.bookio.bookio.presentation.auth.AuthIntent
import ru.bookio.bookio.presentation.auth.AuthRoute
import ru.bookio.bookio.presentation.auth.AuthViewModel
import ru.bookio.bookio.presentation.catalog.CatalogRoute
import ru.bookio.bookio.presentation.catalog.CatalogViewModel
import ru.bookio.bookio.presentation.ui.theme.BookioTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val dependencies = AndroidAuthDependencies.get(applicationContext)
        val auth = ViewModelProvider(this, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = AuthViewModel(
                dependencies.login, dependencies.registerStudent, dependencies.restoreSession,
                dependencies.logout, dependencies.observeAuthSession, dependencies.deleteOwnAccount,
            ) as T
        })[AuthViewModel::class.java]
        setContent {
            BookioTheme {
                val showingReservations = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
                val showingRequests = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
                AuthRoute(auth, onAuthenticated = { showingReservations.value = false; showingRequests.value = false },
                    onReservations = { showingReservations.value = true }, onRequests = { showingRequests.value = true },
                    activeContent = { session, onProfile ->
                        val d = AndroidAuthDependencies.getCatalog(applicationContext)
                        val catalog = ViewModelProvider(this, object : ViewModelProvider.Factory {
                            @Suppress("UNCHECKED_CAST")
                            override fun <T : ViewModel> create(modelClass: Class<T>): T = CatalogViewModel(
                                d.listBooks, d.getBook, d.listGenres, d.createBook, d.updateBook,
                                d.archiveBook, d.restoreBook, AndroidAuthDependencies.getUploadBookCover(applicationContext),
                            ) as T
                        }).get("catalog-${session.user.id}", CatalogViewModel::class.java)
                        val reservationsData = AndroidAuthDependencies.getReservations(applicationContext)
                        val decisions = AndroidAuthDependencies.getReservationDecisions(applicationContext)
                        val reservations = ViewModelProvider(this, object : ViewModelProvider.Factory {
                            @Suppress("UNCHECKED_CAST")
                            override fun <T : ViewModel> create(modelClass: Class<T>): T = ru.bookio.bookio.presentation.reservations.ReservationViewModel(
                                reservationsData.createReservation, reservationsData.listMyReservations, decisions.cancelReservation, reservationsData.getReservation,
                            ) as T
                        }).get("reservations-${session.user.id}", ru.bookio.bookio.presentation.reservations.ReservationViewModel::class.java)
                        if (session.user.role == UserRole.LIBRARIAN && showingRequests.value) {
                            val requests = ViewModelProvider(this, object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    val circulation = AndroidAuthDependencies.getReservationCirculation(applicationContext)
                                    return ru.bookio.bookio.presentation.reservationdecisions.LibrarianRequestsViewModel(
                                        reservationsData.listReservations, reservationsData.getReservation, decisions.approveReservation,
                                        decisions.rejectReservation, decisions.cancelReservation, circulation.issueReservation, circulation.completeReservation,
                                    ) as T
                                }
                            }).get("requests-${session.user.id}", ru.bookio.bookio.presentation.reservationdecisions.LibrarianRequestsViewModel::class.java)
                            androidx.compose.runtime.LaunchedEffect(requests) { requests.accept(ru.bookio.bookio.presentation.reservationdecisions.LibrarianRequestsIntent.OpenList) }
                            ru.bookio.bookio.presentation.reservationdecisions.LibrarianRequestsRoute(requests,
                                onCatalog = { showingRequests.value = false; catalog.accept(ru.bookio.bookio.presentation.catalog.CatalogIntent.Retry) },
                                onStudents = null, onProfile = { showingRequests.value = false; onProfile() },
                                onSignInRequired = { showingRequests.value = false; auth.accept(AuthIntent.Restore) })
                        } else if (session.user.role == UserRole.STUDENT && showingReservations.value) {
                            androidx.compose.runtime.LaunchedEffect(reservations) {
                                if (reservations.state.value.book == null) reservations.accept(ru.bookio.bookio.presentation.reservations.ReservationIntent.Load(ru.bookio.bookio.domain.model.ReservationGroup.ACTIVE))
                            }
                            ru.bookio.bookio.presentation.reservations.ReservationRoute(reservations,
                                onBack = { showingReservations.value = false; catalog.accept(ru.bookio.bookio.presentation.catalog.CatalogIntent.RetryBook); catalog.accept(ru.bookio.bookio.presentation.catalog.CatalogIntent.Retry) },
                                onProfile = { showingReservations.value = false; onProfile() },
                                onSignInRequired = { showingReservations.value = false; auth.accept(AuthIntent.Restore) })
                        } else {
                            CatalogRoute(catalog, librarian = session.user.role == UserRole.LIBRARIAN, onProfile = onProfile,
                                onSignInRequired = { auth.accept(AuthIntent.Restore) },
                                onReserve = { reservations.accept(ru.bookio.bookio.presentation.reservations.ReservationIntent.OpenCreate(it)); showingReservations.value = true },
                                onReservations = { reservations.accept(ru.bookio.bookio.presentation.reservations.ReservationIntent.Load(ru.bookio.bookio.domain.model.ReservationGroup.ACTIVE)); showingReservations.value = true },
                                selectedCover = { uri -> applicationContext.contentResolver.selectedBookCover(uri) }, onRequests = { showingRequests.value = true })
                        }
                    })
            }
        }
    }
}

/* Навигация последующих этапов сохранена до подключения их экранов.

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val dependencies = AndroidAuthDependencies.get(applicationContext)
        val auth = ViewModelProvider(this, object : ViewModelProvider.Factory {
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
                AuthRoute(auth, onAuthenticated = { showingApprovals = false; showingDirectory = false; showingReservations = false; showingRequests = false; showingFavorites = false }, onStudents = { showingRequests = false; showingApprovals = false; showingDirectory = true }, onReservations = { showingFavorites = false; showingReservations = true }, onFavorites = { showingReservations = false; showingFavorites = true }, onRequests = { showingApprovals = false; showingDirectory = false; showingRequests = true }, activeContent = { session, onProfile ->
                    run {
                        val catalogDependencies = AndroidAuthDependencies.getCatalog(applicationContext)
                        val catalog = ViewModelProvider(this, object : ViewModelProvider.Factory {
                            @Suppress("UNCHECKED_CAST")
                            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                require(modelClass == CatalogViewModel::class.java)
                                return CatalogViewModel(catalogDependencies.listBooks, catalogDependencies.getBook, catalogDependencies.listGenres, catalogDependencies.createBook, catalogDependencies.updateBook, catalogDependencies.archiveBook, catalogDependencies.restoreBook, AndroidAuthDependencies.getUploadBookCover(applicationContext), AndroidAuthDependencies.getFavorites(applicationContext).addFavorite, AndroidAuthDependencies.getFavorites(applicationContext).removeFavorite) as T
                            }
                        }).get("catalog-${session.user.id}", CatalogViewModel::class.java)
                        val reviewDependencies = AndroidAuthDependencies.getReviews(applicationContext)
                        val reviews = ViewModelProvider(this, object : ViewModelProvider.Factory {
                            @Suppress("UNCHECKED_CAST")
                            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                require(modelClass == ReviewsViewModel::class.java)
                                return ReviewsViewModel(reviewDependencies.listBookReviews, reviewDependencies.saveMyReview, reviewDependencies.deleteMyReview) as T
                            }
                        }).get("reviews-${session.user.id}", ReviewsViewModel::class.java)
                        val reservationDependencies = AndroidAuthDependencies.getReservations(applicationContext)
                        val decisions = AndroidAuthDependencies.getReservationDecisions(applicationContext)
                        val reservations = ViewModelProvider(this, object : ViewModelProvider.Factory {
                            @Suppress("UNCHECKED_CAST")
                            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                require(modelClass == ReservationViewModel::class.java)
                                return ReservationViewModel(reservationDependencies.createReservation, reservationDependencies.listMyReservations, decisions.cancelReservation, reservationDependencies.getReservation) as T
                            }
                        }).get("reservations-${session.user.id}", ReservationViewModel::class.java)
                        LaunchedEffect(showingReservations) {
                            if (showingReservations && reservations.state.value.book == null) reservations.accept(ReservationIntent.Load(ReservationGroup.ACTIVE))
                        }
                        if (session.user.role == UserRole.LIBRARIAN && showingApprovals) {
                            val approvals = ViewModelProvider(this, object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    require(modelClass == StudentApprovalViewModel::class.java)
                                    return StudentApprovalViewModel(dependencies.loadPendingStudents, dependencies.decideStudentRegistration) as T
                                }
                            }).get("approvals-${session.user.id}", StudentApprovalViewModel::class.java)
                            StudentApprovalRoute(approvals, onBack = { showingApprovals = false; showingDirectory = true }, onSignInRequired = { showingApprovals = false; auth.accept(AuthIntent.Restore) }, onProfile = { showingApprovals = false; onProfile() }, onRequests = { showingApprovals = false; showingRequests = true }, onCatalog = { showingApprovals = false; showingDirectory = false })
                        } else if (session.user.role == UserRole.LIBRARIAN && showingDirectory) {
                            val directory = AndroidAuthDependencies.getStudentDirectory(applicationContext)
                            val students = ViewModelProvider(this, object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    require(modelClass == StudentDirectoryViewModel::class.java)
                                    return StudentDirectoryViewModel(directory.listStudents, directory.getStudent, directory.updateStudent) as T
                                }
                            }).get("directory-${session.user.id}", StudentDirectoryViewModel::class.java)
                            StudentDirectoryRoute(students, onCatalog = { showingDirectory = false }, onRequests = { showingDirectory = false; showingRequests = true }, onProfile = { showingDirectory = false; onProfile() }, onApprovals = { showingDirectory = false; showingApprovals = true }, onSignInRequired = { showingDirectory = false; auth.accept(AuthIntent.Restore) })
                        } else if (session.user.role == UserRole.LIBRARIAN && showingRequests) {
                            val requests = ViewModelProvider(this, object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    require(modelClass == LibrarianRequestsViewModel::class.java)
                                    val circulation = AndroidAuthDependencies.getReservationCirculation(applicationContext)
                                    return LibrarianRequestsViewModel(reservationDependencies.listReservations, reservationDependencies.getReservation, decisions.approveReservation, decisions.rejectReservation, decisions.cancelReservation, circulation.issueReservation, circulation.completeReservation) as T
                                }
                            }).get("requests-${session.user.id}", LibrarianRequestsViewModel::class.java)
                            LaunchedEffect(requests) { requests.accept(LibrarianRequestsIntent.OpenList) }
                            LibrarianRequestsRoute(requests, onCatalog = { showingRequests = false; catalog.accept(CatalogIntent.Retry) }, onStudents = { showingRequests = false; showingDirectory = true }, onProfile = { showingRequests = false; onProfile() }, onSignInRequired = { showingRequests = false; auth.accept(AuthIntent.Restore) })
                        } else if (session.user.role == UserRole.STUDENT && showingFavorites) {
                            val favoritesDependencies = AndroidAuthDependencies.getFavorites(applicationContext)
                            val favorites = ViewModelProvider(this, object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                    require(modelClass == FavoritesViewModel::class.java)
                                    return FavoritesViewModel(favoritesDependencies.listFavorites) as T
                                }
                            }).get("favorites-${session.user.id}", FavoritesViewModel::class.java)
                            FavoritesRoute(favorites, onCatalog = { showingFavorites = false; catalog.accept(CatalogIntent.CloseBook) }, onProfile = { showingFavorites = false; onProfile() }, onReservations = { showingFavorites = false; showingReservations = true }, onBook = { id -> showingFavorites = false; catalog.accept(CatalogIntent.OpenBook(id)) }, onSignInRequired = { showingFavorites = false; auth.accept(AuthIntent.Restore) })
                        } else if (session.user.role == UserRole.STUDENT && showingReservations) {
                            ReservationRoute(reservations, onBack = { showingReservations = false; catalog.accept(CatalogIntent.RetryBook); catalog.accept(CatalogIntent.Retry) }, onProfile = { showingReservations = false; onProfile() }, onSignInRequired = { showingReservations = false; auth.accept(AuthIntent.Restore) }, onFavorites = { showingReservations = false; showingFavorites = true })
                        } else {
                            CatalogRoute(catalog, librarian = session.user.role == UserRole.LIBRARIAN, onProfile = onProfile, onSignInRequired = { auth.accept(AuthIntent.Restore) }, onStudents = { showingDirectory = true }, onReserve = { reservations.accept(ReservationIntent.OpenCreate(it)); showingReservations = true }, onReservations = { reservations.accept(ReservationIntent.Load(ReservationGroup.ACTIVE)); showingReservations = true }, selectedCover = { uri -> applicationContext.contentResolver.selectedBookCover(uri) }, onRequests = { showingRequests = true }, onFavorites = { showingFavorites = true }, reviewsViewModel = reviews)
                        }
                    }
                })
            }
        }
    }
}


*/
