package com.example.caller

import com.example.codec.Rgb
import com.example.options.model.Item
import com.example.options.model.ItemItem
import com.example.options.model.ItemVariables
import io.micronaut.graphql.tools.client.InputValue
import io.micronaut.graphql.tools.client.OperationDescriptor
import io.micronaut.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

object KotlinOptionsCaller {

    @JvmStatic
    fun item(mapper: JsonMapper, url: String, color: Rgb, blob: Any, colors: List<Rgb>): ItemItem =
        send(mapper, url, Item(ItemVariables(color, InputValue.of(blob), InputValue.of(colors))))

    private fun <V : Any, R : Any> send(mapper: JsonMapper, url: String, operation: OperationDescriptor<V, R>): R {
        val request = HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(operation.encodeRequest(mapper))).build()
        val reply = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
        return operation.decodeResponse(mapper, reply.body()).dataOrThrow()!!
    }
}
