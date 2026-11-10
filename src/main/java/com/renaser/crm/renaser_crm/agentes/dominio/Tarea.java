package com.renaser.crm.renaser_crm.agentes.dominio;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Una tarea de agente: «el reporte de este alcance en esta semana». La clave es (tipo, alcance, desde): pedirla otra vez no
 * crea otra.
 *
 * @param alcanceTipo {@code EVENTO} (hoy); {@code PROYECTO} y {@code CUENTA} llegan con la spec 029
 * @param desde       lunes de la semana, fecha de Lima
 * @param hasta       domingo de la semana, fecha de Lima
 * @param motivo      por qué quedó {@code FALLIDA} o {@code PAUSADA_POR_TOPE}, dicho para personas
 * @param regenerar   verdadero desde «Regenerar» hasta que sale una propuesta nueva: no se omite la IA aunque las cifras
 *                    no hayan cambiado
 */
public record Tarea(UUID id, String alcanceTipo, UUID alcanceId, LocalDate desde, LocalDate hasta, EstadoTarea estado,
                    String motivo, int intentos, boolean regenerar, Instant creadaEn, Instant actualizadaEn) {

    public static final String EVENTO = "EVENTO";
    /** Spec 032: el reporte semanal de una marca, con propuestas. {@code alcanceId} es el id de la marca. */
    public static final String MARCA = "MARCA";

    /** Lunes a domingo de la semana que empieza en {@code lunes}. */
    public static LocalDate domingoDe(LocalDate lunes) {
        return lunes.plusDays(6);
    }
}
