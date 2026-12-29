package io.shellify.app.domain.usecase

import io.shellify.app.domain.model.ClientCertificateChoice
import io.shellify.app.domain.repository.ClientCertificateRepository
import kotlinx.coroutines.flow.Flow

class GetClientCertificatesUseCase(private val repo: ClientCertificateRepository) {
    operator fun invoke(appId: Long): Flow<List<ClientCertificateChoice>> = repo.getByApp(appId)
}
