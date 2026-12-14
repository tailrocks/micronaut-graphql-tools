package example;

import io.micronaut.core.annotation.Introspected;

@Introspected
public class BannerView implements Block {
    @Override
    public String getId() {
        return "banner";
    }

    public BlockKind getKind() {
        return BlockKind.BOOKS;
    }
}
