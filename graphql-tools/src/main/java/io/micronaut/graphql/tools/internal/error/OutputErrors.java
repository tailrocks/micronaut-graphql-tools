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
package io.micronaut.graphql.tools.internal.error;

import graphql.ErrorType;
import graphql.ExecutionResult;
import graphql.ExecutionResultImpl;
import graphql.GraphQLError;
import graphql.GraphqlErrorException;
import graphql.SerializationError;
import graphql.UnresolvedTypeError;
import graphql.execution.AbortExecutionException;
import graphql.execution.ExecutionStrategy;
import graphql.execution.ResultPath;
import graphql.schema.CoercingParseLiteralException;
import graphql.schema.CoercingParseValueException;
import graphql.schema.CoercingSerializeException;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.internal.resolver.AbstractTypeResolver.UnresolvedClassException;
import org.reactivestreams.Publisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletionException;

/**
 * The errors of values that an output type cannot write. graphql-java words such a value, or its {@code toString()}, into the
 * message of the error, so the library's invocation gives it a message of the library in every result, in every event of a
 * subscription and in every failure of an execution. The message is in place when the result leaves the invocation: a
 * customizer, a transport and a caller see it. Code that runs inside graphql-java, such as an instrumentation or the request
 * observers, sees the original.
 *
 * <p>A {@link CoercingSerializeException} of a scalar or an enum is a {@link SerializationError} of the field: its class,
 * path, locations and error type stay. A {@link SerializationError} that a resolver built itself cannot be told apart from
 * one of graphql-java, so it gets the message too. Another coercion exception, or an {@link AbortExecutionException}, that a
 * scalar throws while it writes ends the whole execution in graphql-java: it becomes one error without a path. In both, the
 * extensions of the original are left out, because a coercion can put the value in them as well, and the original is the cause
 * of the new exception.</p>
 *
 * <p>An exception of the application that is itself a {@link GraphQLError}, or an {@link AbortExecutionException}, is taken for
 * one of these only when its stack shows that a value was being written. Without that it is a message that the application
 * wrote for the client, and stays.</p>
 *
 * <p>The error of a union or interface field whose object has no object type is left as graphql-java built it, because the
 * reason that the library's type resolver gives names no Java class. The classes are logged here.</p>
 */
@Internal
public final class OutputErrors {

    private static final Logger LOG = LoggerFactory.getLogger(OutputErrors.class);
    private static final String MESSAGE = "the value could not be written as the type of the field";
    private static final String FAILURE_MESSAGE = "Can't serialize a value: " + MESSAGE;

    private OutputErrors() {
    }

    /**
     * @param result a result that graphql-java built
     * @return the same instance, unless it has such an error or is the stream of a subscription
     */
    public static ExecutionResult withoutValues(ExecutionResult result) {
        Object data = result.getData();
        // an instrumentation can build a result whose list of errors is null
        List<GraphQLError> errors = result.getErrors();
        if (data instanceof Publisher<?> events) {
            ExecutionResultImpl.Builder stream = ExecutionResultImpl.newExecutionResult()
                    .data(Flux.from(events)
                            .map(event -> event instanceof ExecutionResult one ? withoutValues(one) : event)
                            .onErrorMap(OutputErrors::thrownWhileWriting, OutputErrors::failure))
                    .extensions(result.getExtensions());
            return errors == null ? stream.build() : stream.errors(errors).build();
        }
        if (errors == null || errors.isEmpty()) {
            return result;
        }
        logUnresolvedTypes(errors);
        List<GraphQLError> replaced = null;
        ResultPath first = null;
        int count = 0;
        for (int i = 0; i < errors.size(); i++) {
            GraphQLError error = errors.get(i);
            GraphQLError safe = null;
            // exactly the class that graphql-java creates: a subclass is an error that the application wrote
            if (error.getClass() == SerializationError.class) {
                SerializationError original = (SerializationError) error;
                ResultPath path = ResultPath.fromList(original.getPath());
                if (count++ == 0) {
                    first = path;
                }
                LOG.debug("The value of the field {} could not be written: {}", path, original.getException().getMessage(), original.getException());
                safe = withoutValue(path, original.getException());
            } else if (error instanceof AbortExecutionException abort && writesValue(abort)) {
                // graphql-java answers this exception with a result, also when a scalar threw it while it wrote
                safe = failure(abort);
            }
            if (safe != null) {
                if (replaced == null) {
                    replaced = new ArrayList<>(errors);
                }
                replaced.set(i, safe);
            }
        }
        if (replaced == null) {
            return result;
        }
        if (count > 0) {
            // one line for a result: a list of values that cannot be written has one error for each element
            LOG.error("Values that the types of their fields cannot write: {}, the first at {}", count, first);
        }
        return ExecutionResultImpl.newExecutionResult().from(result).errors(replaced).build();
    }

