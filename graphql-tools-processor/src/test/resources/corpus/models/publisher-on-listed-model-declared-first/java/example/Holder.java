package example;

import reactor.core.publisher.Mono;

public class Holder {

    public Mono<String> getName() {
        return Mono.just("name");
    }

}
