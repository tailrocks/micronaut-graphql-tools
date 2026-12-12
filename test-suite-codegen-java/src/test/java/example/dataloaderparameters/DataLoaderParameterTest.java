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
package example.dataloaderparameters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import example.dataloaderparameters.model.Volume;
import example.dataloaderparameters.model.Writer;
import example.dataloaderparameters.resolver.VolumeResolver;
import graphql.ExecutionResult;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import org.dataloader.BatchLoader;
import org.dataloader.DataLoader;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;

// A resolver class that implements the generated contract of Volume.writer, whose method takes the DataLoader of the writers (#1300): the
// library binds the parameter by its key and value types, and the list of 50 volumes costs one batch call.
class DataLoaderParameterTest {

    private static final int VOLUMES = 50;

    private static ApplicationContext context;
    private static GraphQLInvocation invocation;

    @BeforeAll
    static void start() {
        context = ApplicationContext.run(Map.of(
                "data-loader-parameter.probe", "true",
                "micronaut.graphql.tools.schema.locations",
                "classpath:graphql/schema.graphqls,classpath:generator/volumes.graphqls,classpath:query/volumes-query.graphqls",
                "micronaut.graphql.tools.strict", "false",
                "micronaut.graphql.tools.manifest.enabled", "false"));
        invocation = context.getBean(GraphQLInvocation.class);
    }

    @AfterAll
    static void stop() {
        context.close();
    }

    @Test
    void fiftyVolumesCostOneBatchCall() {
        WriterLoader loader = context.getBean(WriterLoader.class);
        loader.calls.set(0);
        ExecutionResult result = Mono.from(invocation.invoke(
                new GraphQLInvocationData("{ volumes { id writer { id name } } }", null, Map.of()), null, null)).block();
        assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
        Map<String, List<Map<String, Object>>> data = result.getData();
        assertEquals(VOLUMES, data.get("volumes").size());
        assertEquals(Map.of("id", 7, "name", "writer-7"), data.get("volumes").get(7).get("writer"));
        assertEquals(1, loader.calls.get());
        assertEquals(VOLUMES, loader.keys.size());
    }

    @Singleton
    @Requires(property = "data-loader-parameter.probe", value = "true")
    @GraphQLRootResolver
    static final class Probe {
        public List<Volume> volumes() {
            List<Volume> volumes = new ArrayList<>();
            for (int i = 0; i < VOLUMES; i++) {
                volumes.add(new Volume("v" + i, i));
            }
            return volumes;
        }
    }

    @Singleton
    @Requires(property = "data-loader-parameter.probe", value = "true")
    static final class VolumeWriters implements VolumeResolver {
        @Override
        public CompletionStage<Writer> writer(Volume source, DataLoader<Integer, Writer> writerLoader) {
            return writerLoader.load(source.writerId());
        }
    }

    @Singleton
    @Requires(property = "data-loader-parameter.probe", value = "true")
    static final class WriterLoader implements BatchLoader<Integer, Writer> {
        final AtomicInteger calls = new AtomicInteger();
        final List<Integer> keys = new ArrayList<>();

        @Override
        public CompletionStage<List<Writer>> load(List<Integer> ids) {
            calls.incrementAndGet();
            keys.addAll(ids);
            return CompletableFuture.completedFuture(ids.stream().map(id -> new Writer(id, "writer-" + id)).toList());
        }
    }
}