    private static void logUnresolvedTypes(List<GraphQLError> errors) {
        String first = null;
        int count = 0;
        for (GraphQLError error : errors) {
            if (error instanceof UnresolvedTypeError unresolved && unresolved.getException() instanceof UnresolvedClassException cause) {
                // the message of graphql-java, with the classes of the resolver in the place of its reason
                String full = error.getMessage().replace(cause.getMessage(), cause.detail());
                LOG.debug("{}", full);
                if (count++ == 0) {
                    first = full;
                }
            }
        }
        if (count > 0) {
            LOG.error("Fields whose object type cannot be resolved: {}, the first: {}", count, first);
        }
    }

    /**
     * Tells an exception of the coercion of an output from an error of the request by where it was thrown. A scalar or an
     * enum that graphql-java asks to write a value is on the stack. A coercion exception that the reading of an input threw,
     * in the validation of the document or in the coercion of its values, is the fault of a value that the client sent. A
     * coercion exception that shows neither counts as one of an output.
     *
     * @param failure what an execution failed with
     * @return whether its message can hold a value that the server wrote
     */
    public static boolean thrownWhileWriting(Throwable failure) {
        Throwable thrown = unwrapped(failure);
        boolean readingInput = false;
        for (StackTraceElement frame : thrown.getStackTrace()) {
            if (writesValue(frame)) {
                return true;
            }
            String type = frame.getClassName();
            readingInput |= type.startsWith("graphql.validation.") || type.startsWith("graphql.execution.ValuesResolver");
        }
        return !readingInput && (thrown instanceof CoercingSerializeException || thrown instanceof CoercingParseValueException
                || thrown instanceof CoercingParseLiteralException);
    }

    private static boolean writesValue(Throwable thrown) {
        return Arrays.stream(thrown.getStackTrace()).anyMatch(OutputErrors::writesValue);
    }

    private static boolean writesValue(StackTraceElement frame) {
        return frame.getClassName().equals(ExecutionStrategy.class.getName())
                && ("completeValueForScalar".equals(frame.getMethodName()) || "completeValueForEnum".equals(frame.getMethodName()));
    }

    // what fails in a later stage of a future, such as a field of a subscription event, arrives in a CompletionException
    private static Throwable unwrapped(Throwable failure) {
        return failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
    }

    /**
     * @param failure an exception that {@link #thrownWhileWriting} accepts
     * @return the error that the client gets in its place, with the exception as its cause
     */
    public static GraphqlErrorException failure(Throwable failure) {
        Throwable original = unwrapped(failure);
        LOG.error("A value could not be written as the type of its field, and the execution failed with it");
        LOG.debug("A value could not be written: {}", original.getMessage(), original);
        return GraphqlErrorException.newErrorException()
                .message(FAILURE_MESSAGE)
                .errorClassification(ErrorType.DataFetchingException)
                .cause(original)
                .build();
    }

    private static GraphQLError withoutValue(ResultPath path, CoercingSerializeException original) {
        return new SerializationError(path, CoercingSerializeException.newCoercingSerializeException()
                .message(MESSAGE)
                .cause(original)
                .sourceLocations(original.getLocations())
                .build());
    }
}
