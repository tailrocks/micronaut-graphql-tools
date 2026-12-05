package example

import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation

@GraphQLClient(schema = "books")
interface BookClient {

    @GraphQLOperation("Merged")
    fun merged(showPages: Boolean): Book

    @GraphQLOperation("Shared")
    fun shared(showPages: Boolean): Book

    @GraphQLOperation("ConditionalParent")
    fun conditionalParent(showBook: Boolean): Book?

    @GraphQLOperation("ConditionalParents")
    fun conditionalParents(showTitle: Boolean, showPages: Boolean): Book?

    @GraphQLOperation("NeverAbstractBranch")
    fun neverAbstractBranch(): NodeResult

    @GraphQLOperation("NeverNarrowInterfaceBranch")
    fun neverNarrowInterfaceBranch(): NodeResult

    @GraphQLOperation("SimplifiableCoverage")
    fun simplifiableCoverage(g01: Boolean, g02: Boolean, g03: Boolean, g04: Boolean, g05: Boolean, g06: Boolean,
                             g07: Boolean, g08: Boolean, g09: Boolean, g10: Boolean, g11: Boolean, g12: Boolean,
                             g13: Boolean, g14: Boolean, g15: Boolean, g16: Boolean, g17: Boolean, g18: Boolean,
                             g19: Boolean, g20: Boolean, g21: Boolean, g22: Boolean, g23: Boolean, g24: Boolean,
                             g25: Boolean, h01: Boolean, h02: Boolean, h03: Boolean, h04: Boolean, h05: Boolean,
                             h06: Boolean, h07: Boolean, h08: Boolean, h09: Boolean, h10: Boolean, h11: Boolean,
                             h12: Boolean, h13: Boolean, h14: Boolean, h15: Boolean, h16: Boolean, h17: Boolean,
                             h18: Boolean, h19: Boolean, h20: Boolean, h21: Boolean, h22: Boolean, h23: Boolean,
                             h24: Boolean, h25: Boolean, paired: Boolean): Book

    @GraphQLOperation("UncoveredCoverage")
    fun uncoveredCoverage(showPages: Boolean): Book
}
