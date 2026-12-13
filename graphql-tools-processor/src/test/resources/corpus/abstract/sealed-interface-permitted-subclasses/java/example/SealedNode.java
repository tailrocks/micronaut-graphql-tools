package example;

public sealed interface SealedNode permits Mu, Nu {
    String getTitle();
}
