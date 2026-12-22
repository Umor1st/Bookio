package ru.bookio.bookio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import ru.bookio.bookio.presentation.auth.ProfileScreen
import ru.bookio.bookio.presentation.navigation.BookioRoutes
import java.util.UUID
import androidx.lifecycle.ViewModelProvider
import dagger.hilt.android.AndroidEntryPoint
import ru.bookio.bookio.data.local.selectedBookCover
import ru.bookio.bookio.presentation.auth.AuthRoute
import ru.bookio.bookio.presentation.auth.AuthViewModel
import ru.bookio.bookio.presentation.auth.AuthIntent
import ru.bookio.bookio.presentation.catalog.CatalogRoute
import ru.bookio.bookio.presentation.catalog.OfflineCatalogRoute
import ru.bookio.bookio.presentation.catalog.OfflineCatalogViewModel
import ru.bookio.bookio.presentation.auth.AuthPage
import ru.bookio.bookio.presentation.catalog.CatalogViewModel
import ru.bookio.bookio.presentation.catalog.CatalogIntent
import ru.bookio.bookio.presentation.catalog.OfflineCatalogSeed
import ru.bookio.bookio.presentation.studentapproval.StudentApprovalRoute
import ru.bookio.bookio.presentation.studentapproval.StudentApprovalViewModel
import ru.bookio.bookio.domain.model.UserRole
import ru.bookio.bookio.presentation.ui.theme.BookioTheme
import ru.bookio.bookio.presentation.ui.theme.bookioCatalogColors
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

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val models = ViewModelProvider(this)
        val auth = models[AuthViewModel::class.java]
        setContent {
            BookioTheme {
                val navController = rememberNavController()
                val backStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = backStackEntry?.destination?.route ?: BookioRoutes.CATALOG
                val showingFavorites = currentRoute == BookioRoutes.FAVORITES
                val showingReservations = currentRoute == BookioRoutes.RESERVATIONS
                var resetCatalog by rememberSaveable { mutableStateOf(false) }
                var resetNavigation by rememberSaveable { mutableStateOf(false) }
                val profileState = rememberSaveable { mutableStateOf(false) }
                val authState by auth.state.collectAsStateWithLifecycle()
                var offlineSeed by androidx.compose.runtime.remember { mutableStateOf<OfflineCatalogSeed?>(null) }
                var resumeSeed by androidx.compose.runtime.remember { mutableStateOf<OfflineCatalogSeed?>(null) }
                LaunchedEffect(authState.page) {
                    if (authState.page in setOf(AuthPage.LOGIN, AuthPage.WAITING, AuthPage.REJECTED)) resumeSeed = null
                }
                fun navigate(screen: String) {
                    if (navController.currentDestination?.route != screen) {
                        navController.navigate(screen) { launchSingleTop = true }
                    }
                }
                fun goBack() {
                    if (!navController.popBackStack()) navigate(BookioRoutes.CATALOG)
                }
                fun goToCatalog() {
                    if (!navController.popBackStack(BookioRoutes.CATALOG, false)) navigate(BookioRoutes.CATALOG)
                }
                if (authState.page == AuthPage.LOCAL_CATALOG) {
                    val offlineCatalog = models[OfflineCatalogViewModel::class.java]
                    OfflineCatalogRoute(offlineCatalog, authState.localCatalog?.firstPage, offlineSeed, authState.busy,
                        onRetry = { seed -> resumeSeed = seed; auth.accept(AuthIntent.Restore) }, onLogout = { offlineSeed = null; resumeSeed = null; auth.accept(AuthIntent.Logout) },
                        onSignInRequired = { auth.accept(AuthIntent.Restore) })
                } else AuthRoute(auth, onAuthenticated = { offlineSeed = null; resetNavigation = true; profileState.value = false }, onStudents = { navigate(BookioRoutes.STUDENTS) }, onReservations = { navigate(BookioRoutes.RESERVATIONS) }, onFavorites = { navigate(BookioRoutes.FAVORITES) }, onRequests = { navigate(BookioRoutes.REQUESTS) }, profileState = profileState, onProfileBack = { goBack() }, onCatalog = { resetCatalog = true; goToCatalog() }, profileAsDestination = true, activeContent = { session, _ ->
                    run {
                        val catalog = models.get("catalog-${session.user.id}", CatalogViewModel::class.java)
                        LaunchedEffect(catalog, resumeSeed) {
                            val seed = resumeSeed
                            if (seed != null) {
                                catalog.accept(CatalogIntent.RestoreOfflineQuery(seed))
                                resumeSeed = null
                            }
                        }
                        if (resetCatalog) {
                            LaunchedEffect(Unit) {
                                catalog.accept(CatalogIntent.CloseBook)
                                resetCatalog = false
                            }
                        }
                        val reviews = models.get("reviews-${session.user.id}", ReviewsViewModel::class.java)
                        val reservations = models.get("reservations-${session.user.id}", ReservationViewModel::class.java)
                        val issuedBooks by reservations.issuedBooks.collectAsStateWithLifecycle()
                        val requestedBooks by reservations.requestedBooks.collectAsStateWithLifecycle()
                        val issuedBooksStatus by reservations.issuedBooksStatus.collectAsStateWithLifecycle()
                        val catalogState by catalog.state.collectAsStateWithLifecycle()
                        LaunchedEffect(showingReservations, showingFavorites, currentRoute, catalogState.detailOpen, catalogState.detail?.summary?.id) {
                            if (session.user.role == UserRole.STUDENT && !showingReservations && !showingFavorites && currentRoute != BookioRoutes.PROFILE) reservations.refreshIssuedBooks()
                        }
                        LaunchedEffect(showingReservations) {
                            if (showingReservations && reservations.state.value.book == null) reservations.accept(ReservationIntent.Load(ReservationGroup.ACTIVE))
                        }
                        LaunchedEffect(resetNavigation) {
                            if (resetNavigation) {
                                navController.navigate(BookioRoutes.CATALOG) {
                                    popUpTo(navController.graph.id) { inclusive = true }
                                    launchSingleTop = true
                                }
                                resetNavigation = false
                            }
                        }
                        NavHost(
                            navController = navController,
                            startDestination = BookioRoutes.CATALOG,
                            modifier = Modifier.fillMaxSize().background(bookioCatalogColors().background),
                            enterTransition = { EnterTransition.None },
                            exitTransition = { ExitTransition.None },
                            popEnterTransition = { EnterTransition.None },
                            popExitTransition = { ExitTransition.None },
                        ) {
                            listOf(BookioRoutes.CATALOG, BookioRoutes.BOOK, BookioRoutes.FAVORITES, BookioRoutes.RESERVATIONS, BookioRoutes.REQUESTS, BookioRoutes.STUDENTS, BookioRoutes.APPROVALS, BookioRoutes.PROFILE).forEach { destination ->
                                composable(destination) { destinationEntry ->
                                    if (destination == BookioRoutes.BOOK) {
                                        val id = destinationEntry.arguments?.getString("bookId")?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                                        LaunchedEffect(id) {
                                            if (id != null && (!catalog.state.value.detailOpen || catalog.state.value.detail?.summary?.id != id)) catalog.accept(CatalogIntent.OpenBook(id))
                                        }
                                    }
                                    if (destination == BookioRoutes.PROFILE) {
                                        ProfileScreen(session = session, busy = authState.busy, onIntent = auth::accept, onBack = { goBack() }, onStudents = { navigate(BookioRoutes.STUDENTS) }, onReservations = { navigate(BookioRoutes.RESERVATIONS) }, onRequests = { navigate(BookioRoutes.REQUESTS) }, onFavorites = { navigate(BookioRoutes.FAVORITES) }, onCatalog = { resetCatalog = true; goToCatalog() })
                                    } else if (session.user.role == UserRole.LIBRARIAN && destination == BookioRoutes.APPROVALS) {
                                        val approvals = models.get("approvals-${session.user.id}", StudentApprovalViewModel::class.java)
                                        StudentApprovalRoute(approvals, onBack = { goBack() }, onSignInRequired = { auth.accept(AuthIntent.Restore) }, onProfile = { navigate(BookioRoutes.PROFILE) }, onRequests = { navigate(BookioRoutes.REQUESTS) }, onCatalog = { navigate(BookioRoutes.CATALOG) })
                                    } else if (session.user.role == UserRole.LIBRARIAN && destination == BookioRoutes.STUDENTS) {
                                        val students = models.get("directory-${session.user.id}", StudentDirectoryViewModel::class.java)
                                        StudentDirectoryRoute(students, onCatalog = { navigate(BookioRoutes.CATALOG) }, onRequests = { navigate(BookioRoutes.REQUESTS) }, onProfile = { navigate(BookioRoutes.PROFILE) }, onApprovals = { navigate(BookioRoutes.APPROVALS) }, onSignInRequired = { auth.accept(AuthIntent.Restore) })
                                    } else if (session.user.role == UserRole.LIBRARIAN && destination == BookioRoutes.REQUESTS) {
                                        val requests = models.get("requests-${session.user.id}", LibrarianRequestsViewModel::class.java)
                                        LaunchedEffect(requests) { requests.accept(LibrarianRequestsIntent.OpenList) }
                                        LibrarianRequestsRoute(requests, onCatalog = { navigate(BookioRoutes.CATALOG); catalog.accept(CatalogIntent.Retry) }, onStudents = { navigate(BookioRoutes.STUDENTS) }, onProfile = { navigate(BookioRoutes.PROFILE) }, onSignInRequired = { auth.accept(AuthIntent.Restore) })
                                    } else if (session.user.role == UserRole.STUDENT && destination == BookioRoutes.FAVORITES) {
                                        val favorites = models.get("favorites-${session.user.id}", FavoritesViewModel::class.java)
                                        FavoritesRoute(favorites, onCatalog = { catalog.accept(CatalogIntent.CloseBook); goToCatalog() }, onProfile = { navigate(BookioRoutes.PROFILE) }, onReservations = { navigate(BookioRoutes.RESERVATIONS) }, onBook = { id -> navigate(BookioRoutes.book(id)) }, onSignInRequired = { auth.accept(AuthIntent.Restore) })
                                    } else if (session.user.role == UserRole.STUDENT && destination == BookioRoutes.RESERVATIONS) {
                                        ReservationRoute(reservations, onBack = { goBack(); catalog.accept(CatalogIntent.RetryBook); catalog.accept(CatalogIntent.Retry) }, onProfile = { navigate(BookioRoutes.PROFILE) }, onSignInRequired = { auth.accept(AuthIntent.Restore) }, onFavorites = { navigate(BookioRoutes.FAVORITES) }, reviewsViewModel = reviews, onCatalog = { catalog.accept(CatalogIntent.CloseBook); goToCatalog() })
                                    } else {
                                        CatalogRoute(catalog, librarian = session.user.role == UserRole.LIBRARIAN, onProfile = { navigate(BookioRoutes.PROFILE) }, onSignInRequired = { auth.accept(AuthIntent.Restore) }, onStudents = { navigate(BookioRoutes.STUDENTS) }, onReserve = { reservations.accept(ReservationIntent.OpenCreate(it)); navigate(BookioRoutes.RESERVATIONS) }, onReservations = { reservations.accept(ReservationIntent.Load(ReservationGroup.ACTIVE)); navigate(BookioRoutes.RESERVATIONS) }, selectedCover = { uri -> applicationContext.contentResolver.selectedBookCover(uri) }, onRequests = { navigate(BookioRoutes.REQUESTS) }, onFavorites = { navigate(BookioRoutes.FAVORITES) }, reviewsViewModel = reviews, onCloseBook = { if (currentRoute == BookioRoutes.BOOK) goBack() }, issuedBookIds = issuedBooks, requestedBookIds = requestedBooks, onCatalogTab = { catalog.accept(CatalogIntent.CloseBook); goToCatalog() }, issuedBooksStatus = issuedBooksStatus, onRetryIssuedBooks = reservations::refreshIssuedBooks, onOpenBook = { id -> navigate(BookioRoutes.book(id)) }, onLocalRead = { seed -> offlineSeed = seed; auth.accept(AuthIntent.EnterLocalCatalog) })
                                    }
                                }
                            }
                        }
                    }
                })
            }
        }
    }
}
