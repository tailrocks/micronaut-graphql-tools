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

import com.google.devtools.ksp.processing.KSBuiltIns;
import com.google.devtools.ksp.symbol.KSClassDeclaration;
import com.google.devtools.ksp.symbol.KSDeclaration;
import com.google.devtools.ksp.symbol.KSFunction;
import com.google.devtools.ksp.symbol.KSFunctionDeclaration;
import com.google.devtools.ksp.symbol.KSPropertyDeclaration;
import com.google.devtools.ksp.symbol.KSType;
import com.google.devtools.ksp.symbol.KSTypeReference;
import io.micronaut.graphql.tools.binding.internal.model.Nullability;
import io.micronaut.inject.ast.ClassElement;
import io.micronaut.inject.ast.MethodElement;
import io.micronaut.inject.ast.PropertyElement;
import io.micronaut.inject.visitor.VisitorContext;
import io.micronaut.kotlin.processing.visitor.KotlinClassNativeElement;
import io.micronaut.kotlin.processing.visitor.KotlinMethodNativeElement;
import io.micronaut.kotlin.processing.visitor.KotlinPropertyNativeElement;
import io.micronaut.kotlin.processing.visitor.KotlinVisitorContext;
import org.jspecify.annotations.Nullable;

import java.util.Iterator;

/** The optional KSP view of source types used only while checking one client result. */
final class KspResultTypes {

    private static final String KOTLIN_ELEMENTS = "io.micronaut.kotlin.processing.";

    private KspResultTypes() {
    }

    static @Nullable ResultTypeCursor methodReturnType(VisitorContext context, ClassElement client, MethodElement method) {
        if (!(context instanceof KotlinVisitorContext kotlinContext)
                || !method.getClass().getName().startsWith(KOTLIN_ELEMENTS)
                || !(method.getNativeType() instanceof KotlinMethodNativeElement nativeMethod)) {
            return null;
        }
        KSType clientType = classType(client);
        if (clientType == null) {
            return null;
        }
        KSFunction member = nativeMethod.getDeclaration().asMemberOf(clientType);
        return cursor(member.getReturnType(), kotlinContext.getResolver().getBuiltIns());
    }

    static @Nullable ResultTypeCursor classType(ClassElement element, @Nullable ResultTypeCursor active) {
        if (!(active instanceof Cursor cursor)) {
            return null;
        }
        KSType type = classType(element);
        return type == null ? null : cursor(type, cursor.builtIns);
    }

    private static @Nullable KSType classType(ClassElement element) {
        if (element.isPrimitive() || element.isArray() || !element.getClass().getName().startsWith(KOTLIN_ELEMENTS)) {
            return null;
        }
        if (!(element.getNativeType() instanceof KotlinClassNativeElement nativeClass)) {
            return null;
        }
        KSType type = nativeClass.getType();
        return type == null ? nativeClass.getDeclaration().asStarProjectedType() : type;
    }

    private static @Nullable ResultTypeCursor cursor(@Nullable KSType type, KSBuiltIns builtIns) {
        return type == null || type.isError() ? null : new Cursor(type, builtIns);
    }

    private static @Nullable KSType typeArgument(KSType type, int index) {
        if (type.isError() || index < 0 || index >= type.getArguments().size()) {
            return null;
        }
        KSTypeReference reference = type.getArguments().get(index).getType();
        return reference == null ? null : reference.resolve();
    }

    private static final class Cursor implements ResultTypeCursor {

        private final KSType type;
        private final KSBuiltIns builtIns;

        Cursor(KSType type, KSBuiltIns builtIns) {
            this.type = type;
            this.builtIns = builtIns;
        }

        @Override
        public Nullability nullability() {
            if (type.isError()) {
                return Nullability.UNKNOWN;
            }
            return switch (type.getNullability()) {
                case NULLABLE -> Nullability.NULLABLE;
                case NOT_NULL -> Nullability.NON_NULL;
                case PLATFORM -> Nullability.UNKNOWN;
            };
        }

        @Override
        public @Nullable ResultTypeCursor component() {
            return argument(0);
        }

        @Override
        public @Nullable ResultTypeCursor argument(int index) {
            return cursor(typeArgument(type, index), builtIns);
        }

        @Override
        public @Nullable ResultTypeCursor property(PropertyElement property) {
            if (type.isError()) {
                return null;
            }
            KSType owner = type.makeNotNullable();
            if (property.getClass().getName().startsWith(KOTLIN_ELEMENTS)
                    && property.getNativeType() instanceof KotlinPropertyNativeElement nativeProperty) {
                return cursor(nativeProperty.getDeclaration().asMemberOf(owner), builtIns);
            }
            if (!(type.getDeclaration() instanceof KSClassDeclaration declaration)) {
                return null;
            }
            Iterator<KSPropertyDeclaration> properties = declaration.getAllProperties().iterator();
            while (properties.hasNext()) {
                KSPropertyDeclaration candidate = properties.next();
                if (candidate.getSimpleName().asString().equals(property.getName())) {
                    return cursor(candidate.asMemberOf(owner), builtIns);
                }
            }
            return null;
        }

        @Override
        public @Nullable ResultTypeCursor iterableElement() {
            if (type.isError()) {
                return null;
            }
            if (!(builtIns.getIterableType().getDeclaration() instanceof KSClassDeclaration iterable)) {
                return null;
            }
            Iterator<KSDeclaration> declarations = iterable.getDeclarations().iterator();
            while (declarations.hasNext()) {
                KSDeclaration declaration = declarations.next();
                if (declaration instanceof KSFunctionDeclaration function
                        && function.getSimpleName().asString().equals("iterator")) {
                    KSFunction member = function.asMemberOf(type.makeNotNullable());
                    return cursor(typeArgument(member.getReturnType(), 0), builtIns);
                }
            }
            return null;
        }
    }
}
