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
package example.tck;

import graphql.language.StringValue;
import graphql.scalars.ExtendedScalars;
import graphql.schema.Coercing;
import graphql.schema.GraphQLScalarType;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Introspected;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.annotation.ReflectiveAccess;
import io.micronaut.graphql.tools.annotation.GraphQLInput;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.annotation.GraphQLType;
import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping;
import io.micronaut.graphql.tools.tck.Tck;
import jakarta.inject.Singleton;

import java.net.URL;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Fixtures for the shared scalar mapping scenario. */
public final class ScalarMappingsScenario {

    private ScalarMappingsScenario() {
    }

    @Factory
    @Requires(property = Tck.SCENARIO_PROPERTY, value = "scalar-mappings")
    public static class MappedScalars {

        @Bean
        @Singleton
        GraphQLScalarMapping date() {
            return GraphQLScalarMapping.of(temporal("MappedDate", LocalDate::parse, LocalDate::toString), LocalDate.class);
        }

        @Bean
        @Singleton
        GraphQLScalarMapping dateTime() {
            return GraphQLScalarMapping.of(temporal("MappedDateTime", ScalarMappingsScenario::parseDateTime,
                    value -> value + "Z"), LocalDateTime.class);
        }

        @Bean
        @Singleton
        GraphQLScalarMapping month() {
            return GraphQLScalarMapping.of(temporal("MappedMonth", YearMonth::parse, YearMonth::toString), YearMonth.class);
        }

        @Bean
        @Singleton
        GraphQLScalarMapping json() {
            GraphQLScalarType type = GraphQLScalarType.newScalar(ExtendedScalars.Json).name("MappedJSON").build();
            return GraphQLScalarMapping.builder(type).outputClasses(Object.class).inputClasses(Object.class, Map.class).build();
        }

        @Bean
        @Singleton
        GraphQLScalarMapping attributes() {
            GraphQLScalarType type = GraphQLScalarType.newScalar(ExtendedScalars.Json).name("MappedAttributes").build();
            return GraphQLScalarMapping.builder(type).outputClasses(Map.class).build();
        }

        @Bean
        @Singleton
        GraphQLScalarMapping count() {
            GraphQLScalarType type = GraphQLScalarType.newScalar(ExtendedScalars.GraphQLLong).name("Count").build();
            return GraphQLScalarMapping.of(type, Long.class);
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = Tck.SCENARIO_PROPERTY, value = "scalar-mappings")
    public static class Queries {

        public ScalarEvent event() {
            return new ScalarEvent(LocalDate.of(2026, 12, 24), OffsetDateTime.parse("2026-12-24T10:15:30+01:00"),
                    Map.of("kind", "x", "tags", List.of("a")));
        }

        public LocalDate echoDate(LocalDate date) {
            return date;
        }

        public List<LocalDate> echoDates(List<LocalDate> dates) {
            return dates;
        }

        public LocalDateTime echoDateTime(LocalDateTime value) {
            return value;
        }

        public OffsetDateTime echoOffset(OffsetDateTime value) {
            return value;
        }

        public Instant scalarEchoInstant(Instant value) {
            return value;
        }

        public YearMonth echoMonth(@Nullable YearMonth value) {
            return value;
        }

        public Duration echoDuration(Duration value) {
            return value;
        }

        public Object scalarEchoJson(@Nullable Object data) {
            return data;
        }

        public UUID echoUuid(UUID id) {
            return id;
        }

        public URL echoUrl(URL url) {
            return url;
        }

        public Integer echoCount(Integer count) {
            return count;
        }

        public Double echoPrice(Double price) {
            return price;
        }

        public String describe(ScalarRange range) {
            return "from=" + range.from() + " until=" + range.until() + " month=" + range.month()
                    + " meta.w=" + range.meta().get("w");
        }

        public MappedEvent mappedEvent() {
            LocalDate date = LocalDate.of(2026, 12, 24);
            return new MappedEvent(date, LocalDateTime.of(2026, 12, 24, 10, 15, 30), YearMonth.of(2026, 12),
                    Map.of("ph", 5.5, "tags", List.of("a", "b")), "{\"ph\":5.5}",
                    List.of(date, LocalDate.of(2027, 1, 1)));
        }

        public LocalDate echoMappedDate(LocalDate date) {
            return date;
        }

