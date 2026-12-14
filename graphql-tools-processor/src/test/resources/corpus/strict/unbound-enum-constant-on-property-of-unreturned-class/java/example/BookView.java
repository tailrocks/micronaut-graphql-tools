package example;

import io.micronaut.core.annotation.Introspected;

@Introspected
public class BookView {

    public String getTitle() {
        return "view";
    }

    public Kind getKind() {
        return Kind.FICTION;
    }

}
