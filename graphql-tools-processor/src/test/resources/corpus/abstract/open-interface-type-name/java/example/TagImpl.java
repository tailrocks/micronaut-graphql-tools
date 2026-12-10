package example;

import io.micronaut.core.annotation.Introspected;

@Introspected
public class TagImpl implements TagEntity {

    @Override
    public String getId() {
        return "1";
    }

    @Override
    public String getLabel() {
        return "first";
    }

}
