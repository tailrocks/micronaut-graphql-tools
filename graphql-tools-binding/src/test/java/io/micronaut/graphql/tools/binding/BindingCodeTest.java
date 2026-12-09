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
package io.micronaut.graphql.tools.binding;

import io.micronaut.graphql.tools.binding.internal.finding.Finding;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BindingCodeTest {

    private static final List<String> CHECKS = List.of(
            "unbound-resolver-method",
            "root-method-several-operations",
            "unbound-enum-constant",
            "unmapped-input-property",
            "nullable-primitive",
            "unreachable-type",
            "unreachable-value-type",
            "unused-dictionary-entry",
            "interface-read-through-implementation",
            "unwired-directive");

    // The five compile-time checks of the parity set, the per-class failures, and the codes that exist only at compile time
    private static final List<String> COMPILE_TIME = List.of(
            "unbound-resolver-method",
            "root-method-several-operations",
            "unbound-enum-constant",
            "unmapped-input-property",
            "nullable-primitive",
            "unknown-schema-coordinate",
            "coordinate-on-non-resolver",
            "argument-mismatch",
            "invalid-source-parameter",
            "unsupported-return-type",
            "unsupported-input-type",
            "input-field-not-settable",
            "kotlin-nullability-mismatch",
            "kotlin-nullability-loose",
            "incorrect-member-mapping",
            "ambiguous-type-class",
            "class-not-introspected",
            "schema-definition-not-provided",
            "schema-invalid",
            "processor-option-unknown",
            "processor-option-invalid",
            "processor-option-removed",
            "processor-schema-not-configured",
            "processor-schema-not-found",
            "processor-internal-error",
            "client-schema-missing",
            "client-schema-invalid",
            "client-operation-not-found",
            "client-operation-ambiguous",
            "client-document-invalid",
            "client-document-too-large",
            "client-get-mutation",
            "client-retry-mutation",
            "client-variable-missing",
            "client-variable-type",
            "client-parameter-unbound",
            "client-scalar-conflict",
            "client-result-shape");

    private static final Pattern KEBAB_CASE = Pattern.compile("[a-z]+(-[a-z]+)*");

    @Test
    void noTwoCodesShareATokenAndEveryTokenIsLowerCaseKebabCase() {
        assertEquals(BindingCode.values().length,
                Arrays.stream(BindingCode.values()).map(BindingCode::getCode).distinct().count());
        for (BindingCode code : BindingCode.values()) {
            assertTrue(KEBAB_CASE.matcher(code.getCode()).matches(), code.getCode());
        }
    }

    @Test
    void theTenChecksAreTheChecksOfTheRegistryAndNothingElseIsACheck() {
        assertEquals(sorted(CHECKS), sorted(Arrays.stream(BindingCode.values())
                .filter(BindingCode::isCheck)
                .map(BindingCode::getCode)
                .toList()));
    }

    @Test
    void theCompileTimeSetIsExactlyTheParitySetPlusThePerClassFailuresAndTheCompileOnlyCodes() {
        assertEquals(sorted(COMPILE_TIME), sorted(Arrays.stream(BindingCode.values())
                .filter(BindingCode::isCompileTime)
                .map(BindingCode::getCode)
                .toList()));
    }

    @Test
    void theWholeProgramChecksRunAtStartupOnly() {
        for (String code : List.of("unreachable-type", "unreachable-value-type", "unused-dictionary-entry",
                "interface-read-through-implementation", "unwired-directive", "precedence-ambiguity")) {
            assertFalse(BindingCode.fromCode(code).isCompileTime(), code);
        }
    }

    @Test
    void everyCodeHasASummarySentenceForTheErrorReference() {
        for (BindingCode code : BindingCode.values()) {
            assertTrue(code.getSummary().endsWith("."), code.getCode());
            assertTrue(code.getSummary().length() > 10, code.getCode());
        }
    }

    @Test
    void aCodeIsFoundByItsTokenAndAnUnknownTokenIsNot() {
        for (BindingCode code : BindingCode.values()) {
            assertSame(code, BindingCode.fromCode(code.getCode()));
        }
        assertNull(BindingCode.fromCode("strict-mode"));
    }

    @Test
    void tagPutsTheCodeInSquareBracketsInFrontOfTheText() {
        assertEquals("[unbound-enum-constant] The constant has no value.",
                BindingCode.UNBOUND_ENUM_CONSTANT.tag("The constant has no value."));
    }

    @Test
    void aFindingMustCarryACodeOfTheRegistry() {
        assertThrows(IllegalArgumentException.class, () -> Finding.of("unbound-method", null, "text"));
    }

    private static List<String> sorted(List<String> values) {
        return values.stream().sorted().toList();
    }
}
