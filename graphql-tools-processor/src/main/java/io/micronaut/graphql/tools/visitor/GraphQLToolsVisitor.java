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

import io.micronaut.core.annotation.AnnotationClassValue;
import io.micronaut.core.annotation.AnnotationValue;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.binding.BindingCode;
import io.micronaut.graphql.tools.binding.internal.finding.Finding;
import io.micronaut.graphql.tools.binding.internal.finding.FindingRenderer;
import io.micronaut.graphql.tools.binding.internal.finding.Severity;
import io.micronaut.graphql.tools.binding.internal.model.AnnotationNames;
import io.micronaut.graphql.tools.binding.internal.membership.MemberClassRules;
import io.micronaut.graphql.tools.binding.internal.rules.InputBindingFindings;
import io.micronaut.graphql.tools.binding.internal.rules.ResolverClassFindings;
import io.micronaut.graphql.tools.binding.internal.rules.ResolverClassRules;
import io.micronaut.graphql.tools.binding.internal.rules.TypeClassDerivation;
import io.micronaut.graphql.tools.binding.internal.schema.SchemaModel;
import io.micronaut.inject.ast.ClassElement;
import io.micronaut.inject.ast.Element;
import io.micronaut.inject.ast.ElementQuery;
import io.micronaut.inject.ast.MethodElement;
import io.micronaut.inject.visitor.TypeElementQuery;
import io.micronaut.inject.visitor.TypeElementVisitor;
import io.micronaut.inject.visitor.VisitorContext;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * The compile-time checks of the binding rules, as a visitor that runs under javac, KSP, kapt and the Groovy compiler. It is
 * isolating: the verdict for a class depends on the class, on the types it reaches and on the schema files, which a build
 * declares as an input of the compile task. It checks the concrete resolver classes, and an introduction advice interface
 * that is a resolver, with the per-class rules of {@code graphql-tools-binding}; a rule that needs the whole program (a field
 * without a method, an ambiguity, reachability, the dictionary, directives) stays at startup, because a visitor sees one class
 * at a time and cannot know the bean set or the code that completes the schema.
 *
 * <p>The state lives in one {@link Compilation} per {@link #start}: the visitor is instantiated more than once under javac
 * and the Kotlin and Gradle daemons keep classes loaded, so nothing is static and nothing is shared. The visitor does not
 * look up a class by name, does not ask for the project directory, reads the class output only to compare it with
 * {@code module.dir} (see {@link ModuleOwnership}), and writes no file.</p>
 */
public final class GraphQLToolsVisitor implements TypeElementVisitor<Object, Object> {

    private static final String TAG = "[graphql-tools] ";

    // The finding that a check of one class cannot prove: another class can make a class introspected with
    // @Introspected(classes) or (packages), and so can a dependency, and an isolating visitor sees neither. An error here
    // would be a compile error where the startup passes, so it is a warning, and the startup decides.
    private static final String UNPROVEN = BindingCode.CLASS_NOT_INTROSPECTED.getCode();

    private static final String INTROSPECTED = "io.micronaut.core.annotation.Introspected";

    // the members of @Introspected that introspectModels merges with those of @GraphQLModels; it carries the others over as declared
    private static final Set<String> MERGED_MEMBERS = Set.of("classes", "includedAnnotations", "packages");

    private static final String EXECUTE_ON = "io.micronaut.scheduling.annotation.ExecuteOn";

    // the loader interfaces and the erased parameter types of their batch method, which is called load
    private static final Map<String, String> BATCH_FUNCTIONS = Map.of(
            "org.dataloader.BatchLoader", "java.util.List",
            "org.dataloader.BatchLoaderWithContext", "java.util.List,org.dataloader.BatchLoaderEnvironment",
            "org.dataloader.MappedBatchLoader", "java.util.Set",
            "org.dataloader.MappedBatchLoaderWithContext", "java.util.Set,org.dataloader.BatchLoaderEnvironment");

    private static final String FACTORY = "io.micronaut.context.annotation.Factory";

    @Nullable
    private Compilation compilation;

    // Micronaut runs the visitors from the highest order to the lowest: this one runs after Micronaut Validation's visitor (-90),
    // which rewrites @Introspected, and before the one that generates the introspections (-100)
    @Override
    public int getOrder() {
        return -95;
    }

    @Override
    public @NonNull Set<String> getSupportedAnnotationNames() {
        return Set.of(AnnotationNames.ROOT_RESOLVER, AnnotationNames.TYPE_RESOLVER, AnnotationNames.SCHEMA_COORDINATE,
                AnnotationNames.MODELS, AnnotationNames.TYPE, INTROSPECTED, EXECUTE_ON);
    }

    @Override
    public @NonNull Set<String> getSupportedOptions() {
        return ProcessorOptions.ADVERTISED;
    }

    @Override
    public @NonNull VisitorKind getVisitorKind() {
        return VisitorKind.ISOLATING;
    }

    @Override
    public @NonNull TypeElementQuery query() {
        return TypeElementQuery.onlyClass();
    }

    @Override
    public void start(VisitorContext context) {
        ProcessorOptions read = ProcessorOptions.read(context.getOptions());
        ModuleOwnership.Ownership ownership = ModuleOwnership.of(read.moduleDir(), context);
        Compilation started = new Compilation(read.resolvedAgainst(ownership.moduleDir()));
        compilation = started;
        started.moduleDir = ownership.moduleDir();
        started.foreignOutput = ownership.foreignOutput();
        started.options.errors().forEach(it -> report(context, it, null));
        if (started.options.checks() && started.options.errors().isEmpty()) {
            started.schema.missingDirectories().forEach(it -> {
                started.failed = true;
                report(context, it, null);
            });
        }
        if (!started.options.errors().isEmpty()) {
            started.failed = true;
        }
    }

    @Override
    public void visitClass(ClassElement element, VisitorContext context) {
        Compilation current = compilation;
        if (current != null && current.options.checks() && !current.failed) {
            checkBatchLoader(current, element, context);
        }
        // the metadata is written whatever the checks are: the startup reads it, and it is not a check
        if (ResolverContractsWriter.applies(element)) {
            ResolverContractsWriter.write(element, context);
        }
        if (element.hasDeclaredAnnotation(AnnotationNames.MODELS)) {
            if (current != null) {
                recordModels(current, element, context);
            }
            introspectModels(element);
        }
        // the startup reads these markers, so they are written whatever the checks are
        if (ElementTypeModel.isKotlin(element)) {
            element.annotate(AnnotationNames.KOTLIN_SOURCE);
        }
        if (HandWrittenGuards.applies(element)) {
            element.annotate(AnnotationNames.KOTLIN_CLASS);
        }
        if (current != null) {
            recordResolverCoordinates(current, element);
            recordHandWrittenGuards(current, element);
        }
        if (current != null && current.options.checks()) {
            recordTypeClass(current, element);
            recordContractImplementation(current, element);
            recordPropertyInputs(current, element);
        }
        if (current == null || current.failed || !current.options.checks()) {
            return;
        }
        if (isFactory(element)) {
            checkFactoryBeans(current, element, context);
        }
        if (isCheckable(element) && ElementTypeModel.isBeanClass(element)) {
            checkSafely(current, element, context);
        }
    }

    // @ExecuteOn is claimed so that the visitor sees a loader that carries no other annotation of the library. The rules for a class need no
    // guard against such a class: the visitor already visits classes that carry no annotation of the library (a class that a
    // @GraphQLModels lists, a bean that a factory method returns), and those rules decide from the class and the schema alone.
    //
    // The library reads the @ExecuteOn of a batch loader from the bean metadata of its class, and the metadata of a method that is not
    // executable holds no such entry, so the annotation on the load method does nothing. It is a warning, not an error: the build is
    // not wrong, but the author meant the annotation to move the batch, and the startup cannot see it. An advisory finding never fails the
    // build, so a failure to read the class is dropped, as it is for the reads of recordResolverCoordinates.
    private static void checkBatchLoader(Compilation current, ClassElement element, VisitorContext context) {
        try {
            reportMisplacedExecuteOn(current, element, context);
        } catch (RuntimeException e) {
            if (isControlFlow(e)) {
                throw e;
            }
        }
    }

    private static void reportMisplacedExecuteOn(Compilation current, ClassElement element, VisitorContext context) {
        if (!ElementTypeModel.isBeanClass(element)) {
            return;
        }
        List<MethodElement> annotated = element.getEnclosedElements(ElementQuery.ALL_METHODS.onlyInstance().onlyDeclared()).stream()
                .filter(it -> it.getName().equals("load") && !it.isPrivate() && it.hasDeclaredStereotype(EXECUTE_ON))
                .toList();
        if (annotated.isEmpty()) {
            return;
        }
        // the batch function of each loader interface that the class implements; another load method is not one
        Set<String> batchFunctions = BATCH_FUNCTIONS.entrySet().stream().filter(it -> element.isAssignable(it.getKey()))
                .map(Map.Entry::getValue).collect(java.util.stream.Collectors.toSet());
        List<MethodElement> misplaced = annotated.stream().filter(it -> batchFunctions.contains(parameterTypes(it))).toList();
        for (MethodElement method : misplaced) {
            String signature = ElementTypeModel.signature(method);
            current.warnings++;
            context.warn(FindingRenderer.render(new Finding(BindingCode.EXECUTE_ON_LOAD_METHOD.getCode(), signature,
                    "@ExecuteOn on the load method of a batch loader is ignored, because the library reads the annotation from the "
                            + "class of the loader", signature, null, null,
                    "put @ExecuteOn on the class " + element.getName() + " and remove it from the method")), method);
        }
    }

    private static String parameterTypes(MethodElement method) {
        return Arrays.stream(method.getParameters()).map(it -> it.getType().getName()).collect(java.util.stream.Collectors.joining(","));
    }

    private static boolean isCheckable(ClassElement element) {
        return isResolver(element) || hasCoordinateMethod(element);
    }

    private static boolean isFactory(ClassElement element) {
        return element.hasDeclaredStereotype(FACTORY);
    }

    // a concrete class that a factory method exposes as a bean has no scope annotation of its own, so no visit of the class
    // makes it a bean: the startup binds it like any other, and so the check of the factory method returns it. A class that is
    // a bean by itself is checked when it is visited.
    private void checkFactoryBeans(Compilation current, ClassElement factory, VisitorContext context) {
        for (MethodElement method : factory.getEnclosedElements(ElementQuery.ALL_METHODS.onlyInstance().onlyDeclared())) {
            if (!ElementTypeModel.isBeanFactoryMethod(method)) {
                continue;
            }
            ClassElement exposed = method.getReturnType();
            if (exposed != null && ElementTypeModel.isConcreteClass(exposed) && !ElementTypeModel.isBeanClass(exposed)
                    && isCheckable(exposed) && !current.factoryChecked.contains(exposed.getName())) {
                // remembered after the check only: a postponed check is retried in a later round
                checkSafely(current, exposed, context);
                current.factoryChecked.add(exposed.getName());
            }
        }
    }

    private void checkSafely(Compilation current, ClassElement element, VisitorContext context) {
        try {
            check(current, element, context);
        } catch (RuntimeException e) {
            if (isControlFlow(e)) {
                throw e;
            }
            StringWriter trace = new StringWriter();
            e.printStackTrace(new PrintWriter(trace));
            current.failed = true;
            report(context, new Finding(BindingCode.PROCESSOR_INTERNAL_ERROR.getCode(), element.getName(),
                    "the compile-time check failed on " + element.getName() + ": " + e + "\n" + trace, null, null, null,
                    "report this, and compile with micronaut.graphql.tools.processor.checks=false until it is fixed"),
                    element);
        }
    }

    // a class that an object type can match by @GraphQLType(name) or the naming convention; only the names are kept, because
    // an element of an earlier round is not valid any more under KSP
    private static void recordTypeClass(Compilation current, ClassElement element) {
        if (element.isInterface() || element.isAbstract() || !element.hasStereotype(INTROSPECTED)) {
            return;
        }
        String declared = element.getAnnotationMetadata().stringValue(AnnotationNames.TYPE, "name").orElse("");
        current.typeClasses.put(element.getName(),
                new TypeClassDerivation.Candidate(element.getName(), element.getSimpleName(), declared));
        Set<String> supertypes = new HashSet<>();
        collectSupertypes(element, supertypes);
        current.memberClasses.put(element.getName(), new MemberClassRules.MemberClass(element.getName(), element.isFinal(), supertypes));
    }

    // the interface contracts that a class of this compilation implements with @GraphQLType(contract): the startup binds a method of
    // such a contract to the fields of that class too. Only the names are kept, because an element of an earlier round is not
    // valid any more under KSP
    private static void recordContractImplementation(Compilation current, ClassElement element) {
        if (!element.hasStereotype(AnnotationNames.TYPE)) {
            return;
        }
        for (String contract : current.model.of(element).annotations().classValues(AnnotationNames.TYPE, "value")) {
            current.implementedContracts.add(contract);
        }
    }

    // the startup binds the type of a property like the type of a method (a wrapper the field does not take, a reactive type that a
    // property cannot hold, the constants of an enum) and fails on it; the class is matched to the object type by its name here,
    // and the startup can replace the property or bind another class, so the report is always a warning. A class without its own
    // introspection waits for a @GraphQLModels that a later visit can still add, and a resolver can serve the field in place of
    // the property, so both are settled when the compilation finishes
    private static void checkTypeProperties(Compilation current, ClassElement element) {
        if (current.failed || element.isInterface() || element.isAbstract()
                || current.options.schemaDirs().isEmpty() || !current.options.errors().isEmpty()) {
            return;
        }
        Optional<SchemaModel> schema = current.schema.model();
        if (schema.isEmpty()) {
            return;
        }
        String declared = element.getAnnotationMetadata().stringValue(AnnotationNames.TYPE, "name").orElse("");
        ModelCoverage.Missed uncovered = element.hasStereotype(INTROSPECTED) ? null
                : new ModelCoverage.Missed(element.getName(), element.getAnnotationNames(), element.isPublic());
        TypeClassDerivation.TypeClassFindings result = TypeClassDerivation.propertyFindings(schema.get(), current.model,
                current.model.of(element), declared, current.options.typeClassConvention());
        // the input classes that the methods of the class reach count for the unmapped properties of the resolver classes, as at startup
        result.inputUses().forEach(use -> current.inputUses.merge(inputUseKey(use), use,
                (before, after) -> before.bindComplete() && !after.bindComplete() ? after : before));
        for (TypeClassDerivation.PropertyFinding property : result.findings()) {
            current.propertyFindings.add(new PropertyFinding(property.field(), property.finding(), uncovered, property.inputClass()));
        }
    }

    // a Kotlin class that serves a field through a property it inherits from a guarded interface must declare the guard itself. This
    // is a failure, not a check: it is made whatever the setting of checks, because the annotation that the startup would need is
    // already lost from the compiled class. It needs the schema directory, as every compile-time rule does.
    private static void recordHandWrittenGuards(Compilation current, ClassElement element) {
        if (current.failed || !current.options.errors().isEmpty() || !HandWrittenGuards.applies(element)) {
            return;
        }
        // a property that two or more interfaces declare, one of them guarded, fails the KSP build; it needs no schema
        if (ElementTypeModel.isKsp(element)) {
            current.guardFindings.addAll(HandWrittenGuards.repeatedDeclarations(element));
        }
        if (current.options.schemaDirs().isEmpty()) {
            return;
        }
        try {
            Optional<SchemaModel> schema = current.schema.model();
            if (schema.isEmpty()) {
                return;
            }
            String declared = element.getAnnotationMetadata().stringValue(AnnotationNames.TYPE, "name").orElse("");
            current.guardFindings.addAll(HandWrittenGuards.findings(schema.get(), element, declared,
                    current.options.typeClassConvention()));
        } catch (RuntimeException e) {
            if (isControlFlow(e)) {
                throw e;
            }
            StringWriter trace = new StringWriter();
            e.printStackTrace(new PrintWriter(trace));
            current.failed = true;
            current.internalFailure = "the compile-time check of the guards of " + element.getName() + " failed: " + e + "\n" + trace;
        }
    }

    // a coordinate that a registered resolver declares explicitly wins over the property, so these are settled at the end
    private static void settleGuardFindings(Compilation current, VisitorContext context) {
        if (current.internalFailure != null) {
            report(context, new Finding(BindingCode.PROCESSOR_INTERNAL_ERROR.getCode(), null, current.internalFailure, null, null,
                    null, "report this"), null);
            current.internalFailure = null;
        }
        for (Finding finding : current.guardFindings) {
            // a resolver can serve the field in place of the property, but it cannot remove the duplicate introspection method of a
            // repeated declaration, so that failure is reported whatever resolver declares the coordinate
            boolean structural = BindingCode.HAND_WRITTEN_REPEATED_DECLARATION.getCode().equals(finding.code());
            if (!structural && declaredForField(current, finding.coordinate())
                    || !current.reportedTypes.add(finding.coordinate() + finding.sentence())) {
                continue;
            }
            current.findings++;
            report(context, finding, null);
        }
        current.guardFindings.clear();
    }

    // only a warning depends on these reads, so a failure is left to the check of the class, which reports it
    private static void recordPropertyInputs(Compilation current, ClassElement element) {
        try {
            checkTypeProperties(current, element);
        } catch (RuntimeException e) {
            if (isControlFlow(e)) {
                throw e;
            }
        }
    }

    // The coordinates that a registered resolver declares settle the guard findings of a Kotlin class, whatever the language of the
    // resolver (a Java resolver of a mixed module declares them too) and whatever the setting of checks, which does not switch the
    // guard rule off. Only a failed read is ignored: a failure is left to the check of the class, which reports it.
    private static void recordResolverCoordinates(Compilation current, ClassElement element) {
        if (!current.options.checks() && current.options.schemaDirs().isEmpty()) {
            return;
        }
        try {
            recordDeclaredCoordinates(current, element);
        } catch (RuntimeException e) {
            if (isControlFlow(e)) {
                throw e;
            }
        }
    }

    private static void recordDeclaredCoordinates(Compilation current, ClassElement element) {
        if (isFactory(element)) {
            for (MethodElement method : element.getEnclosedElements(ElementQuery.ALL_METHODS.onlyInstance().onlyDeclared())) {
                if (ElementTypeModel.isBeanFactoryMethod(method) && method.getReturnType() != null) {
                    current.registeredResolvers.add(method.getReturnType().getName());
                }
            }
        }
        if (!isResolver(element)) {
            return;
        }
        if (ElementTypeModel.isBeanClass(element)) {
            current.registeredResolvers.add(element.getName());
        }
        Map<String, String> declared = ResolverClassRules.declaredCoordinates(current.model.of(element).bindableMethods());
        if (declared != null) {
            current.declaredCoordinates.computeIfAbsent(element.getName(), name -> new HashSet<>()).addAll(declared.values());
        }
    }

    // only a resolver that the startup registers as a bean makes its explicit coordinate win over the property
    private static boolean declaredByRegisteredResolver(Compilation current, String coordinate) {
        return current.declaredCoordinates.entrySet().stream()
                .anyMatch(it -> current.registeredResolvers.contains(it.getKey()) && it.getValue().contains(coordinate));
    }

    // a field that a registered resolver serves, by its own coordinate or by the coordinate of an interface of its object type, is not
    // checked by the property or the guard of the class: the startup binds the field to that resolver
    private static boolean declaredForField(Compilation current, String coordinate) {
        return declaredByRegisteredResolver(current, coordinate) || declaredByInterfaceResolver(current, coordinate);
    }

    // the startup defers a field that an interface of its object type declares to the resolver of that interface, when a registered resolver
    // declares it, so a finding of the field of the class is not made either. Known limits: this check does not read the precedence (under
    // RESOLVER_FIRST the startup defers such a field even without a declared coordinate) nor the resolver directives of the configuration
    // (a field that carries one is not deferred at startup)
    private static boolean declaredByInterfaceResolver(Compilation current, String coordinate) {
        int dot = coordinate.lastIndexOf('.');
        Optional<SchemaModel> schema = current.schema.model();
        return schema.isPresent() && dot > 0 && HandWrittenGuards.interfaceCoordinates(schema.get(), coordinate.substring(0, dot),
                coordinate.substring(dot + 1)).stream().anyMatch(it -> declaredByRegisteredResolver(current, it));
    }

    private static void settlePropertyFindings(Compilation current) {
        for (PropertyFinding property : current.propertyFindings) {
            Finding finding = property.finding();
            if (declaredForField(current, property.field())
                    || property.uncovered() != null && !current.coverage.covers(property.uncovered())
                    // an enum that several properties return is reported once, as the startup reports it
                    || !current.reportedTypes.add(finding.code() + " " + finding.coordinate())) {
                continue;
            }
            if (property.inputClass() != null) {
                // an unmapped property depends on every use of its input class, which is known when the compilation finishes
                current.modelInputFindings.add(new InputBindingFindings.UnmappedInputProperty(finding, property.inputClass()));
                continue;
            }
            current.pending.add(new Pending(current.checked, finding, null, GraphQLToolsVisitor::unprovenPropertyClass));
        }
        current.propertyFindings.clear();
    }

    private static void collectSupertypes(ClassElement element, Set<String> names) {
        List<ClassElement> parents = new ArrayList<>(element.getInterfaces());
        element.getSuperType().ifPresent(parents::add);
        for (ClassElement parent : parents) {
            if (names.add(parent.getName())) {
                collectSupertypes(parent, names);
            }
        }
    }

    // Another processor can re-annotate the class with @Introspected after Micronaut resolved @GraphQLModels into it and keep only
    // its own members (Micronaut Validation's processor does), so the listed classes
    // and packages are put back on the declared @Introspected here, together with what it carries already, and every other
    // member it declares (accessKind, includes, excludes, indexed and the rest) is carried over unchanged. This runs after the
    // visitors that annotate before it (see getOrder); the members are set, not added, so a class listed twice is introspected once.
    private static void introspectModels(ClassElement element) {
        var models = element.getAnnotationMetadata().findAnnotation(AnnotationNames.MODELS).orElse(null);
        if (models == null) {
            return;
        }
        var introspected = element.getAnnotationMetadata().findDeclaredAnnotation(INTROSPECTED).orElse(null);
        element.annotate(INTROSPECTED, builder -> {
            if (introspected != null) {
                Map<CharSequence, Object> declared = new LinkedHashMap<>(introspected.getValues());
                declared.keySet().removeAll(MERGED_MEMBERS);
                builder.members(declared);
            }
            for (String member : List.of("classes", "includedAnnotations")) {
                AnnotationClassValue<?>[] listed = union(models.annotationClassValues(member),
                        introspected == null ? new AnnotationClassValue<?>[0] : introspected.annotationClassValues(member));
                if (listed.length > 0) {
                    builder.member(member, listed);
                }
            }
            String[] packages = java.util.stream.Stream.concat(Arrays.stream(models.stringValues("packages")),
                    introspected == null ? java.util.stream.Stream.<String>empty() : Arrays.stream(introspected.stringValues("packages")))
                    .distinct().toArray(String[]::new);
            if (packages.length > 0) {
                builder.member("packages", packages);
            }
        });
    }

    private static AnnotationClassValue<?>[] union(AnnotationClassValue<?>[] first, AnnotationClassValue<?>[] second) {
        Map<String, AnnotationClassValue<?>> byName = new LinkedHashMap<>();
        for (AnnotationClassValue<?> value : first) {
            byName.putIfAbsent(value.getName(), value);
        }
        for (AnnotationClassValue<?> value : second) {
            byName.putIfAbsent(value.getName(), value);
        }
        return byName.values().toArray(new AnnotationClassValue<?>[0]);
    }

    // the classes that @GraphQLModels lists make the compile-time check see them as introspected; an annotation that lists
    // nothing generates nothing, which is most likely a mistake
    private static void recordModels(Compilation current, ClassElement element, VisitorContext context) {
        var annotation = element.getAnnotationMetadata().findAnnotation(AnnotationNames.MODELS).orElse(null);
        if (annotation == null) {
            return;
        }
        List<String> classes = Arrays.stream(annotation.annotationClassValues("classes")).map(AnnotationClassValue::getName).toList();
        List<String> packages = List.of(annotation.stringValues("packages"));
        if (classes.isEmpty() && packages.isEmpty()) {
            if (!current.options.checks()) {
                return;
            }
            context.warn(TAG + "@GraphQLModels on " + element.getName() + " lists no class and no package, "
                    + "so it makes no class introspected; list the classes, or the packages with includedAnnotations", element);
            return;
        }
        if (!classes.isEmpty() && !packages.isEmpty() && current.options.checks()) {
            context.warn(TAG + "@GraphQLModels on " + element.getName() + " lists classes and packages, and Micronaut's "
                    + "@Introspected generates only one of the two for one annotation; use one annotation for the classes "
                    + "and another for the packages", element);
        }
        warnOnMixedAnnotations(current, element, annotation, context);
        // the classes the annotation lists, and the classes of its packages that carry one of the annotations it names
        List<String> markers = Arrays.stream(annotation.annotationClassValues("includedAnnotations"))
                .map(AnnotationClassValue::getName).toList();
        current.coverage.add(classes, packages, markers);
    }

    // @GraphQLModels and a declared @Introspected on one class end up in one annotation, and Micronaut generates only the classes
    // or only the packages of one annotation: classes from one and packages from the other are merged, and the packages are
    // then not introspected. It is a warning (the build still passes, as for classes and packages of @GraphQLModels alone).
    private static void warnOnMixedAnnotations(Compilation current, ClassElement element, AnnotationValue<?> models, VisitorContext context) {
        var declared = element.getAnnotationMetadata().findDeclaredAnnotation(INTROSPECTED).orElse(null);
        if (declared == null || !current.options.checks()) {
            return;
        }
        Set<String> modelClasses = Arrays.stream(models.annotationClassValues("classes")).map(AnnotationClassValue::getName)
                .collect(java.util.stream.Collectors.toSet());
        // annotation arrays may repeat a value, which Set.of rejects
        Set<String> modelPackages = new java.util.HashSet<>(Arrays.asList(models.stringValues("packages")));
        boolean packagesAdded = !modelClasses.isEmpty() && !modelPackages.containsAll(List.of(declared.stringValues("packages")));
        boolean classesAdded = !modelPackages.isEmpty() && !modelClasses.containsAll(java.util.stream.Stream.concat(
                Arrays.stream(declared.annotationClassValues("classes")).map(AnnotationClassValue::getName),
                Arrays.stream(declared.stringValues("classNames"))).toList());
        if (packagesAdded || classesAdded) {
            context.warn(TAG + "@GraphQLModels on " + element.getName() + " lists " + (packagesAdded ? "classes" : "packages")
                    + " and the declared @Introspected on the same class lists " + (packagesAdded ? "packages" : "classes")
                    + "; the two end up in one annotation, and Micronaut's @Introspected generates only one of the two for one "
                    + "annotation; use separate classes for them", element);
        }
    }

    @Override
    public void finish(VisitorContext context) {
        Compilation current = compilation;
        if (current == null) {
            return;
        }
        checkTypeClasses(current, context);
        settlePropertyFindings(current);
        settleGuardFindings(current, context);
        reportDeferred(current, context);
        reportContractNotes(current, context);
        // the startup stops at the first class of a resolver that nothing introspects, so a class that a later
        // @GraphQLModels covers gives the next one its turn. An input class is reported at every field that uses it; any other class only at
        // its first use.
        Map<Integer, String> reported = new LinkedHashMap<>();
        for (Pending pending : current.pending) {
            boolean report = pending.missed == null;
            if (pending.missed != null && !current.coverage.covers(pending.missed)) {
                String reportedClass = reported.putIfAbsent(pending.group, pending.missed.name());
                report = reportedClass == null
                        || reportedClass.equals(pending.missed.name()) && isInputClass(current, pending.missed.name());
            }
            if (report) {
                current.warnings++;
                // no element: a class element of an earlier round is not valid any more under KSP
                Finding warning = pending.restate.apply(pending.finding);
                context.warn(FindingRenderer.render(warning), null);
            }
        }
        current.pending.clear();
        reportInputFindings(current, context);
        if (current.noted) {
            return;
        }
        if (!current.options.checks() && current.options.errors().isEmpty()) {
            current.noted = true;
            context.info(TAG + "GraphQL compile-time checks are off (" + ProcessorOptions.CHECKS + "=false); startup still "
                    + "runs every check.");
        } else if (current.checked > 0 && !current.failed) {
            current.noted = true;
            context.info(TAG + "checked " + current.checked + " resolver " + (current.checked == 1 ? "class" : "classes")
                    + " against " + current.schema.files() + " schema " + (current.schema.files() == 1 ? "file" : "files")
                    + " in " + current.schema.directories() + "; " + current.findings + " "
                    + (current.findings == 1 ? "finding" : "findings")
                    + (current.warnings == 0 ? "" : ", " + current.warnings + (current.warnings == 1 ? " warning" : " warnings")) + ".");
        }
    }

    // two classes of this compilation that match one object type of a union or interface: the startup fails on them too,
    // unless the dictionary maps the type, which a visitor cannot see
    private static void checkTypeClasses(Compilation current, VisitorContext context) {
        if (!current.options.checks() || current.failed || current.typeClasses.isEmpty()
                || current.options.schemaDirs().isEmpty() || !current.options.errors().isEmpty()) {
            return;
        }
        Optional<SchemaModel> schema = current.schema.model();
        if (schema.isEmpty()) {
            return;
        }
        List<Finding> ambiguities = TypeClassDerivation.ambiguities(schema.get().registry(),
                current.options.typeClassConvention(), current.typeClasses.values());
        for (Finding finding : ambiguities) {
            if (!current.reportedTypes.add(finding.coordinate() + finding.sentence())) {
                continue;
            }
            current.findings++;
            context.fail(FindingRenderer.render(finding), null);
        }
    }

    // a class that returns a union or interface waits for the end of the compilation: the classes of its members may be visited
    // after it, and a member that fails is a binding failure, which the startup throws before it runs a strict check of the class.
    // The report has no element: a class element of an earlier round is not valid any more under KSP
    private static void reportDeferred(Compilation current, VisitorContext context) {
        Function<String, Optional<MemberClassRules.MemberClass>> classes = objectType -> {
            List<String> matches = TypeClassDerivation.matching(objectType, current.options.typeClassConvention(),
                    current.typeClasses.values());
            return matches.size() == 1 ? Optional.ofNullable(current.memberClasses.get(matches.get(0))) : Optional.empty();
        };
        for (ResolverClassFindings.ClassFindings deferred : current.deferred) {
            List<Finding> members = deferred.abstractReturns().stream()
                    .map(it -> MemberClassRules.check(it, classes))
                    .flatMap(Optional::stream)
                    .toList();
            List<Finding> findings = deferred.findings(members);
            deferInputFindings(current, findings, deferred.unmappedInputProperties());
            Set<Finding> inferredReturnFailures = new HashSet<>(deferred.inferredReturnFailures());
            for (Finding finding : findings) {
                if (inferredReturnFailures.contains(finding)) {
                    current.pending.add(new Pending(0, finding, null, GraphQLToolsVisitor::unprovenTypeMapping));
                } else if (!UNPROVEN.equals(finding.code())) {
                    if (!BindingCode.UNMAPPED_INPUT_PROPERTY.getCode().equals(finding.code())) {
                        reportChecked(current, context, finding, null);
                    }
                }
            }
        }
        current.deferred.clear();
    }

    // a method of an interface contract that matches no field of the interface: an implementation annotated with the contract can
    // bind it to a field of its own, in another class of this compilation (the rule of the startup then decides) or in another
    // module, so the check is a note, and none when an implementation is in this compilation. A note does not fail a build that
    // turns warnings into errors. The note is on the method, whose element was read by check() of the same visit; the list is
    // cleared at each finish, so an element is never reported after the finish that follows its read (javac; under KSP the note has no
    // element, see where it is recorded).
    private static void reportContractNotes(Compilation current, VisitorContext context) {
        Set<String> seen = new HashSet<>();
        for (ContractNote note : current.contractNotes) {
            ResolverClassFindings.ContractWarning warning = note.warning();
            if (current.implementedContracts.contains(warning.contract()) || !seen.add(warning.finding().coordinate())) {
                continue;
            }
            Finding finding = warning.finding();
            String sentence = finding.sentence().strip();
            context.info(FindingRenderer.render(new Finding(finding.code(), finding.coordinate(), sentence + " here; an "
                    + "implementation annotated with @GraphQLType(" + warning.contract() + ") in another module, or a "
                    + "SchemaMappingDictionary entry, can bind it to a field of an implementing type, which a compile-time check "
                    + "cannot see, so this is a note and the startup decides", finding.member(), finding.declaredIn(),
                    finding.schemaLocation(), finding.fix())), note.at());
        }
        current.contractNotes.clear();
    }

    private static boolean isInputClass(Compilation current, String name) {
        return current.inputUses.values().stream().anyMatch(it -> it.inputClass().equals(name));
    }

    private static String inputUseKey(InputBindingFindings.InputUse use) {
        return use.inputClass() + '\0' + use.inputType() + '\0' + use.resolverField() + '\0' + use.member();
    }

    private static void reportInputFindings(Compilation current, VisitorContext context) {
        List<InputBindingFindings.UnmappedInputProperty> findings = new ArrayList<>(current.pendingInputFindings);
        findings.sort((left, right) -> {
            Finding leftFinding = left.finding();
            Finding rightFinding = right.finding();
            int coordinate = String.valueOf(leftFinding.coordinate()).compareTo(String.valueOf(rightFinding.coordinate()));
            if (coordinate != 0) {
                return coordinate;
            }
            int member = String.valueOf(leftFinding.member()).compareTo(String.valueOf(rightFinding.member()));
            return member != 0 ? member : leftFinding.code().compareTo(rightFinding.code());
        });
        Set<String> reported = new HashSet<>();
        for (InputBindingFindings.UnmappedInputProperty finding : findings) {
            String key = finding.finding().code() + " " + finding.finding().coordinate();
            if (reported.add(key) && shouldReportUnmappedInput(finding, current.inputUses.values())) {
                reportChecked(current, context, finding.finding(), null);
            }
        }
        for (InputBindingFindings.UnmappedInputProperty finding : current.modelInputFindings) {
            // the resolver classes report the finding as a failure of their own when they reach the input class too
            if (reported.add(finding.finding().code() + " " + finding.finding().coordinate())
                    && shouldReportUnmappedInput(finding, current.inputUses.values())) {
                current.warnings++;
                context.warn(FindingRenderer.render(unprovenPropertyClass(finding.finding())), null);
            }
        }
        current.modelInputFindings.clear();
        current.pendingInputFindings.clear();
        current.inputUses.clear();
    }

    private static void deferInputFindings(Compilation current, List<Finding> findings,
                                          List<InputBindingFindings.UnmappedInputProperty> candidates) {
        Set<Finding> included = new HashSet<>(findings);
        candidates.stream().filter(it -> included.contains(it.finding())).forEach(current.pendingInputFindings::add);
    }

    static boolean shouldReportUnmappedInput(InputBindingFindings.UnmappedInputProperty finding,
                                             Iterable<InputBindingFindings.InputUse> inputUses) {
        String coordinate = finding.finding().coordinate();
        if (coordinate == null) {
            return true;
        }
        int dot = coordinate.indexOf('.');
        if (dot <= 0 || dot == coordinate.length() - 1) {
            return true;
        }
        String property = coordinate.substring(dot + 1);
        for (InputBindingFindings.InputUse use : inputUses) {
            if (use.inputClass().equals(finding.inputClass()) && !use.bindComplete()) {
                // A binding failure prevents the startup's strict input-property checks from running.
                return false;
            }
        }
        for (InputBindingFindings.InputUse use : inputUses) {
            if (use.inputClass().equals(finding.inputClass()) && use.fields().contains(property)) {
                // Another input type actually bound to this class owns the property.
                return false;
            }
        }
        return true;
    }

    private static void reportChecked(Compilation current, VisitorContext context, Finding finding, @Nullable Element at) {
        if (BindingCode.KOTLIN_NULLABILITY_LOOSE.getCode().equals(finding.code())
                && current.options.looseNullability() != Severity.FAIL) {
            // stricter than the schema: the code cannot fail for it, so it is off, or a warning, unless the build asks
            if (current.options.looseNullability() == Severity.WARN) {
                current.warnings++;
                context.warn(FindingRenderer.render(finding), at);
            }
        } else {
            current.findings++;
            report(context, finding, at);
        }
    }

    private void check(Compilation current, ClassElement element, VisitorContext context) {
        if (current.foreignOutput != null) {
            current.failed = true;
            report(context, new Finding(BindingCode.PROCESSOR_SCHEMA_NOT_CONFIGURED.getCode(), null,
                    "the schema directory is not configured for this module: " + ProcessorOptions.SCHEMA_DIRS + " and "
                    + ProcessorOptions.MODULE_DIR + " belong to the module in " + current.moduleDir
                    + ", an earlier compilation of the same JVM, and this compilation writes to " + current.foreignOutput,
                    null, null, null, "set " + ProcessorOptions.SCHEMA_DIRS + " and " + ProcessorOptions.MODULE_DIR
                    + " in this module (see the compile-time checks of the guide for the setting of each build tool); if they are set and "
                    + "this build writes the output outside the project directory of the module, set " + ProcessorOptions.MODULE_DIR
                    + " to a directory that contains the output; or compile without checks with " + ProcessorOptions.CHECKS + "=false"),
                    element);
            return;
        }
        if (current.options.schemaDirs().isEmpty()) {
            current.failed = true;
            report(context, new Finding(BindingCode.PROCESSOR_SCHEMA_NOT_CONFIGURED.getCode(), null,
                    "the schema directory is not configured, so the resolver classes cannot be checked",
                    null, null, null, "set " + ProcessorOptions.SCHEMA_DIRS + " (see the compile-time checks of the guide for "
                    + "the setting of each build tool), or compile without checks with " + ProcessorOptions.CHECKS + "=false"),
                    element);
            return;
        }
        Optional<SchemaModel> schema = current.schema.model();
        if (schema.isEmpty()) {
            current.failed = true;
            current.schema.problems().forEach(it -> report(context, it, null));
            return;
        }
        current.checked++;
        ElementTypeModel model = current.model;
        current.coverage.resetMissed();
        ResolverClassFindings.ClassFindings result = ResolverClassFindings.checkClass(schema.get(), model, model.of(element),
                current.options.accessorPrefixes());
        result.inputUses().forEach(use -> current.inputUses.merge(inputUseKey(use), use,
                (before, after) -> before.bindComplete() && !after.bindComplete() ? after : before));
        boolean deferred = !result.abstractReturns().isEmpty();
        if (deferred) {
            current.deferred.add(result);
        }
        for (ResolverClassFindings.ContractWarning warning : result.contractWarnings()) {
            // under KSP the note is written in finish(), after the visit that read the method, and a KSP2 element of an earlier round
            // throws "PSI has changed since creation" when it is used (#638), so the note is on no element there, as the deferred
            // findings are
            MethodElement method = warning.finding().member() == null || ElementTypeModel.isKsp(element) ? null
                    : model.elementOf(warning.finding().member());
            current.contractNotes.add(new ContractNote(warning, method));
        }
        Set<Finding> inferredReturnFailures = new HashSet<>(result.inferredReturnFailures());
        for (Finding finding : result.findings(List.of())) {
            if (inferredReturnFailures.contains(finding)) {
                // a runtime dictionary can map the source class to another schema type, so this return mismatch is a warning
                current.pending.add(new Pending(current.checked, finding, null, GraphQLToolsVisitor::unprovenTypeMapping));
            } else if (UNPROVEN.equals(finding.code())) {
                // a @GraphQLModels of this compilation that is visited after this class can still cover the class, so the
                // warning is made when the compilation finishes; the walk stopped at the class it names
                current.pending.add(new Pending(current.checked, finding, current.coverage.missedIn(finding.sentence()),
                        GraphQLToolsVisitor::unproven));
            } else if (!deferred) {
                MethodElement method = finding.member() == null ? null : model.elementOf(finding.member());
                Element at = method != null && element.equals(method.getDeclaringType()) ? method : element;
                if (!BindingCode.UNMAPPED_INPUT_PROPERTY.getCode().equals(finding.code())) {
                    reportChecked(current, context, finding, at);
                }
            }
        }
        if (!deferred) {
            deferInputFindings(current, result.findings(List.of()), result.unmappedInputProperties());
        }
    }

    // a bean that is not a resolver can still declare a coordinate, which the startup rejects
    private static boolean hasCoordinateMethod(ClassElement element) {
        return element.getEnclosedElements(ElementQuery.ALL_METHODS.onlyInstance()).stream()
                .anyMatch(it -> it.hasStereotype(AnnotationNames.SCHEMA_COORDINATE));
    }

    private static boolean isResolver(ClassElement element) {
        return element.hasStereotype(AnnotationNames.ROOT_RESOLVER) || element.hasStereotype(AnnotationNames.TYPE_RESOLVER);
    }

    // the exceptions with which Micronaut postpones an element to the next round or reports a processing error
    private static boolean isControlFlow(RuntimeException e) {
        String name = e.getClass().getSimpleName();
        return name.equals("ProcessingException") || name.contains("Postpone");
    }

    private static Finding unproven(Finding finding) {
        String sentence = finding.sentence().strip();
        if (sentence.endsWith(".")) {
            sentence = sentence.substring(0, sentence.length() - 1);
        }
        return new Finding(finding.code(), finding.coordinate(), sentence + " here; a class can also be made introspected by "
                + "@Introspected(classes) or @Introspected(packages) on another class, which a compile-time check of one class "
                + "cannot see, so this is a warning and the startup decides", finding.member(), finding.declaredIn(),
                finding.schemaLocation(), finding.fix());
    }

    private static Finding unprovenTypeMapping(Finding finding) {
        String sentence = finding.sentence().strip();
        if (sentence.endsWith(".")) {
            sentence = sentence.substring(0, sentence.length() - 1);
        }
        return new Finding(finding.code(), finding.coordinate(), sentence + " here; a runtime SchemaMappingDictionary can map "
                + "the source class to another GraphQL object type, which a compile-time check of one class cannot see, "
                + "so this is a warning and the startup decides", finding.member(), finding.declaredIn(),
                finding.schemaLocation(), finding.fix());
    }

    private static Finding unprovenPropertyClass(Finding finding) {
        String sentence = finding.sentence().strip();
        if (sentence.endsWith(".")) {
            sentence = sentence.substring(0, sentence.length() - 1);
        }
        return new Finding(finding.code(), finding.coordinate(), sentence + " here; the class is matched to the object type by its "
                + "name, but the startup binds the class that a field returns or that a SchemaMappingDictionary or a contract "
                + "names, and a GraphQLRuntimeWiringCustomizer or a type resolver can serve the field in place of the property, "
                + "which a compile-time check of one class cannot see, so this is a warning and the startup decides",
                finding.member(), finding.declaredIn(), finding.schemaLocation(), finding.fix());
    }

    private static void report(VisitorContext context, Finding finding, @Nullable Element element) {
        context.fail(FindingRenderer.render(finding), element);
    }

    private record PropertyFinding(String field, Finding finding, @Nullable ModelCoverage.Missed uncovered,
                                   @Nullable String inputClass) {
    }

    private record ContractNote(ResolverClassFindings.ContractWarning warning, @Nullable Element at) {
    }

    // restate puts into the sentence of the finding what the warning cannot see from one class: an introspection that another class
    // adds, a dictionary entry that maps the source class to another type, or the class, the customizer or the resolver that the
    // startup picks for a property
    private record Pending(int group, Finding finding, @Nullable ModelCoverage.Missed missed,
                           UnaryOperator<Finding> restate) {
    }

    /** The state of one compilation: the options, the schema, the model and the counts of the note. */
    private static final class Compilation {

        final ProcessorOptions options;
        final CheckedSchema schema;
        final ModelCoverage coverage = new ModelCoverage();
        final Map<String, TypeClassDerivation.Candidate> typeClasses = new LinkedHashMap<>();
        final Map<String, MemberClassRules.MemberClass> memberClasses = new LinkedHashMap<>();
        final List<ResolverClassFindings.ClassFindings> deferred = new ArrayList<>();
        final Set<String> reportedTypes = new HashSet<>();
        final List<ContractNote> contractNotes = new ArrayList<>();
        final Set<String> implementedContracts = new HashSet<>();
        final Set<String> factoryChecked = new HashSet<>();
        final Map<String, InputBindingFindings.InputUse> inputUses = new TreeMap<>();
        final ElementTypeModel model = new ElementTypeModel(coverage);
        // the warnings that a @GraphQLModels visited later can still remove
        final List<Pending> pending = new ArrayList<>();
        final List<PropertyFinding> propertyFindings = new ArrayList<>();
        final List<Finding> guardFindings = new ArrayList<>();
        @Nullable String internalFailure;
        final Map<String, Set<String>> declaredCoordinates = new HashMap<>();
        final Set<String> registeredResolvers = new HashSet<>();
        final List<InputBindingFindings.UnmappedInputProperty> pendingInputFindings = new ArrayList<>();
        final List<InputBindingFindings.UnmappedInputProperty> modelInputFindings = new ArrayList<>();
        @Nullable Path moduleDir;
        @Nullable Path foreignOutput;
        boolean failed;
        boolean noted;
        int checked;
        int findings;
        int warnings;

        Compilation(ProcessorOptions options) {
            this.options = options;
            this.schema = new CheckedSchema(options.schemaDirs(), options.schemaMaxTokens());
        }
    }
}
