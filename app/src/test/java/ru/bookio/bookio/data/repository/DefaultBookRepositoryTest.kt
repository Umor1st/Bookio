package ru.bookio.bookio.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import java.io.IOException
import java.nio.charset.StandardCharsets.ISO_8859_1
import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.bookio.bookio.data.local.StoredToken
import ru.bookio.bookio.data.local.TokenStore
import ru.bookio.bookio.data.remote.AuthRemoteDataSource
import ru.bookio.bookio.data.remote.BookRemoteDataSource
import ru.bookio.bookio.data.remote.BookReviewResponse
import ru.bookio.bookio.data.remote.configureBookioClient
import ru.bookio.bookio.domain.model.AccountStatus
import ru.bookio.bookio.domain.model.BookReview
import ru.bookio.bookio.domain.model.BookStock
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.model.CatalogPage
import ru.bookio.bookio.domain.model.Genre
import ru.bookio.bookio.domain.model.ReviewRating
import ru.bookio.bookio.domain.model.ReviewWriteResult
import ru.bookio.bookio.domain.repository.AuthResult
import ru.bookio.bookio.domain.repository.BookChange
import ru.bookio.bookio.domain.repository.BookCoverServerError
import ru.bookio.bookio.domain.repository.BookCoverUploadResult
import ru.bookio.bookio.domain.repository.BookError
import ru.bookio.bookio.domain.repository.BookListQuery
import ru.bookio.bookio.domain.repository.BookResult
import ru.bookio.bookio.domain.repository.BookSort
import ru.bookio.bookio.domain.repository.CreateBookParams
import ru.bookio.bookio.domain.repository.FavoritesRepository
import ru.bookio.bookio.domain.repository.LoginParams
import ru.bookio.bookio.domain.repository.RestoreSessionResult
import ru.bookio.bookio.domain.repository.ReviewError
import ru.bookio.bookio.domain.repository.ReviewRepository
import ru.bookio.bookio.domain.repository.ReviewResult
import ru.bookio.bookio.domain.repository.SaveMyReviewParams
import ru.bookio.bookio.domain.repository.SelectedBookCover
import ru.bookio.bookio.domain.repository.UpdateBookParams
import ru.bookio.bookio.domain.usecase.AddFavorite
import ru.bookio.bookio.domain.usecase.ArchiveBook
import ru.bookio.bookio.domain.usecase.CreateBook
import ru.bookio.bookio.domain.usecase.DeleteMyReview
import ru.bookio.bookio.domain.usecase.GetBook
import ru.bookio.bookio.domain.usecase.ListBookReviews
import ru.bookio.bookio.domain.usecase.ListBooks
import ru.bookio.bookio.domain.usecase.ListFavorites
import ru.bookio.bookio.domain.usecase.ListGenres
import ru.bookio.bookio.domain.usecase.RemoveFavorite
import ru.bookio.bookio.domain.usecase.RestoreBook
import ru.bookio.bookio.domain.usecase.SaveMyReview
import ru.bookio.bookio.domain.usecase.UpdateBook
import ru.bookio.bookio.domain.usecase.UploadBookCover

class DefaultBookRepositoryTest {
    @Test fun reviewsSendPaginationAndPreserveServerOrderAndPublicAuthor() = runBlocking {
        val first = BookReview(OTHER_GENRE_ID, "Иван П.", BOOK_ID, 4, "Первая", NOW, NOW)
        val second = first.copy(id = GENRE_ID, author = "Анна С.", rating = 5, text = "Вторая")
        val authorFields = BookReviewResponse.serializer().descriptor.let { schema ->
            (0 until schema.elementsCount).map(schema::getElementName).toSet()
        }
        assertEquals(setOf("id", "author", "bookId", "rating", "text", "createdAt", "updatedAt"), authorFields)

        withCatalog({ request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/books/$BOOK_ID/reviews", request.url.encodedPath)
            assertEquals("2", request.url.parameters["limit"])
            assertEquals("4", request.url.parameters["offset"])
            json("""{"items":[${reviewJson(first)},${reviewJson(second)}],"total":8,"limit":2,"offset":4}""")
        }) { _, _, _ ->
            assertEquals(
                ReviewResult.Success(CatalogPage(listOf(first, second), 8, 2, 4)),
                ListBookReviews(reviews)(BOOK_ID, limit = 2, offset = 4),
            )
        }
    }

