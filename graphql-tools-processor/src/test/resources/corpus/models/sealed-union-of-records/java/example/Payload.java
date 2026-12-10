package example;

public sealed interface Payload permits Receipt, Failure {
}
