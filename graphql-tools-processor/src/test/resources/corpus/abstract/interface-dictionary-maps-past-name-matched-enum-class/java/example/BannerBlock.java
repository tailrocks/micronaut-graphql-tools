package example;

import io.micronaut.core.annotation.Introspected;

@Introspected
public class BannerBlock implements Block {
    @Override
    public String getId() {
        return "legacy";
    }

    public LegacyKind getKind() {
        return LegacyKind.BANNER;
    }
}
