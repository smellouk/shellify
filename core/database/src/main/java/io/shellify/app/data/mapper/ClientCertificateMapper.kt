package io.shellify.app.data.mapper

import io.shellify.app.data.local.entity.ClientCertificateEntity
import io.shellify.app.domain.model.ClientCertificateChoice

fun ClientCertificateEntity.toDomain(): ClientCertificateChoice =
    ClientCertificateChoice(appId = appId, host = host, port = port, alias = alias)

fun ClientCertificateChoice.toEntity(): ClientCertificateEntity =
    ClientCertificateEntity(appId = appId, host = host, port = port, alias = alias)
