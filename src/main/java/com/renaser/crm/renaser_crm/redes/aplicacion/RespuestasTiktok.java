package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Lo que responde la API de TikTok a la consola (specs/007, contracts/redes-tiktok-api.yaml): los esquemas
 * {@code EstadoTiktok}, {@code CuentaTiktok}, {@code Cifras}, {@code ResumenTiktok}, {@code VideoTiktok} y
 * {@code VideosTiktok} del contrato.
 *
 * <p>Un campo nulo no viaja en el JSON ({@code default-property-inclusion: non_null}): es que TikTok no lo dio
 * o que no aplica, y la consola lo pinta «—». Nunca 0 (FR-015). Ninguno lleva un permiso, el secreto de la
 * app, el código de autorización ni el {@code open_id} (FR-003, SC-004).
 */
public final class RespuestasTiktok {

    private RespuestasTiktok() {
    }

    /**
     * {@code GET /api/admin/redes/tiktok/estado}. No llama a TikTok: sale de la configuración y de
     * {@code redes_tiktok_conexion}.
     *
     * @param modo              {@code fake}, {@code tiktok} o {@code apagado}
     * @param app               {@code LISTA} o {@code FALTA}: si se puede hablar con TikTok (real o falso)
     * @param conexion          {@code SIN_CONECTAR}, {@code ACTIVA} o {@code RECONECTAR}
     * @param motivo            por qué hay que reconectar, para la persona
     * @param conectadaPor      el {@code staffUsuario} de quien conectó, sin el prefijo {@code consola:}
     * @param permisos          los concedidos, por su nombre (nunca un permiso de acceso)
     * @param renovacionVenceEn solo si al permiso de renovación le quedan menos de 30 días
     * @param ultimaFoto        el día de la última foto de la cuenta
     */
    public record Estado(String modo, String app, String conexion, String motivo, Cuenta cuenta, String conectadaPor,
                         Instant conectadaEn, List<String> permisos, List<String> faltanPermisos,
                         Instant renovacionVenceEn, LocalDate ultimaFoto) {
    }

    /**
     * La cuenta conectada.
     *
     * @param usuario    {@code username}, sin @
     * @param nombre     {@code display_name}
     * @param foto       {@code avatar_url}: solo en la lectura en vivo, porque caduca
     * @param seguidores los de la lectura o, en el estado, los de la última foto
     */
    public record Cuenta(String usuario, String nombre, String foto, Long seguidores) {
    }

    /** Las cuatro cifras de la cuenta. Una ausente es que TikTok no la dio. */
    public record Cifras(Long seguidores, Long seguidos, Long meGusta, Long videos) {
    }

    /** Los últimos {@code dias} días, de {@code desde} a {@code hasta} (hoy), en días de Lima. */
    public record Periodo(int dias, LocalDate desde, LocalDate hasta) {
    }

    /** Cuánto cambiaron las cifras desde la primera foto del periodo ({@code desdeFecha}) hasta ahora. */
    public record Cambio(LocalDate desdeFecha, Cifras cifras) {
    }

    /** Un día con foto. Los días sin foto no vienen: la gráfica deja el hueco. */
    public record PuntoSerie(LocalDate fecha, long valor) {
    }

    /**
     * {@code GET /api/admin/redes/tiktok/resumen} ({@code ResumenTiktok} del contrato).
     *
     * @param cambio        ausente con menos de dos puntos en el periodo (una foto anterior y ahora)
     * @param datosDesde    la primera foto que existe: desde cuándo hay evolución
     * @param noDisponibles lo que TikTok no da para esta cuenta (FR-015)
     * @param generadoEn    cuándo se leyó de TikTok o, en la copia, cuándo se tomó la foto
     * @param copia         {@code true} si son las cifras de la última foto porque TikTok falló
     */
    public record Resumen(Periodo periodo, Cuenta cuenta, Cifras ahora, Cambio cambio, LocalDate datosDesde,
                         List<PuntoSerie> serieSeguidores, List<String> noDisponibles, Instant generadoEn,
                         boolean copia, String copiaMotivo) {
    }

    /**
     * Un vídeo en Contenido ({@code VideoTiktok} del contrato).
     *
     * @param titulo        texto plano: la consola nunca lo pinta como HTML (FR-011)
     * @param portada       caduca a las 6 horas; ausente en la copia
     * @param vistasGanadas las de ahora menos las de su primera foto del periodo; ausente si no la hay
     * @param enPeriodo     publicado dentro del periodo
     */
    public record Video(String id, String titulo, Instant publicadoEn, Integer duracionS, String enlace,
                        String portada, Long vistas, Long meGusta, Long comentarios, Long compartidos,
                        Long vistasGanadas, boolean enPeriodo) {
    }

    /** {@code GET /api/admin/redes/tiktok/videos} ({@code VideosTiktok} del contrato), de más a menos vistas. */
    public record Videos(Periodo periodo, List<Video> videos, Instant generadoEn, boolean copia, String copiaMotivo) {
    }
}