    @Test fun saveCreatesAndEditsReviewAndListCanBeReloadedAfterBothWrites() = runBlocking {
        val created = BookReview(GENRE_ID, "Иван П.", BOOK_ID, 4, "Текст", NOW, NOW)
        val edited = created.copy(rating = 5, text = "Исправленный текст", updatedAt = NOW + 1.seconds)
        val writes = ArrayDeque(listOf(created to 3.8, edited to 4.1))
        var saved: BookReview? = null
        withCatalog({ request ->
            val path = "/api/v1/books/$BOOK_ID"
            when (request.method) {
                HttpMethod.Put -> {
                    val (next, average) = writes.removeFirst()
                    assertEquals("$path/my-review", request.url.encodedPath)
                    val inputText = if (next == created) "  Текст  " else next.text
                    assertJsonBody(request, """{"rating":${next.rating},"text":"$inputText"}""")
                    saved = next
                    json("""{"myReview":${reviewJson(next)},"averageRating":$average,"reviewCount":3}""")
                }
                HttpMethod.Get -> {
                    assertEquals("$path/reviews", request.url.encodedPath)
                    json("""{"items":[${reviewJson(checkNotNull(saved))}],"total":3,"limit":1,"offset":0}""")
                }
                else -> error("Unexpected review request: ${request.method}")
            }
        }, user = STUDENT) { _, _, _ ->
            assertEquals(
                ReviewResult.Success(ReviewWriteResult(created, 3.8, 3)),
                SaveMyReview(reviews)(SaveMyReviewParams(BOOK_ID, ReviewRating.FOUR, "  Текст  ")),
            )
            assertEquals(ReviewResult.Success(CatalogPage(listOf(created), 3, 1, 0)), ListBookReviews(reviews)(BOOK_ID, 1))
            assertEquals(
                ReviewResult.Success(ReviewWriteResult(edited, 4.1, 3)),
                SaveMyReview(reviews)(SaveMyReviewParams(BOOK_ID, ReviewRating.FIVE, edited.text)),
            )
            assertEquals(ReviewResult.Success(CatalogPage(listOf(edited), 3, 1, 0)), ListBookReviews(reviews)(BOOK_ID, 1))
            assertTrue(writes.isEmpty())
        }
    }

    @Test fun deleteConsumes200WithUpdatedAggregatesIncludingLastReviewOnArchivedBook() = runBlocking {
        val remaining = BookReview(GENRE_ID, "Анна С.", BOOK_ID, 4, "Другая рецензия", NOW, NOW)
        val deletions = ArrayDeque(
            listOf(
                BOOK_ID to """{"myReview":null,"averageRating":4.3,"reviewCount":3}""",
                OTHER_GENRE_ID to """{"myReview":null,"averageRating":null,"reviewCount":0}""",
            ),
        )
        withCatalog({ request ->
            when (request.method) {
                HttpMethod.Delete -> {
                    val (bookId, body) = deletions.removeFirst()
                    assertEquals("/api/v1/books/$bookId/my-review", request.url.encodedPath)
                    assertEquals(0, request.body.toByteArray().size)
                    json(body, HttpStatusCode.OK)
                }
                HttpMethod.Get -> {
                    when (request.url.encodedPath) {
                        "/api/v1/books/$BOOK_ID/reviews" ->
                            json("""{"items":[${reviewJson(remaining)}],"total":3,"limit":1,"offset":0}""")
                        "/api/v1/books/$OTHER_GENRE_ID/reviews" -> apiError(HttpStatusCode.NotFound, "BOOK_NOT_FOUND")
                        else -> error("Unexpected review path: ${request.url.encodedPath}")
                    }
                }
                else -> error("Unexpected review request: ${request.method}")
            }
        }, user = STUDENT) { _, _, _ ->
            assertEquals(ReviewResult.Success(ReviewWriteResult(null, 4.3, 3)), DeleteMyReview(reviews)(BOOK_ID))
            assertEquals(
                ReviewResult.Success(CatalogPage(listOf(remaining), 3, 1, 0)),
                ListBookReviews(reviews)(BOOK_ID, limit = 1),
            )
            assertEquals(ReviewResult.Failure(ReviewError.BOOK_NOT_FOUND), ListBookReviews(reviews)(OTHER_GENRE_ID))
            assertEquals(ReviewResult.Success(ReviewWriteResult(null, null, 0)), DeleteMyReview(reviews)(OTHER_GENRE_ID))
            assertTrue(deletions.isEmpty())
        }
    }

    @Test fun reviewsMapServerErrorsAndRequireDeleteResponseBody() = runBlocking {
        val params = SaveMyReviewParams(BOOK_ID, ReviewRating.THREE, "Текст")
        val failures = listOf(
            Triple(HttpStatusCode.Conflict, "REVIEW_NOT_ALLOWED", ReviewError.REVIEW_NOT_ALLOWED),
            Triple(HttpStatusCode.NotFound, "BOOK_NOT_FOUND", ReviewError.BOOK_NOT_FOUND),
            Triple(HttpStatusCode.BadRequest, "INVALID_DATA", ReviewError.INVALID_DATA),
            Triple(HttpStatusCode.Forbidden, "FORBIDDEN", ReviewError.FORBIDDEN),
            Triple(HttpStatusCode.UnsupportedMediaType, "UNSUPPORTED_MEDIA_TYPE", ReviewError.UNSUPPORTED_MEDIA_TYPE),
            Triple(HttpStatusCode.InternalServerError, "INTERNAL_ERROR", ReviewError.TEMPORARY_FAILURE),
        )
        for ((status, code, error) in failures) {
            withCatalog({ apiError(status, code) }, user = STUDENT) { _, _, _ ->
                assertEquals(ReviewResult.Failure(error), SaveMyReview(reviews)(params))
            }
        }
        withCatalog({ apiError(HttpStatusCode.NotFound, "BOOK_NOT_FOUND") }, user = STUDENT) { _, _, _ ->
            assertEquals(ReviewResult.Failure(ReviewError.BOOK_NOT_FOUND), DeleteMyReview(reviews)(BOOK_ID))
        }
        withCatalog({ respond("", HttpStatusCode.NoContent) }, user = STUDENT) { _, _, _ ->
            assertEquals(ReviewResult.Failure(ReviewError.UNKNOWN), DeleteMyReview(reviews)(BOOK_ID))
        }
        withCatalog({ apiError(HttpStatusCode.Unauthorized, "INVALID_SESSION") }, user = STUDENT) { _, auth, tokens ->
            assertEquals(ReviewResult.Failure(ReviewError.INVALID_SESSION), ListBookReviews(reviews)(BOOK_ID))
            assertNull(auth.currentSession())
            assertNull(tokens.value)
        }
    }

