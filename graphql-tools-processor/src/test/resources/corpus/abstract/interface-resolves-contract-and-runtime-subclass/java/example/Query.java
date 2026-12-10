package example;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {
    public List<ResultGraph> tracks() {
        LiveSongModel live = new LiveSongModel();
        live.setName("Intro (live)");
        return List.of(live, new AlbumModel() {
            @Override
            public String getName() {
                return "Debut";
            }
        });
    }
}
