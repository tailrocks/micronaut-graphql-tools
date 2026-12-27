package com.example.caller

import com.example.first.model.Echo
import com.example.first.model.EchoEcho
import com.example.first.model.EchoVariables
import com.example.first.model.ReadingInput
import com.example.first.model.Store
import com.example.first.model.StoreStore
import com.example.first.model.StoreVariables
import io.micronaut.graphql.tools.client.InputValue
import io.micronaut.graphql.tools.client.OperationDescriptor
import io.micronaut.json.JsonMapper
import java.math.BigDecimal
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant
import java.time.YearMonth

object KotlinScalarCaller {

    @JvmStatic
    fun echo(mapper: JsonMapper, url: String, month: YearMonth, amount: BigDecimal, big: Long, moment: Instant, months: List<YearMonth>): EchoEcho =
        send(mapper, url, Echo(EchoVariables(month, amount, big, moment, InputValue.of(months))))

    @JvmStatic
    fun store(mapper: JsonMapper, url: String, month: YearMonth, big: Long): StoreStore =
        send(mapper, url, Store(StoreVariables(ReadingInput(InputValue.of(month), InputValue.of(big), InputValue.omitted()))))

    private fun <V : Any, R : Any> send(mapper: JsonMapper, url: String, operation: OperationDescriptor<V, R>): R {
        val request = HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(operation.encodeRequest(mapper))).build()
        val reply = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
        return operation.decodeResponse(mapper, reply.body()).dataOrThrow()!!
    }
}
