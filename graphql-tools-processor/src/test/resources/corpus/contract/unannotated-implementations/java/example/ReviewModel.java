package example;

public class ReviewModel implements ReviewGraph {

    private final String text;
    private final int rating;

    public ReviewModel(String text, int rating) {
        this.text = text;
        this.rating = rating;
    }

    @Override
    public String getText() {
        return text;
    }

    @Override
    public int getRating() {
        return rating;
    }

}
