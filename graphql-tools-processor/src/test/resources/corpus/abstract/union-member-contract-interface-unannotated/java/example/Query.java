package example;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {
    public List<ResultGraph> results() {
        SongModel intro = new SongModel();
        intro.setName("Intro");
        LiveSongModel live = new LiveSongModel();
        live.setName("Intro (live)");
        AlbumModel debut = new AlbumModel();
        debut.setName("Debut");
        return List.of(intro, live, debut);
    }
}
