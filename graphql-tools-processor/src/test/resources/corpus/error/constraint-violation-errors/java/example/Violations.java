package example;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;

final class Violations {

    private Violations() {
    }

    static ConstraintViolation<?> violation(String message, List<Path.Node> nodes) {
        Path path = proxy(Path.class, Map.of("iterator", () -> nodes.iterator()));
        return proxy(ConstraintViolation.class, Map.of("getMessage", () -> message, "getPropertyPath", () -> path));
    }

    static Path.Node node(String name, ElementKind kind) {
        return node(name, kind, false, null);
    }

    static Path.Node element(String name, int index) {
        return node(name, ElementKind.CONTAINER_ELEMENT, true, index);
    }

    private static Path.Node node(String name, ElementKind kind, boolean inIterable, Integer index) {
        return proxy(Path.Node.class, Map.of("getName", () -> name, "getKind", () -> kind, "isInIterable", () -> inIterable,
                "getIndex", () -> index));
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<?> type, Map<String, java.util.function.Supplier<Object>> answers) {
        InvocationHandler handler = (proxy, method, args) -> {
            java.util.function.Supplier<Object> answer = answers.get(method.getName());
            if (answer != null) {
                return answer.get();
            }
            return switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                case "toString" -> type.getSimpleName();
                default -> null;
            };
        };
        return (T) Proxy.newProxyInstance(Violations.class.getClassLoader(), new Class<?>[] {type}, handler);
    }

}
