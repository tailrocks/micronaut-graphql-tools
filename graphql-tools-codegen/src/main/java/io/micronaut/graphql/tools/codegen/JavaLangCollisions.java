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

import io.micronaut.graphql.tools.codegen.ir.Ir;
import io.micronaut.graphql.tools.codegen.ir.NameClass;
import io.micronaut.graphql.tools.codegen.ir.ScalarType;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;
import io.micronaut.sourcegen.javapoet.JavaFile;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Collects source files where an unqualified Java platform type is shadowed by a generated type. */
final class JavaLangCollisions {

    private static final Pattern IMPORT = Pattern.compile("^import\\s+java\\.lang\\.([A-Za-z_$][A-Za-z0-9_$]*)\\s*;$");

    private final Map<String, Set<String>> generatedTypesByPackage = new TreeMap<>();
    private final Set<Collision> collisions = new TreeSet<>(Comparator.comparing(Collision::generatedType)
            .thenComparing(Collision::platformType));

    JavaLangCollisions(Ir ir, Options options) {
        ir.enums().forEach(type -> addGenerated(type.names()));
        ir.inputs().forEach(type -> addGenerated(type.names()));
        ir.models().forEach(type -> addGenerated(type.names()));
        ir.abstractTypes().forEach(type -> addGenerated(type.names()));
        ir.contracts().forEach(type -> addGenerated(type.names()));
        ir.nameClasses().forEach(this::addGenerated);
        ir.operations().forEach(operation -> {
            addGenerated(operation.names());
            addGenerated(operation.variablesType());
        });
        if (options.mode() == Mode.CLIENT) {
            ir.scalars().stream().filter(ScalarType::hasCodec).forEach(scalar -> {
                addGenerated(scalar.names().packageName(), scalar.codecName());
            });
            if (options.generateInterface()) {
                addGenerated(options.packageName(), options.clientInterface());
            }
            if (options.generateClientClass()) {
                addGenerated(options.packageName(), options.effectiveClientClass());
            }
        }
    }

    void noteGenerated(String packageName, String topLevelType) {
        addGenerated(packageName, topLevelType);
    }

    void inspect(String packageName, String topLevelType, JavaFile file, String source) {
        Set<String> generatedTypes = generatedTypesByPackage.get(packageName);
        if (generatedTypes == null || generatedTypes.size() < 2) {
            return;
        }
        boolean referencesSibling = generatedTypes.stream()
                .filter(type -> !type.equals(topLevelType))
                .anyMatch(type -> containsIdentifier(source, type));
        if (!referencesSibling) {
            return;
        }
        String probe = file.toBuilder().skipJavaLangImports(false).build().toString();
        for (String importedType : importedJavaLangOwners(probe)) {
            if (generatedTypes.contains(importedType)) {
                collisions.add(new Collision(packageName + "." + importedType, "java.lang." + importedType));
            }
        }
    }

    List<Diagnostic> diagnostics() {
        List<Diagnostic> diagnostics = new ArrayList<>(collisions.size());
        for (Collision collision : collisions) {
            diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.NAME_COLLISION,
                    "The generated type '" + collision.generatedType() + "' shadows " + collision.platformType()
                            + " in generated source, so references to the platform type in that package resolve to the generated type.",
                    null, null));
        }
        return diagnostics;
    }

    private void addGenerated(Names names) {
        addGenerated(names.packageName(), names.simpleName().split("\\.")[0]);
    }

    private void addGenerated(NameClass type) {
        addGenerated(type.packageName(), type.simpleName().split("\\.")[0]);
    }

    private void addGenerated(String packageName, String simpleName) {
        generatedTypesByPackage.computeIfAbsent(packageName, ignored -> new TreeSet<>()).add(simpleName);
    }

    private static Set<String> importedJavaLangOwners(String source) {
        Set<String> imported = new TreeSet<>();
        boolean sawPackage = false;
        boolean sawImport = false;
        for (String line : source.split("\\n")) {
            if (line.startsWith("package ")) {
                sawPackage = true;
                continue;
            }
            if (line.isEmpty()) {
                if (sawImport) {
                    break;
                }
                continue;
            }
            Matcher matcher = IMPORT.matcher(line);
            if (matcher.matches()) {
                sawImport = true;
                imported.add(matcher.group(1));
                continue;
            }
            if (line.startsWith("import ")) {
                sawImport = true;
                continue;
            }
            if (sawPackage || sawImport) {
                break;
            }
        }
        return imported;
    }

    private static boolean containsIdentifier(String source, String identifier) {
        int offset = 0;
        while ((offset = source.indexOf(identifier, offset)) >= 0) {
            int end = offset + identifier.length();
            boolean startsIdentifier = offset == 0 || !Character.isJavaIdentifierPart(source.codePointBefore(offset));
            boolean endsIdentifier = end == source.length() || !Character.isJavaIdentifierPart(source.codePointAt(end));
            if (startsIdentifier && endsIdentifier) {
                return true;
            }
            offset = end;
        }
        return false;
    }

    private record Collision(String generatedType, String platformType) {
    }
}
