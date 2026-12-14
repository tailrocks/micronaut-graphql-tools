package example;

import jakarta.inject.Singleton;

@Singleton
public class RootResolverImplementation extends AbstractRootResolver {

    @Override
    public String hello() {
        return "hello";
    }

}
