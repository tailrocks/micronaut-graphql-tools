package example;

import io.micronaut.core.annotation.Introspected;

@Introspected
public final class ClassNamed implements Named {

    private final String name;

    public ClassNamed(String name) {
        this.name = name;
    }

    @Override
    public String name() {
        return name;
    }

    public String extra() {
        return "extra-" + name;
    }

}
