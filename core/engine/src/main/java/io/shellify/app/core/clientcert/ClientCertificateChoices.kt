package io.shellify.app.core.clientcert

import io.shellify.app.domain.model.ClientCertificateChoice
import io.shellify.app.domain.usecase.ClearClientCertificatesUseCase
import io.shellify.app.domain.usecase.DeleteClientCertificateUseCase
import io.shellify.app.domain.usecase.FindClientCertificateUseCase
import io.shellify.app.domain.usecase.GetClientCertificatesUseCase
import io.shellify.app.domain.usecase.SaveClientCertificateUseCase

/** The use cases for the choices that are remembered. */
class ClientCertificateChoices(
    val get: GetClientCertificatesUseCase,
    val find: FindClientCertificateUseCase,
    val save: SaveClientCertificateUseCase,
    val delete: DeleteClientCertificateUseCase,
    val clear: ClearClientCertificatesUseCase,
)

internal fun ClientCertificateSite.choice(appId: Long, alias: String) =
    ClientCertificateChoice(appId = appId, host = host, port = port ?: ClientCertificateChoice.UNKNOWN_PORT, alias = alias)
