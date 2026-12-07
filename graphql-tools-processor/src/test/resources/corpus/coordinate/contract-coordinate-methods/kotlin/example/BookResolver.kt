package example

import jakarta.inject.Singleton

@Singleton
class BookResolver : BookResolverContract {
    override fun summary(book: Book): String = "Summary of ${book.title}"
}
