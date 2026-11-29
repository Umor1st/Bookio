package ru.bookio.bookio.di

import android.content.Context
import java.io.File
import ru.bookio.bookio.BuildConfig
import ru.bookio.bookio.data.local.AndroidSessionKey
import ru.bookio.bookio.data.local.EncryptedTokenStore
import ru.bookio.bookio.data.remote.AuthRemoteDataSource
import ru.bookio.bookio.data.remote.BookRemoteDataSource
import ru.bookio.bookio.data.remote.StudentRemoteDataSource
import ru.bookio.bookio.data.remote.createBookioHttpClient
import ru.bookio.bookio.data.repository.DefaultAuthRepository
import ru.bookio.bookio.data.repository.DefaultBookRepository
import ru.bookio.bookio.data.repository.DefaultStudentRepository
import ru.bookio.bookio.data.repository.ProtectedRequests

object AndroidAuthDependencies {
    private class Dependencies(val auth: AuthDependencies, val catalog: CatalogDependencies)

    private var instance: Dependencies? = null

    fun get(context: Context): AuthDependencies = dependencies(context).auth

    fun getCatalog(context: Context): CatalogDependencies = dependencies(context).catalog

    @Synchronized
    private fun dependencies(context: Context): Dependencies = instance ?: run {
        val origin = BuildConfig.API_ORIGIN
        val tokens = EncryptedTokenStore(
            File(context.applicationContext.noBackupFilesDir, "bookio-auth-session"),
            AndroidSessionKey(),
            origin,
        )
        val client = createBookioHttpClient()
        val auth = DefaultAuthRepository(AuthRemoteDataSource(client, origin), tokens)
        val protectedRequests = ProtectedRequests(auth)
        val students = DefaultStudentRepository(StudentRemoteDataSource(client, origin), protectedRequests)
        val books = DefaultBookRepository(BookRemoteDataSource(client, origin), protectedRequests)
        Dependencies(AuthDependencies(auth, students), CatalogDependencies(books)).also { instance = it }
    }
}