    @Test fun favoritesSendPaginationAndPreserveServerOrder() = runBlocking {
        val newerId = UUID.fromString("20000000-0000-4000-8000-000000000009")
        val newer = summaryJson(accepting = false, reserved = 2, borrowed = 3)
            .replace(BOOK_ID.toString(), newerId.toString())
        withCatalog({ request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/favorites", request.url.encodedPath)
            assertEquals(
                mapOf("limit" to listOf("2"), "offset" to listOf("4")),
                request.url.parameters.entries().associate { it.key to it.value },
            )
            json("""{"items":[{$newer},{${summaryJson()}}],"total":11,"limit":2,"offset":4}""")
        }, user = STUDENT) { _, _, _ ->
            val book = BookSummary(
                BOOK_ID, "Title", listOf("Alice", "Bob"), listOf("Fiction"), null,
                BookStock(10, 0, 0, 10), true, null, 0,
            )
            val paused = book.copy(id = newerId, stock = BookStock(10, 2, 3, 5), acceptingReservations = false)
            assertEquals(
                BookResult.Success(CatalogPage(listOf(paused, book), 11, 2, 4)),
                ListFavorites(favorites)(limit = 2, offset = 4),
            )
        }
    }

    @Test fun repeatedFavoriteWritesAcceptEmpty204AndReadsReturnUpdatedState() = runBlocking {
        val requests = ArrayDeque(listOf(
            HttpMethod.Put to "/api/v1/favorites/$BOOK_ID",
            HttpMethod.Put to "/api/v1/favorites/$BOOK_ID",
            HttpMethod.Get to "/api/v1/books/$BOOK_ID",
            HttpMethod.Get to "/api/v1/favorites",
            HttpMethod.Delete to "/api/v1/favorites/$BOOK_ID",
            HttpMethod.Delete to "/api/v1/favorites/$BOOK_ID",
            HttpMethod.Get to "/api/v1/books/$BOOK_ID",
            HttpMethod.Get to "/api/v1/favorites",
        ))
        var saved = false
        withCatalog({ request ->
            assertEquals(requests.removeFirst(), request.method to request.url.encodedPath)
            when (request.method) {
                HttpMethod.Put, HttpMethod.Delete -> {
                    assertTrue(request.url.parameters.names().isEmpty())
                    assertNull(request.body.contentType)
                    assertTrue(request.body.toByteArray().isEmpty())
                    saved = request.method == HttpMethod.Put
                    respond("", HttpStatusCode.NoContent)
                }
                else -> if (request.url.encodedPath == "/api/v1/favorites") {
                    assertEquals(
                        mapOf("limit" to listOf("20"), "offset" to listOf("0")),
                        request.url.parameters.entries().associate { it.key to it.value },
                    )
                    val items = if (saved) "{${summaryJson()}}" else ""
                    json("""{"items":[$items],"total":${if (saved) 1 else 0},"limit":20,"offset":0}""")
                } else {
                    json(detailJson(isFavorite = saved))
                }
            }
        }, user = STUDENT) { catalog, _, _ ->
            repeat(2) { assertEquals(BookResult.Success(Unit), AddFavorite(favorites)(BOOK_ID)) }
            assertTrue((GetBook(catalog)(BOOK_ID) as BookResult.Success).value.isFavorite)
            val added = (ListFavorites(favorites)() as BookResult.Success).value
            assertEquals(listOf(BOOK_ID), added.items.map { it.id })

            repeat(2) { assertEquals(BookResult.Success(Unit), RemoveFavorite(favorites)(BOOK_ID)) }
            assertFalse((GetBook(catalog)(BOOK_ID) as BookResult.Success).value.isFavorite)
            assertEquals(BookResult.Success(CatalogPage(emptyList<BookSummary>(), 0, 20, 0)), ListFavorites(favorites)())
            assertTrue(requests.isEmpty())
        }
    }

    @Test fun favoritesDistinguishMissingBookInvalidPaginationAndNetworkFailure() = runBlocking {
        withCatalog({ request ->
            when (request.method) {
                HttpMethod.Put -> apiError(HttpStatusCode.NotFound, "BOOK_NOT_FOUND")
                HttpMethod.Delete -> throw IOException("Disconnected")
                else -> {
                    assertEquals("101", request.url.parameters["limit"])
                    assertEquals("-1", request.url.parameters["offset"])
                    apiError(HttpStatusCode.BadRequest, "INVALID_DATA")
                }
            }
        }, user = STUDENT) { _, auth, tokens ->
            assertEquals(BookResult.Failure(BookError.BookNotFound), AddFavorite(favorites)(BOOK_ID))
            assertEquals(BookResult.Failure(BookError.TemporaryFailure), RemoveFavorite(favorites)(BOOK_ID))
            assertEquals(BookResult.Failure(BookError.InvalidData), ListFavorites(favorites)(limit = 101, offset = -1))
            assertEquals(TOKEN, auth.currentSession()?.accessToken)
            assertEquals(TOKEN, tokens.value?.accessToken)
        }
    }

