package example;

public class BannerBlock implements Block {
    @Override
    public String getId() {
        return "banner";
    }

    public BlockKind getKind() {
        return BlockKind.BANNER;
    }
}
