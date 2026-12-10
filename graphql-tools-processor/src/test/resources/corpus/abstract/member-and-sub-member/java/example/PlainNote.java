package example;

import io.micronaut.core.annotation.Introspected;

@Introspected
public class PlainNote implements Wrapper {

    public String getBody() {
        return "b";
    }

}
