package example

import jakarta.inject.Singleton

@Singleton
class BookQuery implements BookQueryContract {
    Book book(String id) {
        new Book(id: id, title: "Title ${id}")
    }
}
