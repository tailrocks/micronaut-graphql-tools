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
package io.micronaut.graphql.tools.codegen;

import io.micronaut.graphql.tools.codegen.ir.ScalarType;
import io.micronaut.sourcegen.javapoet.ClassName;
import io.micronaut.sourcegen.javapoet.CodeBlock;
import io.micronaut.sourcegen.javapoet.MethodSpec;
import io.micronaut.sourcegen.javapoet.ParameterizedTypeName;
import io.micronaut.sourcegen.javapoet.TypeSpec;

import javax.lang.model.element.Modifier;
import java.io.IOException;
import java.util.Map;

/**
 * The codec class of a custom scalar that has a wire form in client mode: a singleton that extends {@code ScalarCodec} of the client
 * module, and reads and writes the scalar as its wire form says. The conversions are the ones that {@link ScalarWireForm#supportedBy}
 * promises, so a combination that is not here cannot reach this class.
 */
final class ScalarCodecs {

    private static final ClassName SCALAR_CODEC = ClassName.get("io.micronaut.graphql.tools.client", "ScalarCodec");
    private static final ClassName ENCODER = ClassName.get("io.micronaut.serde", "Encoder");
    private static final ClassName DECODER = ClassName.get("io.micronaut.serde", "Decoder");
    private static final ClassName SERDE_EXCEPTION = ClassName.get("io.micronaut.serde.exceptions", "SerdeException");
    private static final ClassName SINGLETON = ClassName.get("jakarta.inject", "Singleton");
    private static final ClassName FORMATTER = ClassName.get("java.time.format", "DateTimeFormatter");
    private static final ClassName TEMPORAL = ClassName.get("java.time.temporal", "TemporalAccessor");
    private static final ClassName OFFSET_DATE_TIME = ClassName.get("java.time", "OffsetDateTime");
    private static final ClassName ZONED_DATE_TIME = ClassName.get("java.time", "ZonedDateTime");
    private static final ClassName LOCAL_DATE_TIME = ClassName.get("java.time", "LocalDateTime");
    private static final ClassName ZONE_OFFSET = ClassName.get("java.time", "ZoneOffset");
    private static final ClassName LOCAL_DATE = ClassName.get("java.time", "LocalDate");
    private static final ClassName DATE = ClassName.get("java.util", "Date");
    private static final ClassName DATE_TIME_PARSE_EXCEPTION = ClassName.get("java.time.format", "DateTimeParseException");
    private static final String SAFE = "9007199254740991L";
    private static final int MAX_BIG_NUMBER_DIGITS = 512;

    private static final Map<String, String> ISO_FORMATTERS = Map.of(
            "java.time.OffsetDateTime", "ISO_OFFSET_DATE_TIME",
            "java.time.ZonedDateTime", "ISO_ZONED_DATE_TIME",
            "java.time.LocalDateTime", "ISO_LOCAL_DATE_TIME",
            "java.time.LocalDate", "ISO_LOCAL_DATE",
            "java.time.LocalTime", "ISO_LOCAL_TIME",
            "java.time.OffsetTime", "ISO_OFFSET_TIME");

    private ScalarCodecs() {
    }

    // the bean of a scalarCodecs class: a subclass of it, so that the class needs no annotation of its own and Micronaut Serialization finds
    // a bean without reflection
    static TypeSpec.Builder userCodec(ScalarType scalar, Options options) {
        TypeSpec.Builder spec = TypeSpec.classBuilder(scalar.codecName()).addModifiers(Modifier.PUBLIC, Modifier.FINAL);
        spec.addJavadoc("Reads and writes the scalar {@code $L} with the class {@code $L} of the option {@code scalarCodecs}.\n",
                scalar.names().sdlName(), scalar.codec());
        JavaEmitter.generated(spec, options);
        spec.addAnnotation(SINGLETON);
        spec.superclass(JavaTypes.className(scalar.codec()));
        return spec;
    }

