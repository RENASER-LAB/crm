package com.renaser.crm.renaser_crm.api.dto;

import java.util.List;

/**
 * El bloque «Canales conectados» del panel (specs/004, contracts/openapi-crm.yaml): el estado real
 * de WhatsApp y los demás canales como «Próximamente». Ningún canal finge estar conectado.
 */
public record PanelCanales(List<EstadoDeCanal> canales) {

    public enum Canal { WHATSAPP, FACEBOOK, INSTAGRAM, TIKTOK, LLAMADAS }

    public enum Estado { CONECTADO, PRUEBA, SIN_CONECTAR, PROXIMAMENTE }

    public record EstadoDeCanal(Canal canal, Estado estado) {
    }

    /**
     * Lo decide la configuración, no una llamada a Meta: el proveedor {@code meta} con su número es
     * {@code CONECTADO}; sin número, {@code SIN_CONECTAR}; el {@code fake} de desarrollo, {@code PRUEBA}.
     * El resto de canales no existe todavía en el CRM.
     *
     * @param proveedor     {@code renaser.canal.proveedor} ({@code fake} o {@code meta})
     * @param phoneNumberId {@code renaser.meta.phone-number-id}; vacío si no está puesto
     */
    public static PanelCanales de(String proveedor, String phoneNumberId) {
        Estado whatsapp;
        if ("meta".equalsIgnoreCase(proveedor == null ? "" : proveedor.strip())) {
            whatsapp = phoneNumberId == null || phoneNumberId.isBlank() ? Estado.SIN_CONECTAR : Estado.CONECTADO;
        } else {
            whatsapp = Estado.PRUEBA;
        }
        return new PanelCanales(List.of(
                new EstadoDeCanal(Canal.WHATSAPP, whatsapp),
                new EstadoDeCanal(Canal.FACEBOOK, Estado.PROXIMAMENTE),
                new EstadoDeCanal(Canal.INSTAGRAM, Estado.PROXIMAMENTE),
                new EstadoDeCanal(Canal.TIKTOK, Estado.PROXIMAMENTE),
                new EstadoDeCanal(Canal.LLAMADAS, Estado.PROXIMAMENTE)));
    }
}
