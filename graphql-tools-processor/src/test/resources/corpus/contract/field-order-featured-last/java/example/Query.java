package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;

import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {

    public CardModel featured() {
        return new CardModel("Ace");
    }

    public List<FaceGraph> deck() {
        return List.of(new CardModel("Ace"), new FoilCardModel("Ace (foil)"));
    }

}