    @Test fun uploadSendsOneWebpFileAndNoContentLetsCallerReadNewCoverUrl() = runBlocking {
        val webp = "RIFF\u0004\u0000\u0000\u0000WEBP".encodeToByteArray()
        val oldUrl = "$ORIGIN/media/covers/old.webp"
        val newUrl = "$ORIGIN/media/covers/new.webp"
        val requests = ArrayDeque(listOf(HttpMethod.Get, HttpMethod.Post, HttpMethod.Get))
        var coverUrl = oldUrl
        withCatalog({ request ->
            assertEquals(requests.removeFirst(), request.method)
            if (request.method == HttpMethod.Post) {
                assertEquals("/api/v1/books/$BOOK_ID/cover", request.url.encodedPath)
                val type = requireNotNull(request.body.contentType)
                assertEquals(ContentType.MultiPart.FormData, type.withoutParameters())
                val delimiter = "--" + requireNotNull(type.parameter("boundary"))
                val sections = request.body.toByteArray().toString(ISO_8859_1).split(delimiter)
                assertEquals(3, sections.size)
                assertEquals("", sections.first())
                assertEquals("--", sections.last().trimEnd())
                val (headers, body) = sections[1].removePrefix("\r\n").split("\r\n\r\n", limit = 2)
                assertTrue(headers.lines().any { it.equals("Content-Type: image/webp", ignoreCase = true) })
                assertTrue(headers.lines().any {
                    it.replace(" ", "").equals(
                        "Content-Disposition:form-data;name=\"file\";filename=\"cover.webp\"", ignoreCase = true,
                    )
                })
                assertEquals(webp.toString(ISO_8859_1) + "\r\n", body)
                coverUrl = newUrl
                respond("", HttpStatusCode.NoContent)
            } else {
                assertEquals("/api/v1/books/$BOOK_ID", request.url.encodedPath)
                json(detailJson(summary = summaryJson(coverUrl = "\"$coverUrl\"")))
            }
        }) { catalog, auth, _ ->
            val upload = coverUpload(auth) { webp }
            assertEquals(oldUrl, (GetBook(catalog)(BOOK_ID) as BookResult.Success).value.summary.coverUrl)
            assertEquals(BookCoverUploadResult.Success, upload(BOOK_ID, COVER_SOURCE))
            assertEquals(newUrl, (GetBook(catalog)(BOOK_ID) as BookResult.Success).value.summary.coverUrl)
            assertTrue(requests.isEmpty())
        }
    }

    @Test fun preparationFailureDoesNotSendUpload() = runBlocking {
        withCatalog({ throw AssertionError("Unexpected network request") }) { _, auth, _ ->
            assertEquals(BookCoverUploadResult.PreparationFailed, coverUpload(auth) { null }(BOOK_ID, COVER_SOURCE))
        }
    }

    @Test fun uploadMapsServerErrors() = runBlocking {
        val cases = listOf(
            Triple(HttpStatusCode.BadRequest, "INVALID_DATA", BookCoverServerError.InvalidData),
            Triple(HttpStatusCode.BadRequest, "INVALID_IMAGE", BookCoverServerError.InvalidImage),
            Triple(HttpStatusCode.Forbidden, "FORBIDDEN", BookCoverServerError.Forbidden),
            Triple(HttpStatusCode.NotFound, "BOOK_NOT_FOUND", BookCoverServerError.BookNotFound),
            Triple(HttpStatusCode.PayloadTooLarge, "PAYLOAD_TOO_LARGE", BookCoverServerError.PayloadTooLarge),
            Triple(HttpStatusCode.UnsupportedMediaType, "UNSUPPORTED_MEDIA_TYPE", BookCoverServerError.UnsupportedMediaType),
            Triple(HttpStatusCode.InternalServerError, "INTERNAL_ERROR", BookCoverServerError.InternalError),
            Triple(HttpStatusCode.BadRequest, "UNKNOWN_ERROR", BookCoverServerError.Unknown),
        )
        for ((status, code, error) in cases) {
            withCatalog({ apiError(status, code) }) { _, auth, _ ->
                val result = coverUpload(auth) { byteArrayOf(1) }(BOOK_ID, COVER_SOURCE)
                assertEquals(BookCoverUploadResult.ServerRejected(error), result)
            }
        }
    }

    @Test fun uploadMapsTransportFailureAndDoesNotRetry() = runBlocking {
        var requests = 0
        withCatalog({
            requests++
            throw IOException("Disconnected")
        }) { _, auth, _ ->
            assertEquals(
                BookCoverUploadResult.NetworkFailure,
                coverUpload(auth) { byteArrayOf(1) }(BOOK_ID, COVER_SOURCE),
            )
            assertEquals(1, requests)
        }
    }

