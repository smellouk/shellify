package io.shellify.app.domain.usecase

import io.shellify.app.domain.model.ClientCertificateChoice
import io.shellify.app.domain.repository.ClientCertificateRepository

class DeleteClientCertificateUseCase(private val repo: ClientCertificateRepository) {
    suspend operator fun invoke(choice: ClientCertificateChoice) = repo.delete(choice.appId, choice.host, choice.port)
}