    static TypeSpec.Builder codec(ScalarType scalar, Options options) {
        if (scalar.codec() != null) {
            return userCodec(scalar, options);
        }
        ClassName type = JavaTypes.className(scalar.className());
        ScalarWireForm form = scalar.wire();
        TypeSpec.Builder spec = TypeSpec.classBuilder(scalar.codecName()).addModifiers(Modifier.PUBLIC, Modifier.FINAL);
        spec.addJavadoc("Reads and writes the scalar {@code $L} as $L: the class {@code $L} in the form {@code $L}.\n",
                scalar.names().sdlName(), describe(form), scalar.className(), form);
        JavaEmitter.generated(spec, options);
        spec.addAnnotation(SINGLETON);
        spec.superclass(ParameterizedTypeName.get(SCALAR_CODEC, type));
        spec.addMethod(MethodSpec.constructorBuilder().addModifiers(Modifier.PUBLIC).addStatement("super($T.class)", type).build());
        spec.addMethod(MethodSpec.methodBuilder("write").addAnnotation(Override.class).addModifiers(Modifier.PROTECTED)
                .addException(IOException.class)
                .addParameter(ENCODER, "encoder").addParameter(type, "value")
                .addCode(write(scalar.className(), form))
                .build());
        spec.addMethod(MethodSpec.methodBuilder("read").addAnnotation(Override.class).addModifiers(Modifier.PROTECTED)
                .addException(IOException.class)
                .returns(type).addParameter(DECODER, "decoder")
                .addCode(read(scalar.className(), form))
                .build());
        if (form == ScalarWireForm.UTC_INSTANT) {
            spec.addMethod(utcWallClock());
        }
        if (isBigNumber(scalar.className())) {
            spec.addMethod(bigNumberDigitCheck());
        }
        if (isBigDecimal(scalar.className())) {
            spec.addMethod(bigDecimalPlainDigitCheck());
        }
        return spec;
    }

    static boolean needsExplicitJavaLangImports(ScalarType scalar) {
        return scalar.codec() == null && isBigNumber(scalar.className());
    }

    private static boolean isBigNumber(String className) {
        return className.equals("java.math.BigDecimal") || className.equals("java.math.BigInteger");
    }

    private static boolean isBigDecimal(String className) {
        return className.equals("java.math.BigDecimal");
    }

    // the read of the UTC_INSTANT form: an instant or an offset date-time (converted to UTC), a local date-time, or a date at the start of the day
    private static MethodSpec utcWallClock() {
        return MethodSpec.methodBuilder("utcWallClock")
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(LOCAL_DATE_TIME)
                .addParameter(String.class, "text")
                .beginControlFlow("for ($T formatter : new $T[] {$T.ISO_INSTANT.withZone($T.UTC), $T.ISO_LOCAL_DATE_TIME})", FORMATTER, FORMATTER,
                        FORMATTER, ZONE_OFFSET, FORMATTER)
                .beginControlFlow("try")
                .addStatement("return $T.parse(text, formatter)", LOCAL_DATE_TIME)
                .nextControlFlow("catch ($T ignored)", DATE_TIME_PARSE_EXCEPTION)
                .addComment("the next shape")
                .endControlFlow()
                .endControlFlow()
                .addStatement("return $T.parse(text).atStartOfDay()", LOCAL_DATE)
                .build();
    }

    private static MethodSpec bigNumberDigitCheck() {
        return MethodSpec.methodBuilder("checkDigitLimit")
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(String.class)
                .addParameter(String.class, "value")
                .beginControlFlow("if (value.length() <= $L)", MAX_BIG_NUMBER_DIGITS)
                .addStatement("return value")
                .endControlFlow()
                .addStatement("int digits = 0")
                .beginControlFlow("for (int i = 0; i < value.length(); i++)")
                .beginControlFlow("if ($T.digit(value.charAt(i), 10) >= 0)", Character.class)
                .beginControlFlow("if (++digits > $L)", MAX_BIG_NUMBER_DIGITS)
                .addStatement("throw new $T($S)", IllegalArgumentException.class,
                        "A numeric scalar value may contain at most " + MAX_BIG_NUMBER_DIGITS + " decimal digits")
                .endControlFlow()
                .endControlFlow()
                .endControlFlow()
                .addStatement("return value")
                .build();
    }

