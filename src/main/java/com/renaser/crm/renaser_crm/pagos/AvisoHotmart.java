package com.renaser.crm.renaser_crm.pagos;

import java.math.BigDecimal;
import java.time.Instant;

import tools.jackson.databind.JsonNode;

/**
 * Lo que el CRM usa de un aviso de compra de Hotmart (webhook versión 2.0.0). El resto del cuerpo
 * (documento, dirección, comisiones) se descarta aquí mismo y no se guarda.
 *
 * @param id          id de la notificación: Hotmart reintenta con el mismo, así que deduplica
 * @param aviso       {@code PURCHASE_APPROVED}, {@code PURCHASE_REFUNDED}…
 * @param creadoEn    cuándo creó Hotmart el aviso ({@code creation_date}, en milisegundos)
 * @param transaccion {@code data.purchase.transaction}: identifica la compra
 * @param telefono    {@code data.buyer.checkout_phone}, sin normalizar
 * @param codigoPais  {@code data.buyer.checkout_phone_code}, si viene ("51")
 * @param src         {@code data.purchase.origin.src}: el slug del evento que pone la landing
 * @param sck         {@code data.purchase.origin.sck}: página y campaña de la landing
 */
public record AvisoHotmart(
        String id,
        String aviso,
        Instant creadoEn,
        String transaccion,
        String productoId,
        String oferta,
        BigDecimal monto,
        String moneda,
        String nombre,
        String email,
        String telefono,
        String codigoPais,
        String src,
        String sck) {

    /** Lee el cuerpo del webhook. Los campos que faltan quedan en {@code null}. */
    public static AvisoHotmart desde(JsonNode raiz) {
        JsonNode datos = raiz.path("data");
        JsonNode compra = datos.path("purchase");
        JsonNode comprador = datos.path("buyer");
        JsonNode precio = compra.path("price").isObject() ? compra.path("price") : compra.path("full_price");
        JsonNode origen = compra.path("origin");
        long creado = raiz.path("creation_date").asLong(0);
        return new AvisoHotmart(
                texto(raiz.path("id")),
                texto(raiz.path("event")),
                creado > 0 ? Instant.ofEpochMilli(creado) : null,
                texto(compra.path("transaction")),
                texto(datos.path("product").path("id")),
                texto(compra.path("offer").path("code")),
                precio.path("value").isNumber() ? precio.path("value").decimalValue() : null,
                texto(precio.path("currency_value")),
                texto(comprador.path("name")),
                texto(comprador.path("email")),
                texto(comprador.path("checkout_phone")),
                texto(comprador.path("checkout_phone_code")),
                texto(origen.path("src")),
                texto(origen.path("sck")));
    }

    private static String texto(JsonNode nodo) {
        if (nodo == null || nodo.isMissingNode() || nodo.isNull()) {
            return null;
        }
        String valor = nodo.isNumber() ? nodo.numberValue().toString() : nodo.asString("");
        return valor.isBlank() ? null : valor.trim();
    }
}
