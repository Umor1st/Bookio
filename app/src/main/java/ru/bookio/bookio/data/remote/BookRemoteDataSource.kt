package ru.bookio.bookio.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.request.prepareGet
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import java.util.UUID
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookReview
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.model.CatalogPage
import ru.bookio.bookio.domain.model.Genre
import ru.bookio.bookio.domain.model.ReviewWriteResult
import ru.bookio.bookio.domain.repository.BookListQuery
import ru.bookio.bookio.domain.repository.BookSort
import ru.bookio.bookio.domain.repository.CreateBookParams
import ru.bookio.bookio.domain.repository.SaveMyReviewParams
import ru.bookio.bookio.domain.repository.UpdateBookParams

internal class BookRemoteDataSource(private val client: HttpClient, origin: String) {
    private val booksUrl = "$origin/api/v1/books"
    private val genresUrl = "$origin/api/v1/genres"
    private val favoritesUrl = "$origin/api/v1/favorites"

    suspend fun list(token: String, query: BookListQuery): CatalogPage<BookSummary> =
        requestWithHeaders(HttpStatusCode.OK, client.prepareGet(booksUrl) {
                bearerAuth(token)
                parameter("search", query.search)
                parameter("author", query.author)
                parameter("publisher", query.publisher)
                parameter("year", query.year)
                query.genreIds.forEach { parameter("genreId", it) }
                parameter("sort", when (query.sort) {
                    BookSort.DEFAULT -> "default"
                    BookSort.RATING_DESC -> "rating_desc"
                    BookSort.RATING_ASC -> "rating_asc"
                })
                parameter("archived", query.archived)
                parameter("limit", query.limit)
                parameter("offset", query.offset)
        }) { body<CatalogPageResponse<BookSummaryResponse>>().toDomain(BookSummaryResponse::toDomain) }

    suspend fun get(token: String, id: UUID): BookDetail =
        requestWithHeaders(HttpStatusCode.OK, client.prepareGet("$booksUrl/$id") { bearerAuth(token) }) {
            body<BookDetailResponse>().toDomain()
        }

    suspend fun listReviews(token: String, bookId: UUID, limit: Int, offset: Int): CatalogPage<BookReview> =
        request(HttpStatusCode.OK, {
            client.get("$booksUrl/$bookId/reviews") {
                bearerAuth(token)
                parameter("limit", limit)
                parameter("offset", offset)
            }
        }) { body<CatalogPageResponse<BookReviewResponse>>().toDomain(BookReviewResponse::toDomain) }

    suspend fun saveMyReview(token: String, params: SaveMyReviewParams): ReviewWriteResult =
        request(HttpStatusCode.OK, {
            client.put("$booksUrl/${params.bookId}/my-review") {
                bearerAuth(token)
                contentType(ContentType.Application.Json)
                setBody(ReviewRequest(params.rating.stars, params.text))
            }
        }) {
            val result = body<ReviewWriteResponse>().toDomain()
            require(result.myReview?.bookId == params.bookId && result.reviewCount > 0)
            result
        }

    suspend fun deleteMyReview(token: String, bookId: UUID): ReviewWriteResult =
        request(HttpStatusCode.OK, {
            client.delete("$booksUrl/$bookId/my-review") { bearerAuth(token) }
        }) {
            val result = body<ReviewWriteResponse>().toDomain()
            require(result.myReview == null)
            result
        }

    suspend fun listFavorites(token: String, limit: Int, offset: Int): CatalogPage<BookSummary> =
        request(HttpStatusCode.OK, {
            client.get(favoritesUrl) {
                bearerAuth(token)
                parameter("limit", limit)
                parameter("offset", offset)
            }
        }) { body<CatalogPageResponse<BookSummaryResponse>>().toDomain(BookSummaryResponse::toDomain) }

    suspend fun addFavorite(token: String, bookId: UUID): Unit =
        request(HttpStatusCode.NoContent, {
            client.put("$favoritesUrl/$bookId") { bearerAuth(token) }
        }) {}

    suspend fun removeFavorite(token: String, bookId: UUID): Unit =
        request(HttpStatusCode.NoContent, {
            client.delete("$favoritesUrl/$bookId") { bearerAuth(token) }
        }) {}

    suspend fun listGenres(token: String, limit: Int, offset: Int): CatalogPage<Genre> =
        requestWithHeaders(HttpStatusCode.OK, client.prepareGet(genresUrl) {
                bearerAuth(token)
                parameter("limit", limit)
                parameter("offset", offset)
        }) { body<CatalogPageResponse<GenreResponse>>().toDomain(GenreResponse::toDomain) }

    suspend fun create(token: String, params: CreateBookParams): BookDetail =
        request(HttpStatusCode.Created, {
            client.post(booksUrl) {
                bearerAuth(token)
                contentType(ContentType.Application.Json)
                setBody(params.toRequest())
            }
        }) { body<BookDetailResponse>().toDomain() }

    suspend fun update(token: String, id: UUID, params: UpdateBookParams): BookDetail =
        request(HttpStatusCode.OK, {
            client.patch("$booksUrl/$id") {
                bearerAuth(token)
                contentType(ContentType.Application.Json)
                setBody(params.toRequest())
            }
        }) { body<BookDetailResponse>().toDomain() }

    suspend fun archive(token: String, id: UUID): Unit =
        request(HttpStatusCode.NoContent, {
            client.delete("$booksUrl/$id") { bearerAuth(token) }
        }) {}

    suspend fun restore(token: String, id: UUID): BookDetail =
        request(HttpStatusCode.OK, {
            client.post("$booksUrl/$id/restore") { bearerAuth(token) }
        }) { body<BookDetailResponse>().toDomain() }

    suspend fun uploadCover(token: String, id: UUID, webp: ByteArray): Unit =
        request(HttpStatusCode.NoContent, {
            client.post("$booksUrl/$id/cover") {
                bearerAuth(token)
                setBody(MultiPartFormDataContent(formData {
                    append("file", webp, Headers.build {
                        append(HttpHeaders.ContentType, "image/webp")
                        append(HttpHeaders.ContentDisposition, "filename=\"cover.webp\"")
                    })
                }))
            }
        }) {}
}