    private static MethodSpec bigDecimalPlainDigitCheck() {
        ClassName bigDecimal = ClassName.get("java.math", "BigDecimal");
        return MethodSpec.methodBuilder("checkPlainDigitLimit")
                .addModifiers(Modifier.PRIVATE, Modifier.STATIC)
                .returns(bigDecimal)
                .addParameter(bigDecimal, "value")
                .addException(SERDE_EXCEPTION)
                .addStatement("long scale = value.scale()")
                .addStatement("long digits = value.precision()")
                .beginControlFlow("if (scale < 0L && value.signum() != 0)")
                .addStatement("digits -= scale")
                .endControlFlow()
                .beginControlFlow("if (scale >= $L || digits > $L)", MAX_BIG_NUMBER_DIGITS + "L", MAX_BIG_NUMBER_DIGITS + "L")
                .addStatement("throw new $T($S)", SERDE_EXCEPTION,
                        "The plain representation of java.math.BigDecimal may contain at most " + MAX_BIG_NUMBER_DIGITS + " decimal digits")
                .endControlFlow()
                .addStatement("return value")
                .build();
    }

    private static String describe(ScalarWireForm form) {
        return switch (form) {
            case STRING -> "a JSON string";
            case NUMBER -> "a JSON number";
            case NUMBER_OR_STRING -> "a JSON number, or a JSON string when a JavaScript number cannot hold the value";
            case EPOCH_MILLIS -> "a JSON number of milliseconds";
            case EPOCH_SECONDS -> "a JSON number of seconds";
            case UTC_INSTANT -> "a JSON string with an ISO-8601 instant in UTC";
        };
    }

    private static CodeBlock write(String className, ScalarWireForm form) {
        CodeBlock.Builder code = CodeBlock.builder();
        switch (form) {
            case STRING -> {
                String formatter = ISO_FORMATTERS.get(className);
                if (formatter != null) {
                    code.addStatement("encoder.encodeString($T.$L.format(value))", FORMATTER, formatter);
                } else if (className.equals("java.math.BigDecimal")) {
                    code.addStatement("encoder.encodeString(checkPlainDigitLimit(value).toPlainString())");
                } else {
                    code.addStatement("encoder.encodeString(value.toString())");
                }
            }
            case NUMBER -> {
                switch (className) {
                    case "java.math.BigDecimal" -> code.addStatement("encoder.encodeBigDecimal(value)");
                    case "java.math.BigInteger" -> code.addStatement("encoder.encodeBigInteger(value)");
                    case "java.time.Year" -> code.addStatement("encoder.encodeLong(value.getValue())");
                    default -> code.addStatement("encoder.encodeLong(value)");
                }
            }
            case NUMBER_OR_STRING -> {
                if (className.equals("java.lang.Long")) {
                    code.beginControlFlow("if (value >= -$L && value <= $L)", SAFE, SAFE).addStatement("encoder.encodeLong(value)");
                } else {
                    code.beginControlFlow("if (value.bitLength() <= 53)").addStatement("encoder.encodeBigInteger(value)");
                }
                code.nextControlFlow("else").addStatement("encoder.encodeString(value.toString())").endControlFlow();
            }
            case EPOCH_MILLIS -> code.addStatement(className.equals("java.time.Instant")
                    ? "encoder.encodeLong(value.toEpochMilli())" : "encoder.encodeLong(value.toMillis())");
            case EPOCH_SECONDS -> code.addStatement(className.equals("java.time.Instant")
                    ? "encoder.encodeLong(value.getEpochSecond())" : "encoder.encodeLong(value.getSeconds())");
            case UTC_INSTANT -> {
                if (className.equals("java.util.Date")) {
                    code.addStatement("encoder.encodeString($T.ISO_INSTANT.format(value.toInstant()))", FORMATTER);
                } else {
                    code.addStatement("encoder.encodeString($T.ISO_INSTANT.format(value.atOffset($T.UTC)))", FORMATTER, ZONE_OFFSET);
                }
            }
            default -> throw new IllegalArgumentException(form.name());
        }
        return code.build();
    }

