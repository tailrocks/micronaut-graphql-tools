package example;

public class TagModel implements TagGraph {

    private final String label;

    public TagModel(String label) {
        this.label = label;
    }

    @Override
    public String getLabel() {
        return label;
    }

}
