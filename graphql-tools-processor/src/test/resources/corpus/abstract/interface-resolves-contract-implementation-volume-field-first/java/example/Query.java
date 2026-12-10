package example;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {
    public VolumeModel volume() {
        VolumeModel volume = new VolumeModel();
        volume.setTitle("Hardcover");
        return volume;
    }

    public List<ShelvedGraph> shelf() {
        return List.of(new PaperbackModel(), new MagazineModel());
    }
}
