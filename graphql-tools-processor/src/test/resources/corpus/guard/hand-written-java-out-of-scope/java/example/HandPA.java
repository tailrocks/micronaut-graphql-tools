package example;

import io.micronaut.core.annotation.Introspected;

@Introspected
public class HandPA implements PA {

    @Override
    public Integer getX() {
        return 1;
    }

}