    @Test fun listSendsSeparateGenreParametersAndMapsSummary() = runBlocking {
        withCatalog({ request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/books", request.url.encodedPath)
            assertEquals(
                "search=Title&author=Alice&publisher=Press&year=2020" +
                    "&genreId=$GENRE_ID&genreId=$OTHER_GENRE_ID&sort=default&archived=true&limit=10&offset=5",
                request.url.toString().substringAfter('?'),
            )
            json("""{"items":[{${summaryJson(reserved = 2, borrowed = 3)}}],"total":23,"limit":10,"offset":5}""")
        }) { catalog, _, _ ->
            val page = (ListBooks(catalog)(BookListQuery(
                search = "Title", author = "Alice", publisher = "Press", year = 2020,
                genreIds = setOf(GENRE_ID, OTHER_GENRE_ID), archived = true, limit = 10, offset = 5,
            )) as BookResult.Success).value
            assertEquals(CatalogPage(page.items, 23, 10, 5), page)
            val book = page.items.single()
            assertEquals(BOOK_ID, book.id)
            assertEquals("Title", book.title)
            assertEquals(listOf("Alice", "Bob"), book.authors)
            assertEquals(listOf("Fiction"), book.genres)
            assertEquals(BookStock(10, 2, 3, 5), book.stock)
            assertNull(book.coverUrl)
            assertNull(book.averageRating)
            assertEquals(0, book.reviewCount)
            assertTrue(book.acceptingReservations)
        }
    }

    @Test fun ratingModesSendGenresAndKeepServerOrderWhenReloadingFirstPage() = runBlocking {
        val unratedId = UUID(0, 1)
        val higherRatedId = UUID(0, 2)
        val query = BookListQuery(
            search = "Title",
            genreIds = setOf(GENRE_ID, OTHER_GENRE_ID),
            sort = BookSort.RATING_DESC,
            limit = 3,
            offset = 3,
        )
        val requests = ArrayDeque(listOf("rating_desc" to 3, "rating_asc" to 0))
        withCatalog({ request ->
            val (sort, offset) = requests.removeFirst()
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/books", request.url.encodedPath)
            val parameters = request.url.parameters
            assertEquals(listOf(sort), parameters.getAll("sort"))
            assertEquals(listOf(GENRE_ID.toString(), OTHER_GENRE_ID.toString()), parameters.getAll("genreId"))
            assertEquals("Title", parameters["search"])
            assertEquals("3", parameters["limit"])
            assertEquals(offset.toString(), parameters["offset"])

            val items = listOf(
                summaryJson(rating = 4.2, reviewCount = 5),
                summaryJson(id = unratedId),
                summaryJson(id = higherRatedId, rating = 4.8, reviewCount = 10),
            ).joinToString(",") { "{$it}" }
            json("""{"items":[$items],"total":9,"limit":3,"offset":$offset}""")
        }) { catalog, _, _ ->
            for (pageQuery in listOf(query, query.copy(sort = BookSort.RATING_ASC, offset = 0))) {
                val page = (ListBooks(catalog)(pageQuery) as BookResult.Success).value
                assertEquals(CatalogPage(page.items, 9, 3, pageQuery.offset), page)
                assertEquals(listOf(BOOK_ID, unratedId, higherRatedId), page.items.map { it.id })
                assertEquals(listOf(4.2, null, 4.8), page.items.map { it.averageRating })
                assertEquals(listOf(5, 0, 10), page.items.map { it.reviewCount })
            }
            assertTrue(requests.isEmpty())
        }
    }

    @Test fun genresSendPaginationAndMapPage() = runBlocking {
        withCatalog({ request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/genres", request.url.encodedPath)
            assertEquals("limit=5&offset=2", request.url.toString().substringAfter('?'))
            json("""{"items":[{"id":"$GENRE_ID","name":"Fiction"}],"total":3,"limit":5,"offset":2}""")
        }) { catalog, _, _ ->
            assertEquals(
                BookResult.Success(CatalogPage(listOf(Genre(GENRE_ID, "Fiction")), 3, 5, 2)),
                ListGenres(catalog)(5, 2),
            )
        }
    }

    @Test fun createUsesAuthorAndGenreArraysAndDecodesNullableFields() = runBlocking {
        withCatalog({ request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/books", request.url.encodedPath)
            assertJsonBody(request, """
                {"title":"Title","authors":["Alice","Bob"],"genres":["Fiction"],"publisher":"Press",
                 "publicationYear":2020,"totalCopies":10,"acceptingReservations":true,
                 "series":null,"description":null,"isbn":null}
            """)
            json(detailJson(), HttpStatusCode.Created)
        }) { catalog, _, _ ->
            val book = (CreateBook(catalog)(CREATE) as BookResult.Success).value
            assertEquals("Press", book.publisher)
            assertEquals(2020, book.publicationYear)
            assertEquals(NOW, book.createdAt)
            assertEquals(NOW, book.updatedAt)
            assertNull(book.series)
            assertNull(book.description)
            assertNull(book.isbn)
            assertNull(book.archivedAt)
            assertNull(book.myReview)
            assertFalse(book.isFavorite)
            assertFalse(book.canReview)
        }
    }

