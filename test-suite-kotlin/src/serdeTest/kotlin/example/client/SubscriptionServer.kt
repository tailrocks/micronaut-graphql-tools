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
package example.client

import io.micronaut.http.HttpRequest
import io.micronaut.serde.ObjectMapper
import io.micronaut.websocket.CloseReason
import io.micronaut.websocket.WebSocketSession
import io.micronaut.websocket.annotation.OnClose
import io.micronaut.websocket.annotation.OnMessage
import io.micronaut.websocket.annotation.OnOpen
import io.micronaut.websocket.annotation.ServerWebSocket
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A synthetic server of the graphql-transport-ws protocol. The token of the connection_init payload decides what it does: `secret`
 * authenticates, `silent` never acknowledges, `expired` closes with 4401, and any other token or none closes with 4403. A
 * subscription streams up to the number of ticks in its `count` variable (three by default) and completes, unless its variable `hang` is true.
 * It records what each connection sent and how it closed, by connection: a test finds its connection by the variable `label` of its
 * subscription.
 */
@ServerWebSocket(value = "/subscriptions", subprotocols = "graphql-transport-ws")
class SubscriptionServer(private val mapper: ObjectMapper) {

    @OnOpen
    fun onOpen(session: WebSocketSession, request: HttpRequest<*>) {
        sessions.computeIfAbsent(session.id) { Connection() }.headers =
            request.headers.asMap().entries.associate { (name, values) -> name.lowercase(Locale.ROOT) to values.joinToString(",") }
    }

    @OnMessage
    @Suppress("UNCHECKED_CAST")
    fun onMessage(message: String, session: WebSocketSession) {
        val connection = sessions.computeIfAbsent(session.id) { Connection() }
        connection.received.add(message)
        val root = mapper.readValue(message, Map::class.java) as Map<String, Any?>
        val payload = root["payload"] as Map<String, Any?>?
        when (root["type"]) {
            "connection_init" -> when (payload?.get("token")?.toString() ?: "") {
                "secret" -> session.sendSync("{\"type\":\"connection_ack\"}")
                "silent" -> {}
                "expired" -> session.close(CloseReason(4401, "Unauthorized"))
                else -> session.close(CloseReason(4403, "Forbidden"))
            }
            "subscribe" -> {
                val variables = payload!!["variables"] as Map<String, Any?>?
                variables?.get("label")?.let { labels[it.toString()] = connection }
                val count = (variables?.get("count") as? Number)?.toInt() ?: 3
                for (i in 1..count) {
                    session.sendSync("{\"id\":\"${root["id"]}\",\"type\":\"next\",\"payload\":{\"data\":{\"ticks\":$i}}}")
                }
                if (variables?.get("hang") != true) {
                    session.sendSync("{\"id\":\"${root["id"]}\",\"type\":\"complete\"}")
                }
            }
        }
    }

    @OnClose
    fun onClose(reason: CloseReason, session: WebSocketSession) {
        sessions[session.id]?.closed?.complete(reason.code)
    }

    /**
     * A server that speaks the legacy subprotocol.
     */
    @ServerWebSocket(value = "/legacy-subscriptions", subprotocols = "graphql-ws")
    class Legacy {

        @OnMessage
        fun onMessage(message: String) {
        }
    }

    /**
     * A server of the graphql-transport-ws protocol that accepts every connection and streams the number of ticks in the `count`
     * variable of a subscription (three by default) before it completes.
     */
    @ServerWebSocket(value = "/open-subscriptions", subprotocols = "graphql-transport-ws")
    class Open(private val mapper: ObjectMapper) {

        @OnMessage
        @Suppress("UNCHECKED_CAST")
        fun onMessage(message: String, session: WebSocketSession) {
            val root = mapper.readValue(message, Map::class.java) as Map<String, Any?>
            when (root["type"]) {
                "connection_init" -> session.sendSync("{\"type\":\"connection_ack\"}")
                "subscribe" -> {
                    val variables = (root["payload"] as Map<String, Any?>)["variables"] as Map<String, Any?>?
                    val count = (variables?.get("count") as? Number)?.toInt() ?: 3
                    for (i in 1..count) {
                        session.sendSync("{\"id\":\"${root["id"]}\",\"type\":\"next\",\"payload\":{\"data\":{\"ticks\":$i}}}")
                    }
                    session.sendSync("{\"id\":\"${root["id"]}\",\"type\":\"complete\"}")
                }
            }
        }
    }

    /**
     * What one connection sent and how it ended.
     */
    class Connection {
        val received = CopyOnWriteArrayList<String>()
        val closed = CompletableFuture<Int>()

        @Volatile
        var headers: Map<String, String> = emptyMap()
    }

    companion object {
        private val sessions = ConcurrentHashMap<String, Connection>()
        private val labels = ConcurrentHashMap<String, Connection>()

        fun connection(label: String): Connection = labels[label] ?: throw AssertionError("No connection subscribed with the label $label")
    }
}
