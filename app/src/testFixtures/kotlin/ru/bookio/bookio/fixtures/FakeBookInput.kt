package ru.bookio.bookio.fixtures

internal class InvalidBookData : RuntimeException()

internal fun requiredText(input: String, max: Int): String {
    val value = optionalText(input, max)
    return value ?: throw InvalidBookData()
}

internal fun optionalText(input: String?, max: Int): String? {
    val value = input?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (value.codePointCount(0, value.length) > max) throw InvalidBookData()
    return value
}

internal fun normalizeNames(names: List<String>, max: Int): List<String> {
    if (names.isEmpty()) throw InvalidBookData()
    return names.map { requiredText(it, max) }.distinctBy { it.lowercase() }
}

internal fun normalizeGenres(names: List<String>): List<String> {
    val genres = normalizeNames(names, 80)
    if (genres.size > 10) throw InvalidBookData()
    return genres
}

internal fun normalizeYear(year: Int): Int {
    if (year !in 1..2100) throw InvalidBookData()
    return year
}

internal fun normalizeTotal(total: Int): Int {
    if (total < 0) throw InvalidBookData()
    return total
}

internal fun normalizeIsbn(input: String?): String? {
    val isbn = optionalText(input, 32)?.filterNot { it.isWhitespace() || it == '-' } ?: return null
    if (isbn10Pattern.matches(isbn)) {
        val sum = isbn.take(9).mapIndexed { index, char -> (10 - index) * char.digitToInt() }.sum()
        val checkDigit = if (isbn.last().equals('X', ignoreCase = true)) 10 else isbn.last().digitToInt()
        if ((sum + checkDigit) % 11 != 0) throw InvalidBookData()
        val prefix = "978" + isbn.take(9)
        return prefix + isbn13CheckDigit(prefix)
    }
    if (isbn13Pattern.matches(isbn) && isbn.last().digitToInt() == isbn13CheckDigit(isbn.take(12))) {
        return isbn
    }
    throw InvalidBookData()
}

private val isbn10Pattern = Regex("[0-9]{9}[0-9Xx]")
private val isbn13Pattern = Regex("(978|979)[0-9]{10}")

private fun isbn13CheckDigit(prefix: String): Int {
    val sum = prefix.mapIndexed { index, char -> char.digitToInt() * (if (index % 2 == 0) 1 else 3) }.sum()
    return (10 - sum % 10) % 10
}
