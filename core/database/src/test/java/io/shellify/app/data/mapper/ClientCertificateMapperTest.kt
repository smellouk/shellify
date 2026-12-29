package io.shellify.app.data.mapper

import io.shellify.app.data.local.entity.ClientCertificateEntity
import io.shellify.app.domain.model.ClientCertificateChoice
import org.junit.Assert.assertEquals
import org.junit.Test

class ClientCertificateMapperTest {

    private val entity = ClientCertificateEntity(appId = 3, host = "home.example", port = 8443, alias = "laptop")
    private val choice = ClientCertificateChoice(appId = 3, host = "home.example", port = 8443, alias = "laptop")

    @Test
    fun `toDomain maps all fields`() = assertEquals(choice, entity.toDomain())

    @Test
    fun `toEntity maps all fields`() = assertEquals(entity, choice.toEntity())
}
