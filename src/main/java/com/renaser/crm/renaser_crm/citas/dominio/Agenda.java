package com.renaser.crm.renaser_crm.citas.dominio;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Una agenda de citas uno a uno de una marca. {@code plantillas} guarda el <b>nombre</b> de la plantilla Meta de cada aviso
 * ({@link TipoDeAviso#clave()}) y {@code textos} el texto libre de la {@code confirmacion} y de {@code reagendar}: ningún nombre ni texto de
 * marca vive en el código.
 *
 * @param cuentaId   el número del bot por el que escribe (debe ser de la marca); sin número la agenda no se ofrece
 * @param eventoId   evento ligado: al agendar se marca la etapa «Cita» de la persona en él; nulo = no se marca nada
 * @param googleCalendarioId nulo = sin Google Calendar
 * @param agenteSoloTrasEvento spec 041: el agente solo ofrece cita a quien ya asistió a un evento de la marca (por defecto sí); el chat de la 040 no lo mira
 */
public record Agenda(UUID id, UUID marcaId, UUID eventoId, String nombre, String responsable, int duracionMin,
                     String enlaceVideollamada, UUID cuentaId, String zona, int anticipacionHoras, int diasAdelante,
                     int avisoLargoMin, int avisoCortoMin, String textoPreparacion, Integer preparacionMinAntes,
                     List<String> frases, Map<String, String> plantillas, Map<String, String> textos, ModoDeCobro cobroModo,
                     java.math.BigDecimal precio, UUID cobroCampanaId, String googleCalendarioId, boolean activa, Instant archivadaEn, Instant creadaEn,
                     Instant actualizadaEn, boolean agenteSoloTrasEvento) {

    /** Spec 041: sin el ajuste del agente, la agenda lo pide («solo tras el evento»), que es el valor por defecto. */
    public Agenda(UUID id, UUID marcaId, UUID eventoId, String nombre, String responsable, int duracionMin, String enlaceVideollamada, UUID cuentaId,
                  String zona, int anticipacionHoras, int diasAdelante, int avisoLargoMin, int avisoCortoMin, String textoPreparacion,
                  Integer preparacionMinAntes, List<String> frases, Map<String, String> plantillas, Map<String, String> textos,
                  ModoDeCobro cobroModo, java.math.BigDecimal precio, UUID cobroCampanaId, String googleCalendarioId, boolean activa,
                  Instant archivadaEn, Instant creadaEn, Instant actualizadaEn) {
        this(id, marcaId, eventoId, nombre, responsable, duracionMin, enlaceVideollamada, cuentaId, zona, anticipacionHoras, diasAdelante,
                avisoLargoMin, avisoCortoMin, textoPreparacion, preparacionMinAntes, frases, plantillas, textos, cobroModo, precio, cobroCampanaId,
                googleCalendarioId, activa, archivadaEn, creadaEn, actualizadaEn, true);
    }

    public static final int AVISO_LARGO_POR_DEFECTO = 1440;
    public static final int AVISO_CORTO_POR_DEFECTO = 60;
    public static final String ZONA_POR_DEFECTO = "America/Lima";

    public ZoneId zonaId() {
        return ZoneId.of(zona);
    }

    public boolean archivada() {
        return archivadaEn != null;
    }

    public boolean conGoogle() {
        return googleCalendarioId != null && !googleCalendarioId.isBlank();
    }

    public String plantilla(TipoDeAviso tipo) {
        String nombre = plantillas.get(tipo.clave());
        return nombre == null || nombre.isBlank() ? null : nombre;
    }

    public Agenda activada(boolean valor, Instant ahora) {
        return new Agenda(id, marcaId, eventoId, nombre, responsable, duracionMin, enlaceVideollamada, cuentaId, zona,
                anticipacionHoras, diasAdelante, avisoLargoMin, avisoCortoMin, textoPreparacion, preparacionMinAntes, frases,
                plantillas, textos, cobroModo, precio, cobroCampanaId, googleCalendarioId, valor, archivadaEn, creadaEn, ahora, agenteSoloTrasEvento);
    }

    public Agenda archivadaEl(Instant ahora) {
        return new Agenda(id, marcaId, eventoId, nombre, responsable, duracionMin, enlaceVideollamada, cuentaId, zona,
                anticipacionHoras, diasAdelante, avisoLargoMin, avisoCortoMin, textoPreparacion, preparacionMinAntes, frases,
                plantillas, textos, cobroModo, precio, cobroCampanaId, googleCalendarioId, false, ahora, creadaEn, ahora, agenteSoloTrasEvento);
    }
}