    @Test fun patchDistinguishesAbsentFieldsAndExplicitNullAndPreservesFalseAndZero() = runBlocking {
        withCatalog({ request ->
            assertEquals(HttpMethod.Patch, request.method)
            assertEquals("/api/v1/books/$BOOK_ID", request.url.encodedPath)
            assertJsonBody(request, """
                {"authors":["Bob","Alice"],"genres":["Drama"],"totalCopies":0,"acceptingReservations":false,
                 "series":null,"description":"New description","isbn":null}
            """)
            json(detailJson())
        }) { catalog, _, _ ->
            val result = UpdateBook(catalog)(BOOK_ID, UpdateBookParams(
                authors = BookChange.Set(listOf("Bob", "Alice")),
                genres = BookChange.Set(listOf("Drama")),
                totalCopies = BookChange.Set(0),
                acceptingReservations = BookChange.Set(false),
                series = BookChange.Set(null),
                description = BookChange.Set("New description"),
                isbn = BookChange.Set(null),
            ))
            assertTrue(result is BookResult.Success)
        }
    }

    @Test fun detailsMapPopulatedOptionalAndStudentFields() = runBlocking {
        val review = """{"id":"$OTHER_GENRE_ID","author":"Alice","bookId":"$BOOK_ID","rating":5,
            "text":"Review","createdAt":"$NOW","updatedAt":"$NOW"}"""
        withCatalog({ request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/books/$BOOK_ID", request.url.encodedPath)
            json(detailJson(
                summary = summaryJson(coverUrl = "\"https://test.invalid/cover.webp\"", rating = 5.0, reviewCount = 1),
                series = "\"Series\"",
                description = "\"Description\"",
                isFavorite = true,
                canReview = true,
                myReview = review,
            ))
        }, user = STUDENT) { catalog, _, _ ->
            val book = (GetBook(catalog)(BOOK_ID) as BookResult.Success).value
            assertEquals("https://test.invalid/cover.webp", book.summary.coverUrl)
            assertEquals(5.0, book.summary.averageRating)
            assertEquals(1, book.summary.reviewCount)
            assertEquals("Series", book.series)
            assertEquals("Description", book.description)
            assertTrue(book.isFavorite)
            assertTrue(book.canReview)
            assertEquals(BookReview(OTHER_GENRE_ID, "Alice", BOOK_ID, 5, "Review", NOW, NOW), book.myReview)
        }
    }

    @Test fun archiveConsumesNoContentAndRestoreReturnsSameCardWithReservationsOff() = runBlocking {
        val requests = ArrayDeque(listOf(
            HttpMethod.Delete to "/api/v1/books/$BOOK_ID",
            HttpMethod.Get to "/api/v1/books/$BOOK_ID",
            HttpMethod.Post to "/api/v1/books/$BOOK_ID/restore",
        ))
        withCatalog({ request ->
            assertEquals(requests.removeFirst(), request.method to request.url.encodedPath)
            when (request.method) {
                HttpMethod.Delete -> respond("", HttpStatusCode.NoContent)
                HttpMethod.Get -> json(detailJson(
                    summary = summaryJson(accepting = false), archivedAt = "\"$NOW\"", isbn = "\"$ISBN\"",
                ))
                else -> json(detailJson(summary = summaryJson(accepting = false), isbn = "\"$ISBN\""))
            }
        }) { catalog, _, _ ->
            assertEquals(BookResult.Success(Unit), ArchiveBook(catalog)(BOOK_ID))
            val archived = (GetBook(catalog)(BOOK_ID) as BookResult.Success).value
            assertEquals(NOW, archived.archivedAt)
            assertFalse(archived.summary.acceptingReservations)
            val restored = (RestoreBook(catalog)(BOOK_ID) as BookResult.Success).value
            assertEquals(archived.copy(archivedAt = null), restored)
            assertEquals(BOOK_ID, restored.summary.id)
            assertEquals(ISBN, restored.isbn)
            assertTrue(requests.isEmpty())
        }
    }

    @Test fun isbnConflictKeepsCardIdAndArchiveFlagForCreateAndPatch() = runBlocking {
        withCatalog({ request ->
            if (request.method == HttpMethod.Get) {
                assertEquals("/api/v1/books/$BOOK_ID", request.url.encodedPath)
                json(detailJson(summary = summaryJson(accepting = false), archivedAt = "\"$NOW\"", isbn = "\"$ISBN\""))
            } else {
                val archived = request.method == HttpMethod.Post
                apiError(HttpStatusCode.Conflict, "ISBN_ALREADY_EXISTS", """{"bookId":"$BOOK_ID","archived":$archived}""")
            }
        }) { catalog, _, _ ->
            val creation = CreateBook(catalog)(CREATE.copy(isbn = ISBN)) as BookResult.Failure
            val conflict = creation.error as BookError.IsbnAlreadyExists
            assertEquals(BookError.IsbnAlreadyExists(BOOK_ID, archived = true), conflict)
            val existing = (GetBook(catalog)(conflict.bookId) as BookResult.Success).value
            assertEquals(ISBN, existing.isbn)
            assertEquals(NOW, existing.archivedAt)
            assertEquals(
                BookResult.Failure(BookError.IsbnAlreadyExists(BOOK_ID, archived = false)),
                UpdateBook(catalog)(OTHER_GENRE_ID, UpdateBookParams(isbn = BookChange.Set(ISBN))),
            )
        }
    }

