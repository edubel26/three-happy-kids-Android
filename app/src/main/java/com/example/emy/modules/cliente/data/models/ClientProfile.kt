package com.example.emy.modules.cliente.data.models

import com.google.gson.JsonObject

data class ClientProfile(
    val name: String,
    val email: String,
    val phone: String,
    val address: String,
    val role: String,
    val status: String,
    val photoPath: String?
) {
    companion object {
        fun fromJson(json: JsonObject): ClientProfile = ClientProfile(
            name = json.string("nombre").orEmpty(),
            email = json.string("email", "correo").orEmpty(),
            phone = json.string("telefono").orEmpty(),
            address = json.string("direccion").orEmpty(),
            role = json.string("rol") ?: "Cliente",
            status = json.string("estado") ?: "Activo",
            photoPath = json.string("fotoPerfil", "foto_perfil")
        )

        private fun JsonObject.string(vararg keys: String): String? =
            keys.firstNotNullOfOrNull { key ->
                get(key)?.takeIf { it.isJsonPrimitive && !it.isJsonNull }
                    ?.asString?.takeIf(String::isNotBlank)
            }
    }
}
