package example

import reactor.core.publisher.Mono

class Holder(val name: Mono<String> = Mono.just("name"))
