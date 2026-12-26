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
package io.micronaut.graphql.tools.gradle;

import groovy.lang.Closure;
import org.gradle.api.Action;
import org.gradle.api.Project;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileCollection;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.compile.GroovyCompile;
import org.gradle.api.tasks.compile.JavaCompile;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Passes the effective schema directories of the spec {@code main} (its {@code schemaDirs}, else {@code graphqlTools.schemaDirs}, else {@code src/main/resources/graphql}) to the compile-time processor for the compiler that the project uses: {@code javac},
 * KSP, kapt and the Groovy compiler. A compiler is wired only when the processor is declared for it, so a project that only
 * generates code gets no unused compiler option. Kotlin's own plugins are reached by name and reflection, so the plugin has no
 * dependency on them.
 */
final class CompileTimeWiring {

    static final String SCHEMA_DIRS = "micronaut.graphql.tools.processor.schema.dirs";
    static final String MODULE_DIR = "micronaut.graphql.tools.processor.module.dir";

    private static final String PROCESSOR = "micronaut-graphql-tools-processor";

    private CompileTimeWiring() {
    }

    static void wire(Project project, GraphQLToolsExtension extension) {
        boolean alreadyEvaluated = project.getState().getExecuted();
        ConfigurableFileCollection dirs = project.getObjects().fileCollection();
        dirs.from(GraphQLToolsPlugin.effectiveSchemaDirs(project, extension, null));
        extension.getCodegenSpecs().all(spec -> {
            if (CodegenSpec.MAIN.equals(spec.getName())) {
                dirs.setFrom(GraphQLToolsPlugin.effectiveSchemaDirs(project, extension, spec));
            }
        });
        whenDeclared(project, "annotationProcessor", () ->
                project.getTasks().withType(JavaCompile.class).matching(task -> task.getName().equals("compileJava")).configureEach(task ->
                        task.getOptions().getCompilerArgumentProviders().add(arguments(project, dirs, SchemaDirsArguments.Style.ANNOTATION_PROCESSOR))));
        whenDeclared(project, "compileOnly", () ->
                project.getTasks().withType(GroovyCompile.class).matching(task -> task.getName().equals("compileGroovy")).configureEach(task ->
                        task.getOptions().getForkOptions().getJvmArgumentProviders().add(arguments(project, dirs, SchemaDirsArguments.Style.SYSTEM_PROPERTY))));
        whenDeclared(project, "ksp", () -> project.getPluginManager().withPlugin("com.google.devtools.ksp", plugin -> {
            Object ksp = project.getExtensions().findByName("ksp");
            if (ksp == null) {
                return;
            }
            // KSP keeps the options in a map that it reads when the configuration cache stores the task, so a directory that another
            // task writes needs a value that carries that task. KSP does not track the files of an option, so the plugin does
            project.getTasks().matching(task -> task.getName().startsWith("ksp") && task.getName().endsWith("Kotlin"))
                    .configureEach(task -> track(task, dirs));
            try {
                File moduleDir = project.getProjectDir();
                invoke(ksp, "arg", SCHEMA_DIRS, dirs.getElements().map(elements ->
                        joinedRelative(elements.stream().map(element -> element.getAsFile()).toList(), moduleDir)));
            } catch (MissingMethodException noValueProvider) {
                try {
                    invoke(ksp, "arg", arguments(project, dirs, SchemaDirsArguments.Style.PLAIN));
                } catch (MissingMethodException e) {
                    if (alreadyEvaluated) {
                        invoke(ksp, "arg", SCHEMA_DIRS, dirs.getElements().map(elements ->
                                joined(elements.stream().map(element -> element.getAsFile()).toList())));
                    } else {
                        invoke(ksp, "arg", SCHEMA_DIRS, joined(dirs.getFiles()));
                    }
                    invoke(ksp, "arg", MODULE_DIR, project.getProjectDir().getAbsolutePath());
                }
            }
        }));
        whenDeclared(project, "kapt", () -> project.getPluginManager().withPlugin("org.jetbrains.kotlin.kapt", plugin ->
                project.getTasks().matching(task -> task.getName().startsWith("kapt") && task.getName().endsWith("Kotlin")
                                && !task.getName().startsWith("kaptGenerateStubs"))
                        .configureEach(task -> {
                            SchemaDirsArguments arguments = arguments(project, dirs, SchemaDirsArguments.Style.ANNOTATION_PROCESSOR);
                            if (!addOptionProvider(task, arguments) && task.getName().equals("kaptKotlin")) {
                                Object kapt = project.getExtensions().findByName("kapt");
                                if (kapt != null) {
                                    if (alreadyEvaluated) {
                                        arguments(kapt, SCHEMA_DIRS, () -> joined(dirs.getFiles()));
                                    } else {
                                        arguments(kapt, SCHEMA_DIRS, joined(dirs.getFiles()));
                                    }
                                    arguments(kapt, MODULE_DIR, project.getProjectDir().getAbsolutePath());
                                }
                                track(task, dirs);
                            }
                        })));
    }

