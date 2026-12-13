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
package io.micronaut.graphql.tools.visitor;

import com.google.devtools.ksp.symbol.ClassKind;
import com.google.devtools.ksp.symbol.Origin;
import io.micronaut.inject.ast.ClassElement;
import io.micronaut.inject.ast.EnumConstantElement;
import io.micronaut.kotlin.processing.visitor.KotlinClassNativeElement;
import io.micronaut.kotlin.processing.visitor.KotlinEnumConstantNativeElement;

/**
 * What the native KSP symbol says that Micronaut's element does not: the kind of an enum entry, which Micronaut's KSP enum element
 * mixes with nested declarations, and the language of a class, because KSP wraps a Java class in the same element as a Kotlin one.
 */
final class KspElements {

    private KspElements() {
    }

    static boolean isEnumEntry(EnumConstantElement element) {
        return !(element.getNativeType() instanceof KotlinEnumConstantNativeElement nativeConstant)
                || nativeConstant.getDeclaration().getClassKind() == ClassKind.ENUM_ENTRY;
    }

    /**
     * Whether the KSP element wraps a class that was written in Java: a Java source of a mixed module, or a Java class file.
     *
     * @param element the class element
     * @return whether the class was written in Java
     */
    static boolean isJavaDeclaration(ClassElement element) {
        if (!(element.getNativeType() instanceof KotlinClassNativeElement nativeClass)) {
            return false;
        }
        Origin origin = nativeClass.getDeclaration().getOrigin();
        return origin == Origin.JAVA || origin == Origin.JAVA_LIB;
    }
}
