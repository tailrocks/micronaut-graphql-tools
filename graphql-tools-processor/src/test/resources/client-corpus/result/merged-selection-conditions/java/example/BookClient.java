package example;

import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;

@GraphQLClient(schema = "books")
public interface BookClient {

    @GraphQLOperation("Merged")
    Book merged(boolean showPages);

    @GraphQLOperation("Shared")
    Book shared(boolean showPages);

    @GraphQLOperation("ConditionalParent")
    Book conditionalParent(boolean showBook);

    @GraphQLOperation("ConditionalParents")
    Book conditionalParents(boolean showTitle, boolean showPages);

    @GraphQLOperation("NeverAbstractBranch")
    NodeResult neverAbstractBranch();

    @GraphQLOperation("NeverNarrowInterfaceBranch")
    NodeResult neverNarrowInterfaceBranch();

    @GraphQLOperation("SimplifiableCoverage")
    Book simplifiableCoverage(boolean g01, boolean g02, boolean g03, boolean g04, boolean g05, boolean g06, boolean g07,
                              boolean g08, boolean g09, boolean g10, boolean g11, boolean g12, boolean g13, boolean g14,
                              boolean g15, boolean g16, boolean g17, boolean g18, boolean g19, boolean g20, boolean g21,
                              boolean g22, boolean g23, boolean g24, boolean g25, boolean h01, boolean h02, boolean h03,
                              boolean h04, boolean h05, boolean h06, boolean h07, boolean h08, boolean h09, boolean h10,
                              boolean h11, boolean h12, boolean h13, boolean h14, boolean h15, boolean h16, boolean h17,
                              boolean h18, boolean h19, boolean h20, boolean h21, boolean h22, boolean h23, boolean h24,
                              boolean h25, boolean paired);

    @GraphQLOperation("UncoveredCoverage")
    Book uncoveredCoverage(boolean showPages);
}
