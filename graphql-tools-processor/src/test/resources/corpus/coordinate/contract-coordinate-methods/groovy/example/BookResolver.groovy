package example

import jakarta.inject.Singleton

@Singleton
class BookResolver implements BookResolverContract {
    String summary(Book book) {
        "Summary of ${book.title}"
    }
}
