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
package example.library;

import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import io.micronaut.context.ApplicationContext;
import io.micronaut.graphql.tools.annotation.GraphQLType;
import io.micronaut.graphql.tools.internal.model.GraphQLBeanIntrospectionRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The application starts in strict mode (the default) over contracts and models that
// the code generator wrote, with no hand-written dictionary, introspection or marker code.
class GeneratedBindingTest {

    private ApplicationContext context;
    private GraphQL graphQL;

    @BeforeEach
    void start() {
        context = ApplicationContext.run();
        graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema.class)).build();
    }

    @AfterEach
    void stop() {
        context.close();
    }

    private Map<String, Object> data(String query) {
        ExecutionResult result = graphQL.execute(query);
        assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
        return result.getData();
    }

    @Test
    void theApplicationRunsInStrictMode() {
        assertEquals("true", context.getProperty("micronaut.graphql.tools.strict", String.class).orElse("true"));
    }

    @Test
    void aQueryOverAGeneratedRecordReturnsItsData() {
        assertEquals(Map.of("book", Map.of("id", "b1", "title", "Engines", "subtitle", "A history", "genre", "HISTORY",
                        "year", 1843, "author", Map.of("name", "Ada", "born", "1815-12-10T00:00:00Z"))),
                data("{ book(id: \"b1\") { id title subtitle genre year author { name born } } }"));
    }

    @Test
    void aTypeContractServesAFieldThatIsAbsentFromTheRecord() {
        assertEquals(Map.of("book", Map.of("summary", "Cosmos (1980) by Carl")), data("{ book(id: \"b2\") { summary } }"));
    }

    @Test
    void aTypeContractServesAFieldWithArguments() {
        assertEquals(Map.of("book", Map.of("reviews", List.of(Map.of("id", "r1", "stars", 5, "text", "Superb")))),
                data("{ book(id: \"b1\") { reviews(first: 1) { id stars text } } }"));
        assertEquals(3, ((List<?>) ((Map<?, ?>) data("{ book(id: \"b1\") { reviews { id } } }").get("book")).get("reviews")).size());
    }

    @Test
    void aCustomScalarAndAnEnumBind() {
        assertEquals(Map.of("started", "2024-01-02T03:04:05Z"), data("{ started }"));
        assertEquals(Map.of("books", List.of(Map.of("title", "Cosmos"))), data("{ books(filter: { genre: SCIENCE }) { title } }"));
    }

    @Test
    void aFieldNamedLikeAKeywordBindsThroughTheCoordinateOfItsContract() {
        assertEquals(Map.of("class", "keyword"), data("{ class }"));
    }

    @Test
    void anInputThatTracksOmissionTellsOmittedFromNull() {
        assertEquals(Map.of("patchBook", Map.of("title", "Engines II", "subtitle", "A history", "year", 1843)),
                data("mutation { patchBook(id: \"b1\", patch: { title: \"Engines II\" }) { title subtitle year } }"));
        Map<String, Object> cleared = data("mutation { patchBook(id: \"b1\", patch: { subtitle: null, year: 1850 }) { title subtitle year } }");
        Map<?, ?> book = (Map<?, ?>) cleared.get("patchBook");
        assertEquals("Engines II", book.get("title"));
        assertEquals(null, book.get("subtitle"));
        assertEquals(1850, book.get("year"));
    }

    @Test
    void aMutationOverAGeneratedInputAndASubscriptionOverAGeneratedRecord() {
        ExecutionResult subscription = graphQL.execute("subscription { bookAdded { title } }");
        assertTrue(subscription.getErrors().isEmpty(), subscription.getErrors().toString());
        Publisher<ExecutionResult> events = subscription.getData();
        Flux<ExecutionResult> flux = Flux.from(events).take(1);
        var received = flux.collectList().toFuture();
        Map<String, Object> added = data("mutation { addBook(input: { title: \"Orbits\", genre: SCIENCE, authorId: \"a2\", year: 2001 }) "
                + "{ title genre author { name } } }");
        assertEquals(Map.of("addBook", Map.of("title", "Orbits", "genre", "SCIENCE", "author", Map.of("name", "Carl"))), added);
        Map<String, Object> event = received.orTimeout(10, java.util.concurrent.TimeUnit.SECONDS).join().get(0).getData();
        assertEquals(Map.of("bookAdded", Map.of("title", "Orbits")), event);
    }

    @Test
    void aGeneratedInterfaceTypeIsServedByAHandWrittenClass() {
        assertEquals(Map.of("notes", List.of(Map.of("id", "n1", "text", "first"), Map.of("id", "n2", "text", "second"))),
                data("{ notes { id text } }"));
    }

    @Test
    void anInterfaceChainThatRepeatsAnInheritedPropertyIsServedByAHandWrittenClass() {
        assertEquals(Map.of("entries", List.of(Map.of("id", "e1", "title", "Dune", "pages", 412), Map.of("id", "e2", "title", "Emma", "pages", 474))),
                data("{ entries { id title pages } }"));
    }

    @Test
    void anOpenInterfaceThatExtendsTheSealedNodeServesItsHandWrittenObjectType() {
        assertEquals(Map.of("tags", List.of(
                        Map.of("__typename", "Tag", "id", "t1", "label", "first", "tagName", "first"),
                        Map.of("__typename", "Tag", "id", "t2", "label", "second", "tagName", "second"))),
                data("{ tags { __typename id label ... on Tag { tagName: label } } }"));
    }

    @Test
    void aGeneratedSealedInterfaceResolvesEveryMember() {
        assertEquals("Book", ((Map<?, ?>) data("{ node(id: \"b1\") { __typename } }").get("node")).get("__typename"));
        assertEquals("Author", ((Map<?, ?>) data("{ node(id: \"a1\") { __typename } }").get("node")).get("__typename"));
        assertEquals("Review", ((Map<?, ?>) data("{ node(id: \"r1\") { __typename } }").get("node")).get("__typename"));
    }

    @Test
    void aGeneratedSealedUnionResolvesEveryMember() {
        Map<String, Object> search = data("{ search(text: \"\") { __typename ... on Book { title } ... on Author { name } } }");
        List<?> hits = (List<?>) search.get("search");
        assertEquals(List.of("Author", "Book"), hits.stream().map(hit -> ((Map<?, ?>) hit).get("__typename")).distinct().sorted().toList());
    }

    @Test
    void aTypeThatBelongsToTwoUnionsResolvesInBoth() {
        Map<String, Object> search = data("{ search(text: \"Engines\") { __typename ... on Book { title } } }");
        assertEquals(List.of(Map.of("__typename", "Book", "title", "Engines")), search.get("search"));
        Map<String, Object> citations = data("{ citations { __typename ... on Book { title } ... on Review { stars } } }");
        List<?> found = (List<?>) citations.get("citations");
        assertEquals(List.of("Book", "Review"), found.stream().map(hit -> ((Map<?, ?>) hit).get("__typename")).distinct().sorted().toList());
    }

    @Test
    void aBooleanFieldWhoseNameStartsWithIsBindsUnderItsSchemaName() {
        assertEquals(Map.of("shelf", Map.of("id", "s1", "isOpen", true, "label", "Atlas")), data("{ shelf(id: \"s1\") { id isOpen label } }"));
    }

    @Test
    void anOpenInterfaceTypeWithATypeNameSuffixUsesItsSchemaName() {
        Class<?> generated = example.typenamesuffix.model.CaptionDto.class;
        assertEquals("Caption", generated.getAnnotation(GraphQLType.class).name());
        var candidate = new GraphQLBeanIntrospectionRegistry().getContractCandidates().stream()
            .filter(it -> it.className().equals(generated.getName()))
            .findFirst().orElseThrow();
        assertEquals("CaptionDto", candidate.simpleName());
        assertEquals("Caption", candidate.declaredName());
    }
}
