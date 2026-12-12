package example;

import io.micronaut.core.annotation.Introspected;

@Introspected
public class HandPA implements PA {

    private final Integer x;

    public HandPA(Integer x) {
        this.x = x;
    }

    @Override
    public Integer getX() {
        return x;
    }

}
