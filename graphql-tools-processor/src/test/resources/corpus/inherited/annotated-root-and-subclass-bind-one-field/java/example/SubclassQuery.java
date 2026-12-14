package example;

import jakarta.inject.Singleton;

@Singleton
public class SubclassQuery extends AnnotatedQuery {

    public String greeting() {
        return "hello from the subclass";
    }

}