        public String echoMappedDates(List<LocalDate> dates) {
            return dates.stream().map(value -> "LocalDate:" + value).collect(Collectors.joining(" "));
        }

        public LocalDateTime echoMappedDateTime(LocalDateTime value) {
            return value;
        }

        public YearMonth echoMappedMonth(@Nullable YearMonth value) {
            return value;
        }

        public Map<String, Object> echoMappedJson(Map<String, Object> data) {
            return data;
        }

        public Object echoAnyMappedJson(@Nullable Object data) {
            return data;
        }

        public String describeMapped(MappedPeriod period) {
            Map<?, ?> meta = (Map<?, ?>) period.meta();
            return "from=" + period.from() + " (" + period.from().getClass().getSimpleName() + ") until=" + period.until()
                    + " (" + period.until().getClass().getSimpleName() + ") month=" + period.month() + " ("
                    + period.month().getClass().getSimpleName() + ") meta=[source:" + meta.get("source")
                    + ", weight:" + meta.get("weight") + "] days=" + period.days()
                    + " (" + period.days().get(0).getClass().getSimpleName() + ")";
        }

        public LinkedHashMap<String, Object> attributes() {
            return new LinkedHashMap<>(Map.of("size", "XL"));
        }

        public String repeat(long times) {
            return "x".repeat(Math.toIntExact(times));
        }

        public ScalarReading reading() {
            ScalarReading previous = new ScalarReading("ph", 4.0, List.of(), Map.of(), null);
            return new ScalarReading("ph", 5.5, List.of("a", "b"), Map.of("max", 9), previous);
        }

        public List<Object> readings() {
            return List.of(reading(), "text", 7, List.of(1, 2));
        }

        public FloatMeasurement measurement() {
            return new FloatMeasurement(4.5d, 0.25d);
        }

        public double primitiveDouble() {
            return Double.MAX_VALUE;
        }

        public Double boxedDouble() {
            return -1.5d;
        }

        public CompletionStage<Double> asyncDouble() {
            return CompletableFuture.completedFuture(2.5d);
        }

        public List<Double> doubles() {
            return List.of(1.0d, 2.0d);
        }

        public double scale(double factor, @Nullable Double offset) {
            return factor + offset;
        }

        public double width(FloatRange range) {
            return range.max() - range.min();
        }
    }

    private static LocalDateTime parseDateTime(String value) {
        return LocalDateTime.parse(value.endsWith("Z") ? value.substring(0, value.length() - 1) : value);
    }

    private static <T> GraphQLScalarType temporal(String name, Function<String, T> parse, Function<T, String> format) {
        return GraphQLScalarType.newScalar().name(name).coercing(new Coercing<Object, String>() {
            @Override
            @SuppressWarnings("unchecked")
            public String serialize(Object value) {
                return format.apply((T) value);
            }

            @Override
            public Object parseValue(Object value) {
                return parse.apply(String.valueOf(value));
            }

            @Override
            public Object parseLiteral(Object value) {
                return parse.apply(((StringValue) value).getValue());
            }
        }).build();
    }

    @GraphQLType
    public record ScalarEvent(LocalDate day, OffsetDateTime at, Map<String, Object> payload) {
    }

    @GraphQLInput
    public record ScalarRange(LocalDate from, LocalDateTime until, YearMonth month, Map<String, Object> meta) {
    }

    @GraphQLType
    public record MappedEvent(LocalDate date, LocalDateTime createdAt, YearMonth month, Map<String, Object> data, String rawData,
                              List<LocalDate> dates) {
    }

    @GraphQLInput
    public record MappedPeriod(LocalDate from, LocalDateTime until, YearMonth month, Object meta,
                               List<LocalDate> days) {
    }

    @GraphQLType
    public record FloatMeasurement(double value, Double average) {
    }

    @GraphQLInput
    public record FloatRange(double min, Double max) {
    }

    // The JSON scalar writes this record with the JSON mapper of the application. The Jackson 3 mapper of Micronaut 5 reads the record
    // components by reflection (Micronaut 4 read them from the introspection), so a native image needs the record registered for reflection.
    @Introspected
    @ReflectiveAccess
    public record ScalarReading(String sensor, double value, List<String> tags, Map<String, Integer> limits,
                                ScalarReading previous) {
    }
}
