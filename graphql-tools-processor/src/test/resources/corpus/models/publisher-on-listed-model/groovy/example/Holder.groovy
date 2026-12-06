package example

import reactor.core.publisher.Mono

class Holder {

    Mono<String> name = Mono.just("name")

}
