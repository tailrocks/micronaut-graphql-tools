package example;

import io.micronaut.graphql.tools.execution.GraphQLDataLoaderOptionsCustomizer;
import jakarta.inject.Singleton;
import org.dataloader.DataLoaderOptions;

@Singleton
public class NameLoaderOptions implements GraphQLDataLoaderOptionsCustomizer {

    @Override
    public String getLoaderName() {
        return "nameLoader";
    }

    @Override
    public DataLoaderOptions customize(DataLoaderOptions options) {
        return new DataLoaderOptions() {
            @Override
            public boolean cachingEnabled() {
                return false;
            }
        };
    }

}
