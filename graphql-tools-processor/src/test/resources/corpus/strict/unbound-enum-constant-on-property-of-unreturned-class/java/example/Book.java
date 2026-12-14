package example;

import io.micronaut.core.annotation.Introspected;

@Introspected
public class Book {

    public String getTitle() {
        return "unused";
    }

    public LegacyKind getKind() {
        return LegacyKind.MANGA;
    }

}
