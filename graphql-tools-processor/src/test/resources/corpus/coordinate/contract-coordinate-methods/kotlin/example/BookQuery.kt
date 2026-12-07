package example

import jakarta.inject.Singleton

@Singleton
class BookQuery : BookQueryContract {
    override fun book(id: String): Book = Book(id, "Title $id")
}
