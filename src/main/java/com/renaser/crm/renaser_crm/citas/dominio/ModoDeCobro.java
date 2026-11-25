package com.renaser.crm.renaser_crm.citas.dominio;

/**
 * Cómo se cobra la cita de una agenda (spec 040): {@code SIN_COBRO} (por defecto), {@code PAGAR_ANTES_DE_ELEGIR} (la persona paga y recién elige
 * horario) o {@code RESERVAR_Y_PAGAR} (reserva y se le pide el pago antes de la cita). Los medios de pago son los de la campaña que la agenda
 * indica ({@code cobro_campana_id}); el cobro en sí reutiliza el flujo de pagos que ya existe.
 */
public enum ModoDeCobro { SIN_COBRO, PAGAR_ANTES_DE_ELEGIR, RESERVAR_Y_PAGAR }
