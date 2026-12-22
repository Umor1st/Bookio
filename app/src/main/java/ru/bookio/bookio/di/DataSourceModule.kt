package ru.bookio.bookio.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import java.io.File
import javax.inject.Singleton
import ru.bookio.bookio.BuildConfig
import ru.bookio.bookio.data.local.AndroidSessionKey
import ru.bookio.bookio.data.local.CatalogCache
import ru.bookio.bookio.data.local.CatalogDatabase
import ru.bookio.bookio.data.local.EncryptedTokenStore
import ru.bookio.bookio.data.local.RoomCatalogCache
import ru.bookio.bookio.data.remote.AuthRemoteDataSource
import ru.bookio.bookio.data.remote.BookRemoteDataSource
import ru.bookio.bookio.data.remote.ReservationRemoteDataSource
import ru.bookio.bookio.data.remote.StudentRemoteDataSource
import ru.bookio.bookio.data.remote.createBookioHttpClient

@Module
@InstallIn(SingletonComponent::class)
internal object DataSourceModule {
    @Provides
    @Singleton
    fun catalogDatabase(@ApplicationContext context: Context): CatalogDatabase =
        Room.databaseBuilder(context, CatalogDatabase::class.java, CatalogDatabase.FILE_NAME).build()

    @Provides
    @Singleton
    fun catalogCache(database: CatalogDatabase): CatalogCache =
        RoomCatalogCache(database, BuildConfig.API_ORIGIN)

    @Provides
    @Singleton
    fun httpClient(): HttpClient = createBookioHttpClient()

    @Provides
    @Singleton
    fun authRemote(client: HttpClient): AuthRemoteDataSource =
        AuthRemoteDataSource(client, BuildConfig.API_ORIGIN)

    @Provides
    @Singleton
    fun bookRemote(client: HttpClient): BookRemoteDataSource =
        BookRemoteDataSource(client, BuildConfig.API_ORIGIN)

    @Provides
    @Singleton
    fun reservationRemote(client: HttpClient): ReservationRemoteDataSource =
        ReservationRemoteDataSource(client, BuildConfig.API_ORIGIN)

    @Provides
    @Singleton
    fun studentRemote(client: HttpClient): StudentRemoteDataSource =
        StudentRemoteDataSource(client, BuildConfig.API_ORIGIN)

    @Provides
    @Singleton
    fun sessionKey(): AndroidSessionKey = AndroidSessionKey()

    @Provides
    @Singleton
    fun tokenStore(@ApplicationContext context: Context, key: AndroidSessionKey): EncryptedTokenStore =
        EncryptedTokenStore(File(context.noBackupFilesDir, "bookio-auth-session"), key, BuildConfig.API_ORIGIN)
}
