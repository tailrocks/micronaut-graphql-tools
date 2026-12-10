package example;

public class FeaturedReviewModel implements ReviewGraph {

    private final String text;
    private final int rating;
    private final String badge;

    public FeaturedReviewModel(String text, int rating, String badge) {
        this.text = text;
        this.rating = rating;
        this.badge = badge;
    }

    @Override
    public String getText() {
        return text;
    }

    @Override
    public int getRating() {
        return rating;
    }

    public String getBadge() {
        return badge;
    }

}
