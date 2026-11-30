package com.example.emy.modules.cliente.data.models

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Test

class ClientProfileTest {
    @Test
    fun mapsTheProfileReturnedByTheMeEndpoint() {
        val json = JsonParser().parse(
            """{"nombre":"Ana Pérez","email":"ana@example.com","telefono":"3001234567","fotoPerfil":"/media/usuarios/ana.png","rol":"Cliente","estado":"Activo"}"""
        ).asJsonObject

        val profile = ClientProfile.fromJson(json)

        assertEquals("Ana Pérez", profile.name)
        assertEquals("ana@example.com", profile.email)
        assertEquals("3001234567", profile.phone)
        assertEquals("", profile.address)
        assertEquals("Cliente", profile.role)
        assertEquals("Activo", profile.status)
        assertEquals("/media/usuarios/ana.png", profile.photoPath)
    }

    @Test
    fun supportsTheAlternativeEmailAndPhotoKeys() {
        val json = JsonParser().parse(
            """{"nombre":"Ana","correo":"ana@example.com","foto_perfil":"/media/usuarios/ana.png"}"""
        ).asJsonObject

        val profile = ClientProfile.fromJson(json)

        assertEquals("ana@example.com", profile.email)
        assertEquals("/media/usuarios/ana.png", profile.photoPath)
    }
}
