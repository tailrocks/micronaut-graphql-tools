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
package example.beaninterfaces;

import example.generated.beaninterfaces.model.Country;
import example.generated.beaninterfaces.model.Region;
import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With {@code modelStyle} {@code RECORD} and {@code interfaceAccessors} {@code BEAN} the generator writes the interface of a selected
 * object type with {@code getId()} and {@code getActive()}, and the models as records. A hand-written class with getters implements the
 * interface, and the runtime reads its fields through the getters of the interface, not of the model style.
 */
class BeanInterfacesBindingTest {

    private static ApplicationContext context;
    private static GraphQL graphQL;

    @BeforeAll
    static void start() {
        context = ApplicationContext.run(Map.of(
                "bean-interfaces.probe", "true",
                "micronaut.graphql.tools.schema.locations", "classpath:graphql/schema.graphqls,classpath:bean-interfaces/schema.graphqls,classpath:bean-interfaces/query.graphqls",
                "micronaut.graphql.tools.manifest.enabled", "false",
                "micronaut.graphql.tools.allow.inert-directives", "asBeanInterface,open"));
        graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema.class)).build();
    }

    @AfterAll
    static void stop() {
        context.close();
    }

    @Test
    void aHandWrittenClassThatImplementsTheBeanInterfaceResolvesItsFieldsAndItsRecordModel() {
        ExecutionResult result = graphQL.execute("{ countries { id name alpha2 active nickname tags region { name } } }");

        assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
        Map<String, Object> data = result.getData();
        assertEquals(List.of(
                        country("1", "Spain", "ES", true, "Iberia", List.of("eu"), "Europe"),
                        country("2", "Peru", "PE", false, null, List.of(), "South America")),
                data.get("countries"));
    }

    @Test
    void theGeneratedInterfaceHasGettersAndItsModelIsARecord() throws NoSuchMethodException {
        assertTrue(Country.class.isInterface());
        assertEquals("getId", Country.class.getMethod("getId").getName());
        assertEquals("getActive", Country.class.getMethod("getActive").getName());
        assertTrue(Region.class.isRecord());
        assertEquals("name", Region.class.getMethod("name").getName());
    }

    private static Map<String, Object> country(String id, String name, String alpha2, boolean active, String nickname, List<String> tags,
                                                String region) {
        Map<String, Object> country = new HashMap<>();
        country.put("id", id);
        country.put("name", name);
        country.put("alpha2", alpha2);
        country.put("active", active);
        country.put("nickname", nickname);
        country.put("tags", tags);
        country.put("region", Map.of("name", region));
        return country;
    }

    /** The hand-written class: plain getters, the names the interface declares. */
    static final class CountryBean implements Country {
        private final String id;
        private final String name;
        private final String alpha2;
        private final boolean active;
        private final @Nullable String nickname;
        private final List<String> tags;
        private final Region region;

        CountryBean(String id, String name, String alpha2, boolean active, @Nullable String nickname, List<String> tags, Region region) {
            this.id = id;
            this.name = name;
            this.alpha2 = alpha2;
            this.active = active;
            this.nickname = nickname;
            this.tags = tags;
            this.region = region;
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public String getAlpha2() {
            return alpha2;
        }

        @Override
        public boolean getActive() {
            return active;
        }

        @Override
        public @Nullable String getNickname() {
            return nickname;
        }

        @Override
        public List<String> getTags() {
            return tags;
        }

        @Override
        public Region getRegion() {
            return region;
        }
    }

    @Singleton
    @Requires(property = "bean-interfaces.probe", value = "true")
    @GraphQLRootResolver
    static final class Queries {
        public List<Country> countries() {
            return List.of(
                    new CountryBean("1", "Spain", "ES", true, "Iberia", List.of("eu"), new Region("Europe")),
                    new CountryBean("2", "Peru", "PE", false, null, List.of(), new Region("South America")));
        }
    }
}
