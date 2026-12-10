package com.renaser.crm.renaser_crm.invitaciones.web;

import com.renaser.crm.renaser_crm.invitaciones.aplicacion.ConsultarInvitaciones.Panel;

/**
 * Lo que contesta {@code /api/admin/eventos/{id}/invitaciones}. {@code numero} es el visible por el que sale (nulo = el
 * principal); {@code publico}, cuántas personas pueden recibir la invitación ahora.
 */
public record InvitacionesResponse(boolean puedeInvitar, String razon, String numero, int publico, String previa,
                                   Resumen resumen) {

    public record Resumen(int enviadas, int yaConversaban, int fuera, int dijeronSi, int pendientes) {
    }

    static InvitacionesResponse de(Panel p) {
        var r = p.resumen();
        return new InvitacionesResponse(p.puedeInvitar(), p.razon(), p.numero(), p.publico(), p.previa(),
                new Resumen(r.enviadas(), r.yaConversaban(), r.fuera(), r.dijeronSi(), r.pendientes()));
    }
}
