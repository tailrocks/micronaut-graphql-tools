package example;

public class UnknownSection implements Section {
    @Override
    public String getId() {
        return "unknown";
    }

    @Override
    public String getTitle() {
        return "Unknown";
    }
}
