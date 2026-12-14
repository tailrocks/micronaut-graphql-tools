package example;

import jakarta.inject.Singleton;

@Singleton
public class TypeChild extends TypeParent {

    public String label(Book book) {
        return "label " + book.getTitle();
    }

}
