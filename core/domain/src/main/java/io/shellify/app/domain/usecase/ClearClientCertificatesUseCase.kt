package io.shellify.app.domain.usecase

import io.shellify.app.domain.repository.ClientCertificateRepository

class ClearClientCertificatesUseCase(private val repo: ClientCertificateRepository) {
    suspend operator fun invoke(appId: Long) = repo.deleteByApp(appId)
}
