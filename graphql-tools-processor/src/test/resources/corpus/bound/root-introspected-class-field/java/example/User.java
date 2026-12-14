package example;

import io.micronaut.core.annotation.Introspected;

@Introspected
public class User {

    public String getUsername() {
        return "test";
    }

}
