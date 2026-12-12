package example;

public class NotFoundException extends RuntimeException {

    final int id;

    public NotFoundException(int id) {
        super("no item " + id);
        this.id = id;
    }

}
