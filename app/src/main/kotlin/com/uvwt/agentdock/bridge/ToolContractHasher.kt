package com.uvwt.agentdock.bridge

import java.security.MessageDigest
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement

internal object ToolContractHasher {
    fun hash(descriptors: List<ToolDescriptor>): String {
        val encoded = BridgeJson.encodeToJsonElement(
            ListSerializer(ToolDescriptor.serializer()),
            descriptors,
        )
        val canonical = canonicalize(encoded).toString().toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical)
        return "sha256:" + digest.joinToString("") { byte ->
            (byte.toInt() and 0xff).toString(16).padStart(2, '0')
        }
    }

    private fun canonicalize(value: JsonElement): JsonElement =
        when (value) {
            is JsonObject -> JsonObject(
                value.keys.sorted().associateWith { key -> canonicalize(requireNotNull(value[key])) },
            )
            is JsonArray -> JsonArray(value.map(::canonicalize))
            else -> value
        }
}