    @Test fun mapsBusinessConflictsAndRejectsMalformedIsbnDetails() = runBlocking {
        val cases = listOf(
            Triple("STOCK_BELOW_COMMITTED", "{}", BookError.StockBelowCommitted),
            Triple("BOOK_HAS_ACTIVE_RESERVATIONS", "{}", BookError.BookHasActiveReservations),
            Triple("ISBN_ALREADY_EXISTS", """{"bookId":"$BOOK_ID","archived":"true"}""", BookError.Unknown),
            Triple("ISBN_ALREADY_EXISTS", """{"bookId":"invalid","archived":true}""", BookError.Unknown),
        )
        for ((code, details, expected) in cases) {
            withCatalog({ apiError(HttpStatusCode.Conflict, code, details) }) { catalog, _, _ ->
                val result = if (code == "BOOK_HAS_ACTIVE_RESERVATIONS") {
                    ArchiveBook(catalog)(BOOK_ID)
                } else {
                    UpdateBook(catalog)(BOOK_ID, UpdateBookParams(totalCopies = BookChange.Set(0)))
                }
                assertEquals(BookResult.Failure(expected), result)
            }
        }
    }

    @Test fun networkAndServerFailuresKeepTheSession() = runBlocking {
        withCatalog({ request ->
            if (request.method == HttpMethod.Get) throw IOException("Disconnected")
            respond("Bad gateway", HttpStatusCode.BadGateway)
        }) { catalog, auth, tokens ->
            val expected = BookResult.Failure(BookError.TemporaryFailure)
            assertEquals(expected, ListBooks(catalog)())
            assertEquals(expected, CreateBook(catalog)(CREATE))
            assertEquals(TOKEN, auth.currentSession()?.accessToken)
            assertEquals(TOKEN, tokens.value?.accessToken)
        }
    }

    @Test fun invalidSessionClearsOnlyOnMatchingCodeAndStopsFurtherRequests() = runBlocking {
        var requests = 0
        withCatalog({
            val code = if (++requests == 1) "INVALID_CREDENTIALS" else "INVALID_SESSION"
            apiError(HttpStatusCode.Unauthorized, code)
        }) { catalog, auth, tokens ->
            assertEquals(BookResult.Failure(BookError.Unknown), ListBooks(catalog)())
            assertEquals(TOKEN, auth.currentSession()?.accessToken)
            val expected = BookResult.Failure(BookError.InvalidSession)
            assertEquals(expected, ListBooks(catalog)())
            assertNull(auth.currentSession())
            assertNull(tokens.value)
            assertEquals(expected, ListBooks(catalog)())
            assertEquals(2, requests)
        }
    }

    @Test fun delayedInvalidSessionResponseKeepsNewSession() = runBlocking {
        val requested = CompletableDeferred<Unit>()
        val signedIn = CompletableDeferred<Unit>()
        withCatalog({ request ->
            if (request.url.encodedPath == "/api/v1/auth/login") {
                json("""{"accessToken":"$NEW_TOKEN","tokenType":"Bearer","expiresAt":"$EXPIRES","user":$STUDENT}""")
            } else {
                requested.complete(Unit)
                signedIn.await()
                apiError(HttpStatusCode.Unauthorized, "INVALID_SESSION")
            }
        }) { catalog, auth, tokens ->
            val result = this@runBlocking.async { GetBook(catalog)(BOOK_ID) }
            requested.await()
            try {
                assertTrue(auth.login(LoginParams("student", "password")) is AuthResult.Success)
            } finally {
                signedIn.complete(Unit)
            }
            assertEquals(BookResult.Failure(BookError.InvalidSession), result.await())
            assertEquals(NEW_TOKEN, auth.currentSession()?.accessToken)
            assertEquals(NEW_TOKEN, tokens.value?.accessToken)
        }
    }

    @Test fun accountNotApprovedRefreshesPendingAndRejectedStatuses() = runBlocking {
        for (status in listOf(AccountStatus.PENDING, AccountStatus.REJECTED)) {
            var refreshes = 0
            withCatalog({ request ->
                if (request.url.encodedPath == "/api/v1/auth/me") {
                    refreshes++
                    json(STUDENT.replace("ACTIVE", status.name))
                } else {
                    apiError(HttpStatusCode.Forbidden, "ACCOUNT_NOT_APPROVED")
                }
            }, user = STUDENT) { catalog, auth, tokens ->
                assertEquals(BookResult.Failure(BookError.AccountNotApproved), ListGenres(catalog)())
                assertEquals(1, refreshes)
                assertEquals(status, auth.currentSession()?.user?.status)
                assertEquals(TOKEN, tokens.value?.accessToken)
            }
        }
    }

