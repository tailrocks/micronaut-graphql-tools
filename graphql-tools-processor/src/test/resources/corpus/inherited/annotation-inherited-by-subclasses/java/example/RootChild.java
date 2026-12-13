package example;

import jakarta.inject.Singleton;

@Singleton
public class RootChild extends RootParent {

    public String greeting() {
        return "hello";
    }

    public Book book() {
        return new Book("Dune");
    }

}
