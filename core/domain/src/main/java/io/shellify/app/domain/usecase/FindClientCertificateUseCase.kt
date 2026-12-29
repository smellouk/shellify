package io.shellify.app.domain.usecase

import io.shellify.app.domain.model.ClientCertificateChoice
import io.shellify.app.domain.repository.ClientCertificateRepository

class FindClientCertificateUseCase(private val repo: ClientCertificateRepository) {
    suspend operator fun invoke(appId: Long, host: String, port: Int): ClientCertificateChoice? = repo.find(appId, host, port)
}
