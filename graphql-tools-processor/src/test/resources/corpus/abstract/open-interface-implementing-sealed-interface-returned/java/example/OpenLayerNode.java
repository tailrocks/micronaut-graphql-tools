package example;

public sealed interface OpenLayerNode permits OpenLayerEntity {
    String getTitle();
}
