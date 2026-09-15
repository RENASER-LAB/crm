package com.renaser.crm.renaser_crm.api.dto;

import com.renaser.crm.renaser_crm.shared.dto.CodigoError;

/** {@code ErrorCode} del OpenAPI: cuerpo de los {@code 422} del intake. */
public record ErrorCodeResponse(CodigoError code, String message) {
}
