package ru.bookio.bookio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import ru.bookio.bookio.di.AndroidAuthDependencies
import ru.bookio.bookio.presentation.auth.AuthRoute
import ru.bookio.bookio.presentation.auth.AuthViewModel
// Подключение каталога будет включено в отдельном срезе books-catalog-ui.
// import ru.bookio.bookio.presentation.auth.AuthIntent
// import ru.bookio.bookio.presentation.catalog.CatalogRoute
// import ru.bookio.bookio.presentation.catalog.CatalogViewModel
// import ru.bookio.bookio.domain.model.UserRole
import ru.bookio.bookio.presentation.ui.theme.BookioTheme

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
                    dependencies.logout, dependencies.observeAuthSession,
                ) as T
            }
        })[AuthViewModel::class.java]
        setContent {
            BookioTheme {
                AuthRoute(auth, onAuthenticated = {})
                /* Подключить после добавления UI каталога в следующей задаче.
                AuthRoute(auth, onAuthenticated = {}, activeContent = { session, onProfile ->
                    run {
                        val catalogDependencies = AndroidAuthDependencies.getCatalog(applicationContext)
                        val catalog = ViewModelProvider(this, object : ViewModelProvider.Factory {
                            @Suppress("UNCHECKED_CAST")
                            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                require(modelClass == CatalogViewModel::class.java)
                                return CatalogViewModel(catalogDependencies.listBooks, catalogDependencies.getBook, catalogDependencies.listGenres, catalogDependencies.createBook, catalogDependencies.updateBook, catalogDependencies.archiveBook, catalogDependencies.restoreBook) as T
                            }
                        }).get("catalog-${session.user.id}", CatalogViewModel::class.java)
                        CatalogRoute(catalog, librarian = session.user.role == UserRole.LIBRARIAN, onProfile = onProfile, onSignInRequired = { auth.accept(AuthIntent.Restore) })
                    }
                })
                */
            }
        }
    }
}

