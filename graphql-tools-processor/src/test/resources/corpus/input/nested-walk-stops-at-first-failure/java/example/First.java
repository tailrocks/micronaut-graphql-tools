package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;

@GraphQLInput
public class First {

    private Leaf leaf;

    public Leaf getLeaf() {
        return leaf;
    }

    public void setLeaf(Leaf leaf) {
        this.leaf = leaf;
    }

}