    private suspend fun withCatalog(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
        user: String = LIBRARIAN,
        test: suspend CatalogFixture.(DefaultBookRepository, DefaultAuthRepository, MemoryTokenStore) -> Unit,
    ) {
        var restoring = true
        val engine = MockEngine { request ->
            if (request.url.encodedPath != "/api/v1/auth/login") {
                assertEquals("Bearer $TOKEN", request.headers[HttpHeaders.Authorization])
            }
            if (restoring) {
                assertEquals("/api/v1/auth/me", request.url.encodedPath)
                restoring = false
                json(user)
            } else {
                handler(request)
            }
        }
        val tokens = MemoryTokenStore()
        HttpClient(engine) { configureBookioClient() }.use { client ->
            val auth = DefaultAuthRepository(AuthRemoteDataSource(client, ORIGIN), tokens, object : Clock {
                override fun now() = NOW
            })
            assertTrue(auth.restoreSession() is RestoreSessionResult.Restored)
            val remote = BookRemoteDataSource(client, ORIGIN)
            val protectedRequests = ProtectedRequests(auth)
            val books = DefaultBookRepository(remote, protectedRequests)
            val reviews = DefaultReviewRepository(remote, protectedRequests)
            CatalogFixture(remote, books, reviews).test(books, auth, tokens)
        }
    }

    private class CatalogFixture(
        private val remote: BookRemoteDataSource,
        val favorites: FavoritesRepository,
        val reviews: ReviewRepository,
    ) {
        fun coverUpload(auth: DefaultAuthRepository, prepare: suspend (SelectedBookCover) -> ByteArray?) =
            UploadBookCover(DefaultBookCoverRepository(remote, ProtectedRequests(auth), prepare))
    }

    private fun assertJsonBody(request: HttpRequestData, expected: String) {
        val body = request.body as OutgoingContent.ByteArrayContent
        assertEquals(ContentType.Application.Json, body.contentType?.withoutParameters())
        assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(body.bytes().decodeToString()))
    }

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))

    private fun MockRequestHandleScope.apiError(status: HttpStatusCode, code: String, details: String = "{}") =
        json("""{"error":{"code":"$code","message":"Display text","details":$details}}""", status)

    private fun reviewJson(review: BookReview) =
        """{"id":"${review.id}","author":"${review.author}","bookId":"${review.bookId}","rating":${review.rating},
           "text":"${review.text}","createdAt":"${review.createdAt}","updatedAt":"${review.updatedAt}"}"""

    private fun detailJson(
        summary: String = summaryJson(),
        archivedAt: String = "null",
        isbn: String = "null",
        series: String = "null",
        description: String = "null",
        isFavorite: Boolean = false,
        canReview: Boolean = false,
        myReview: String = "null",
    ) = """
        {$summary,
         "publisher":"Press","publicationYear":2020,"series":$series,"description":$description,"isbn":$isbn,
         "createdAt":"$NOW","updatedAt":"$NOW","archivedAt":$archivedAt,
         "isFavorite":$isFavorite,"canReview":$canReview,"myReview":$myReview}
    """.trimIndent()

    private fun summaryJson(
        accepting: Boolean = true,
        coverUrl: String = "null",
        rating: Double? = null,
        reviewCount: Int = 0,
        reserved: Int = 0,
        borrowed: Int = 0,
        id: UUID = BOOK_ID,
    ) = """
        "id":"$id","title":"Title","authors":["Alice","Bob"],"genres":["Fiction"],"coverUrl":$coverUrl,
        "averageRating":$rating,"reviewCount":$reviewCount,"totalCopies":10,"reservedCopies":$reserved,
        "borrowedCopies":$borrowed,"availableCopies":${10 - reserved - borrowed},"acceptingReservations":$accepting
    """.trimIndent()

    private class MemoryTokenStore : TokenStore {
        var value: StoredToken? = StoredToken(TOKEN, EXPIRES)
        override suspend fun read() = value
        override suspend fun write(token: StoredToken) { value = token }
        override suspend fun clear() { value = null }
    }

    private companion object {
        const val ORIGIN = "https://test.invalid"
        val COVER_SOURCE = SelectedBookCover { error("Opened source in test preparer") }
        const val ISBN = "9780306406157"
        val BOOK_ID: UUID = UUID.fromString("20000000-0000-4000-8000-000000000001")
        val GENRE_ID: UUID = UUID.fromString("20000000-0000-4000-8000-000000000002")
        val OTHER_GENRE_ID: UUID = UUID.fromString("20000000-0000-4000-8000-000000000003")
        val TOKEN = "a".repeat(43)
        val NEW_TOKEN = "b".repeat(43)
        val NOW = Instant.parse("2026-11-29T12:00:00Z")
        val EXPIRES = Instant.parse("2026-12-29T12:00:00Z")
        const val STUDENT = """{"id":"20000000-0000-4000-8000-000000000004","login":"student",
            "lastName":"Ivanov","firstName":"Ivan","middleName":null,"grade":8,"classLetter":"А",
            "role":"STUDENT","status":"ACTIVE"}"""
        const val LIBRARIAN = """{"id":"20000000-0000-4000-8000-000000000005","login":"librarian",
            "lastName":"Petrova","firstName":"Anna","middleName":null,"grade":null,"classLetter":null,
            "role":"LIBRARIAN","status":"ACTIVE"}"""
        val CREATE = CreateBookParams("Title", listOf("Alice", "Bob"), listOf("Fiction"), "Press", 2020, 10, true)
    }
}