    // the date-time wire forms read an ISO local date-time (as UTC), an offset date-time and an instant, and normalise to the mapped class
    private static void lenient(CodeBlock.Builder code, ClassName parsedType, String variable, CodeBlock fromParsed, CodeBlock fromLocal) {
        code.addStatement("$T parsed = $T.ISO_DATE_TIME.parseBest(decoder.decodeString(), $T::from, $T::from)", TEMPORAL, FORMATTER, parsedType,
                LOCAL_DATE_TIME);
        code.addStatement("return parsed instanceof $T $L ? $L : $L", parsedType, variable, fromParsed, fromLocal);
    }

    private static CodeBlock read(String className, ScalarWireForm form) {
        CodeBlock.Builder code = CodeBlock.builder();
        ClassName type = JavaTypes.className(className);
        switch (form) {
            case STRING, NUMBER, NUMBER_OR_STRING -> {
                switch (className) {
                    case "java.lang.Long" -> code.addStatement("return $T.valueOf(decoder.decodeString())", type);
                    case "java.math.BigDecimal" -> code.addStatement("return checkPlainDigitLimit(new $T(checkDigitLimit(decoder.decodeString())))", type);
                    case "java.math.BigInteger" -> code.addStatement("return new $T(checkDigitLimit(decoder.decodeString()))", type);
                    case "java.time.Year" -> {
                        if (form == ScalarWireForm.NUMBER) {
                            code.addStatement("return $T.of($T.parseInt(decoder.decodeString()))", type, Integer.class);
                        } else {
                            code.addStatement("return $T.parse(decoder.decodeString())", type);
                        }
                    }
                    case "java.time.OffsetDateTime" -> lenient(code, OFFSET_DATE_TIME, "offset", CodeBlock.of("offset"),
                            CodeBlock.of("(($T) parsed).atOffset($T.UTC)", LOCAL_DATE_TIME, ZONE_OFFSET));
                    case "java.time.ZonedDateTime" -> lenient(code, ZONED_DATE_TIME, "zoned", CodeBlock.of("zoned"),
                            CodeBlock.of("(($T) parsed).atZone($T.UTC)", LOCAL_DATE_TIME, ZONE_OFFSET));
                    case "java.time.Instant" -> {
                        if (form == ScalarWireForm.STRING) {
                            lenient(code, OFFSET_DATE_TIME, "offset", CodeBlock.of("offset.toInstant()"),
                                    CodeBlock.of("(($T) parsed).toInstant($T.UTC)", LOCAL_DATE_TIME, ZONE_OFFSET));
                        } else {
                            code.addStatement("return $T.parse(decoder.decodeString())", type);
                        }
                    }
                    case "java.time.LocalDateTime" -> lenient(code, OFFSET_DATE_TIME, "offset",
                            CodeBlock.of("offset.withOffsetSameInstant($T.UTC).toLocalDateTime()", ZONE_OFFSET),
                            CodeBlock.of("($T) parsed", LOCAL_DATE_TIME));
                    default -> code.addStatement("return $T.parse(decoder.decodeString())", type);
                }
            }
            case UTC_INSTANT -> {
                if (className.equals("java.util.Date")) {
                    code.addStatement("return $T.from(utcWallClock(decoder.decodeString()).toInstant($T.UTC))", DATE, ZONE_OFFSET);
                } else {
                    code.addStatement("return utcWallClock(decoder.decodeString())");
                }
            }
            case EPOCH_MILLIS -> code.addStatement(className.equals("java.time.Instant")
                    ? "return $T.ofEpochMilli($T.parseLong(decoder.decodeString()))"
                    : "return $T.ofMillis($T.parseLong(decoder.decodeString()))", type, Long.class);
            case EPOCH_SECONDS -> code.addStatement(className.equals("java.time.Instant")
                    ? "return $T.ofEpochSecond($T.parseLong(decoder.decodeString()))"
                    : "return $T.ofSeconds($T.parseLong(decoder.decodeString()))", type, Long.class);
            default -> throw new IllegalArgumentException(form.name());
        }
        return code.build();
    }
}
