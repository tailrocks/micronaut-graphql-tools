/*
 * Copyright 2021-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package example.library

import graphql.ExecutionResult
import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.internal.model.GraphQLBeanIntrospectionRegistry
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledInNativeImage
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import java.util.concurrent.TimeUnit

// The application starts in strict mode (the default) over Kotlin contracts and models that the code generator wrote, with no
// hand-written dictionary, introspection or marker code.
class GeneratedBindingTest {

    private lateinit var context: ApplicationContext
    private lateinit var graphQL: GraphQL

    @BeforeEach
    fun start() {
        context = ApplicationContext.run()
        graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema::class.java)).build()
    }

    @AfterEach
    fun stop() {
        context.close()
    }

    private fun data(query: String): Map<String, Any?> {
        val result = graphQL.execute(query)
        assertTrue(result.errors.isEmpty(), result.errors.toString())
        return checkNotNull(result.getData<Map<String, Any?>>())
    }

    @Test
    fun theApplicationRunsInStrictMode() {
        assertEquals("true", context.getProperty("micronaut.graphql.tools.strict", String::class.java).orElse("true"))
    }

    @Test
    fun aQueryOverAGeneratedDataClassReturnsItsData() {
        assertEquals(
            mapOf("book" to mapOf("id" to "b1", "title" to "Engines", "subtitle" to "A history", "genre" to "HISTORY",
                "year" to 1843, "author" to mapOf("name" to "Ada", "born" to "1815-12-10T00:00:00Z"))),
            data("{ book(id: \"b1\") { id title subtitle genre year author { name born } } }")
        )
    }

    @Test
    fun aTypeContractServesAFieldThatIsAbsentFromTheDataClass() {
        assertEquals(mapOf("book" to mapOf("summary" to "Cosmos (1980) by Carl")), data("{ book(id: \"b2\") { summary } }"))
    }

    @Test
    fun aTypeContractServesAFieldWithArguments() {
        assertEquals(
            mapOf("book" to mapOf("reviews" to listOf(mapOf("id" to "r1", "stars" to 5, "text" to "Superb")))),
            data("{ book(id: \"b1\") { reviews(first: 1) { id stars text } } }")
        )
        assertEquals(3, ((data("{ book(id: \"b1\") { reviews { id } } }")["book"] as Map<*, *>)["reviews"] as List<*>).size)
    }

    @Test
    fun aCustomScalarAndAnEnumBind() {
        assertEquals(mapOf("started" to "2024-01-02T03:04:05Z"), data("{ started }"))
        assertEquals(mapOf("books" to listOf(mapOf("title" to "Cosmos"))), data("{ books(filter: { genre: SCIENCE }) { title } }"))
    }

    @Test
    fun aFieldNamedLikeAKeywordBindsThroughTheCoordinateOfItsContract() {
        assertEquals(mapOf("class" to "keyword"), data("{ class }"))
    }

    @Test
    fun anInputThatTracksOmissionTellsOmittedFromNull() {
        assertEquals(
            mapOf("patchBook" to mapOf("title" to "Engines II", "subtitle" to "A history", "year" to 1843)),
            data("mutation { patchBook(id: \"b1\", patch: { title: \"Engines II\" }) { title subtitle year } }")
        )
        val cleared = data("mutation { patchBook(id: \"b1\", patch: { subtitle: null, year: 1850 }) { title subtitle year } }")
        val book = cleared["patchBook"] as Map<*, *>
        assertEquals("Engines II", book["title"])
        assertNull(book["subtitle"])
        assertEquals(1850, book["year"])
    }

    @Test
    fun aMutationOverAGeneratedInputAndASubscriptionOverAGeneratedDataClass() {
        val subscription = graphQL.execute("subscription { bookAdded { title } }")
        assertTrue(subscription.errors.isEmpty(), subscription.errors.toString())
        val events = checkNotNull(subscription.getData<Publisher<ExecutionResult>>()) { "the subscription returned no event publisher" }
        val received = Flux.from(events).take(1).collectList().toFuture()
        val added = data("mutation { addBook(input: { title: \"Orbits\", genre: SCIENCE, authorId: \"a2\", year: 2001 }) { title genre author { name } } }")
        assertEquals(mapOf("addBook" to mapOf("title" to "Orbits", "genre" to "SCIENCE", "author" to mapOf("name" to "Carl"))), added)
        val event = received.orTimeout(10, TimeUnit.SECONDS).join()?.get(0)?.getData<Map<String, Any?>>()
        assertEquals(mapOf("bookAdded" to mapOf("title" to "Orbits")), event)
    }

    @Test
    @DisabledInNativeImage // reads the contracts by reflection, which a native image does not keep
    fun theGeneratedContractsAreSuspendFunctionsAndTheSubscriptionIsAFlow() {
        val query = example.generated.resolver.BookQueryResolver::class.java.methods.single { it.name == "book" }
        val subscription = example.generated.resolver.BookAddedSubscriptionResolver::class.java.methods.single { it.name == "bookAdded" }
        assertEquals(kotlin.coroutines.Continuation::class.java, query.parameterTypes.last())
        assertEquals(kotlinx.coroutines.flow.Flow::class.java, subscription.returnType)
    }

    @Test
    fun aSuspendContractServesAQuery() {
        assertEquals("Engines", data("{ book(id: \"b1\") { title } }").let { (it["book"] as Map<*, *>)["title"] })
    }

    @Test
    fun anOpenInterfaceTypeThatImplementsASealedInterfaceIsServedByAHandWrittenClass() {
        assertEquals(
            mapOf(
                "tags" to listOf(
                    mapOf("__typename" to "Tag", "id" to "t1", "label" to "first"),
                    mapOf("__typename" to "Tag", "id" to "t2", "label" to "second")
                )
            ),
            data("{ tags { __typename id label } }")
        )
    }

    @Test
    fun aGeneratedInterfaceTypeIsServedByAHandWrittenClass() {
        assertEquals(
            mapOf("notes" to listOf(mapOf("id" to "n1", "text" to "first"), mapOf("id" to "n2", "text" to "second"))),
            data("{ notes { id text } }")
        )
    }

    @Test
    fun anInterfaceChainThatRepeatsAnInheritedPropertyIsServedByAHandWrittenClass() {
        assertEquals(
            mapOf("entries" to listOf(mapOf("id" to "e1", "title" to "Dune", "pages" to 412), mapOf("id" to "e2", "title" to "Emma", "pages" to 474))),
            data("{ entries { id title pages } }")
        )
    }

    @Test
    fun aGeneratedSealedInterfaceResolvesEveryMember() {
        assertEquals("Book", (data("{ node(id: \"b1\") { __typename } }")["node"] as Map<*, *>)["__typename"])
        assertEquals("Author", (data("{ node(id: \"a1\") { __typename } }")["node"] as Map<*, *>)["__typename"])
        assertEquals("Review", (data("{ node(id: \"r1\") { __typename } }")["node"] as Map<*, *>)["__typename"])
    }

    @Test
    fun aGeneratedSealedUnionResolvesEveryMember() {
        val search = data("{ search(text: \"\") { __typename ... on Book { title } ... on Author { name } } }")
        val hits = search["search"] as List<*>
        assertEquals(listOf("Author", "Book"), hits.map { (it as Map<*, *>)["__typename"] }.distinct().sortedBy { it as String })
    }

    @Test
    fun aTypeThatBelongsToTwoUnionsResolvesInBoth() {
        val search = data("{ search(text: \"Engines\") { __typename ... on Book { title } } }")
        assertEquals(listOf(mapOf("__typename" to "Book", "title" to "Engines")), search["search"])
        val citations = data("{ citations { __typename ... on Book { title } ... on Review { stars } } }")
        val found = citations["citations"] as List<*>
        assertEquals(listOf("Book", "Review"), found.map { (it as Map<*, *>)["__typename"] }.distinct().sortedBy { it as String })
    }

    // #1084: the generated open interface of a type with a type-name suffix carries its SDL name, so the binding maps it to Caption. Checked at the
    // type-resolution level (the contract candidate the binding derives from), not through a query response.
    @Test
    fun anOpenInterfaceTypeWithATypeNameSuffixUsesItsSchemaName() {
        val generated = example.typenamesuffix.model.CaptionDto::class.java
        assertEquals("Caption", generated.getAnnotation(GraphQLType::class.java).name)
        val candidate = GraphQLBeanIntrospectionRegistry().contractCandidates
            .single { it.className() == generated.name }
        assertEquals("CaptionDto", candidate.simpleName())
        assertEquals("Caption", candidate.declaredName())
    }

    @Test
    fun aBooleanFieldWhoseNameStartsWithIsBindsUnderItsSchemaName() {
        assertEquals(mapOf("shelf" to mapOf("id" to "s1", "isOpen" to true, "label" to "Atlas")), data("{ shelf(id: \"s1\") { id isOpen label } }"))
    }
}