    private static SchemaDirsArguments arguments(Project project, FileCollection dirs, SchemaDirsArguments.Style style) {
        SchemaDirsArguments arguments = project.getObjects().newInstance(SchemaDirsArguments.class);
        arguments.getDirs().from(dirs);
        arguments.getModuleDir().set(project.getLayout().getProjectDirectory());
        arguments.getStyle().set(style);
        return arguments;
    }

    private static boolean addOptionProvider(org.gradle.api.Task task, SchemaDirsArguments arguments) {
        try {
            Object providers = task.getClass().getMethod("getAnnotationProcessorOptionProviders").invoke(task);
            if (providers instanceof List<?>) {
                @SuppressWarnings("unchecked")
                List<Object> list = (List<Object>) providers;
                // Gradle 8.14 cannot restore an immutable list from the configuration cache
                list.add(new ArrayList<>(List.of(arguments)));
                return true;
            }
        } catch (NoSuchMethodException e) {
            return false;
        } catch (IllegalAccessException | InvocationTargetException e) {
            throw new IllegalStateException("Cannot obtain annotation processor option providers", e);
        }
        return false;
    }

    /** Runs the action once, when a dependency on the processor is declared in the configuration, whenever that happens. */
    private static void whenDeclared(Project project, String configuration, Runnable action) {
        AtomicBoolean done = new AtomicBoolean();
        Action<Project> watch = evaluated -> evaluated.getConfigurations().matching(candidate -> candidate.getName().equals(configuration)).configureEach(found ->
                found.getAllDependencies().configureEach(dependency -> {
                    if (PROCESSOR.equals(dependency.getName()) && done.compareAndSet(false, true)) {
                        action.run();
                    }
                }));
        if (project.getState().getExecuted()) {
            watch.execute(project);
        } else {
            project.afterEvaluate(watch);
        }
    }

    static String joined(Collection<File> files) {
        return files.stream().map(File::getAbsolutePath).collect(Collectors.joining(File.pathSeparator));
    }

    static String joinedRelative(Collection<File> files, File module) {
        Path base = module.toPath().toAbsolutePath().normalize();
        return files.stream().map(file -> {
            Path path = file.toPath().toAbsolutePath().normalize();
            return path.startsWith(base) && !path.equals(base) ? base.relativize(path).toString().replace('\\', '/') : path.toString();
        }).collect(Collectors.joining(File.pathSeparator));
    }

    private static void track(org.gradle.api.Task task, FileCollection dirs) {
        task.getInputs().files(dirs).withPropertyName("graphqlSchemaDirs").withPathSensitivity(PathSensitivity.RELATIVE);
    }

    private static void arguments(Object kapt, String key, String value) {
        arguments(kapt, key, () -> value);
    }

    private static void arguments(Object kapt, String key, Supplier<String> value) {
        invoke(kapt, "arguments", new Closure<Object>(kapt) {
            @SuppressWarnings("unused")
            public Object doCall(Object... ignored) {
                invoke(getDelegate(), "arg", key, new String[] {value.get()});
                return null;
            }
        });
    }

    private static void invoke(Object target, String name, Object... arguments) {
        for (Method method : callable(target.getClass())) {
            if (method.getName().equals(name) && method.getParameterCount() == arguments.length && accepts(method, arguments)) {
                try {
                    method.invoke(target, arguments);
                    return;
                } catch (IllegalAccessException | InvocationTargetException e) {
                    throw new IllegalStateException("Cannot call " + name + " on " + target.getClass().getName(), e);
                }
            }
        }
        throw new MissingMethodException(target.getClass().getName() + " has no method " + name + " for the plugin to call");
    }

    /**
     * The public methods of the class and of its interfaces that this plugin may call by reflection. The Kotlin plugin hands out
     * the receiver of {@code kapt { arguments { ... } }} as a package-private class, whose public methods the JVM refuses to call
     * from another package; the same methods on its public interface (KaptArguments) are callable.
     */
    private static List<Method> callable(Class<?> type) {
        List<Method> methods = new ArrayList<>();
        Set<Class<?>> seen = new HashSet<>();
        Deque<Class<?>> pending = new ArrayDeque<>();
        pending.add(type);
        while (!pending.isEmpty()) {
            Class<?> next = pending.poll();
            if (!seen.add(next)) {
                continue;
            }
            if (Modifier.isPublic(next.getModifiers())) {
                methods.addAll(List.of(next.getMethods()));
            }
            if (next.getSuperclass() != null) {
                pending.add(next.getSuperclass());
            }
            pending.addAll(List.of(next.getInterfaces()));
        }
        return methods;
    }

    private static boolean accepts(Method method, Object[] arguments) {
        Class<?>[] types = method.getParameterTypes();
        for (int i = 0; i < types.length; i++) {
            if (!types[i].isInstance(arguments[i])) {
                return false;
            }
        }
        return true;
    }

    private static final class MissingMethodException extends IllegalStateException {
        MissingMethodException(String message) {
            super(message);
        }
    }
}
