package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Lo que el CRM lee de las cuentas de Instagram del equipo (specs/006, research R2). Solo lectura: no
 * hay ninguna operación que publique, responda o cambie algo en Meta (FR-006).
 *
 * <p>Cada operación es la traducción de una función de {@code instagram.mjs} del tablero de partida.
 * Real ({@code LectorInstagramMeta}) o falso ({@code LectorInstagramFalso}) según
 * {@code renaser.redes.modo}.
 *
 * <p>Las cifras son {@code Long} o {@code Double} y pueden ser nulas: nula quiere decir que Meta no la
 * dio, nunca cero (FR-012). Los fallos son {@link FalloMeta}, sin la clave en el mensaje.
 */
public interface LectorInstagram {

    /** Las cuentas profesionales de Instagram que la clave puede leer, con su página de Facebook. */
    List<CuentaInstagram> cuentas();

    /** Si hay clave, si vale y si vence. No lanza {@link FalloMeta.SinClave}: lo dice el estado. */
    EstadoClave estadoClave();

    Perfil perfil(String igId);

    /** Los 13 totales del periodo [desde, hasta). */
    Totales totales(String igId, Instant desde, Instant hasta);

    /** Alcance por tipo de contenido (REEL, POST, CAROUSEL_CONTAINER, STORY, AD…), de mayor a menor. */
    List<AlcanceFormato> alcancePorFormato(String igId, Instant desde, Instant hasta);

    /** Alcance por día del periodo. */
    List<PuntoSerie> serieAlcance(String igId, Instant desde, Instant hasta);

    /** Seguidores que llegaron y se fueron. Vacío si Meta no lo da: con menos de 100 seguidores, nunca. */
    Optional<CrecimientoSeguidores> crecimientoSeguidores(String igId, Instant desde, Instant hasta);

    /** Las últimas 25 publicaciones, con sus métricas si Meta las tiene. */
    List<Publicacion> publicaciones(String igId);

    /** Conversaciones por mensaje directo con actividad desde {@code desde}. No lanza: si falla, lo dice. */
    Conversaciones conversaciones(String paginaId, Instant desde);

    /**
     * La ficha de una publicación (specs/008, historia 1; research R6 y R7): el objeto, para la vista
     * previa, y sus cifras por grupos. Lo que Meta no da para ese tipo, o no dio, lleva su motivo, nunca un
     * 0 (FR-005). Un grupo que falla deja sus cifras con {@code FALLO_META} y no tumba la ficha.
     *
     * <p>No rellena {@code usuario}: lo pone el servicio con la cuenta de la lista.
     *
     * @throws PublicacionNoExiste                                     si Meta dice que ya no existe o que la
     *                                                                 clave ya no puede leerla (100/33)
     * @throws com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException si la publicación es de otra
     *                                                                 cuenta ({@code owner} distinto)
     * @throws FalloMeta                                               si falla la lectura del objeto, o la
     *                                                                 clave no sirve
     */
    FichaPublicacion.FichaInstagram ficha(String igId, String mediaId);

    // ------------------------------------------------------------------ tipos

    record CuentaInstagram(String igId, String paginaId, String paginaNombre, String usuario, Long seguidores) {
    }

    enum Clave { FALTA, VALIDA, TEMPORAL, INVALIDA }

    /**
     * @param venceEn  solo si es {@link Clave#TEMPORAL}
     * @param permisos los nombres de los permisos de la clave, de {@code data.scopes} de {@code debug_token}
     *                 (specs/008, research R5). Nulo si no se sabe: falta la clave, no vale o Meta no los dio.
     *                 Nunca la clave
     */
    record EstadoClave(Clave clave, Instant venceEn, List<String> permisos) {

        public EstadoClave {
            permisos = permisos == null ? null : List.copyOf(permisos);
        }

        public static EstadoClave falta() {
            return new EstadoClave(Clave.FALTA, null, null);
        }
    }

    /** @param foto URL firmada del CDN de Meta; caduca */
    record Perfil(String usuario, String nombre, Long seguidores, Long publicaciones, String foto) {
    }

    /** Los 13 de {@code TOTAL_METRICS} de {@code instagram.mjs}, con nombres en español. */
    record Totales(
            Long alcance,
            Long visualizaciones,
            Long cuentasQueInteractuaron,
            Long interacciones,
            Long visitasPerfil,
            Long toquesEnlaces,
            Long clicsSitio,
            Long meGusta,
            Long comentarios,
            Long guardados,
            Long compartidos,
            Long respuestas,
            Long reposts) {
    }

    record AlcanceFormato(String tipo, long valor) {
    }

    record PuntoSerie(LocalDate fecha, long valor) {
    }

    record CrecimientoSeguidores(long nuevos, long seFueron, long neto, List<PuntoSerie> nuevosPorDia) {
    }

    enum TipoPublicacion { REEL, CARRUSEL, VIDEO, POST }

    /**
     * @param texto          la primera línea, hasta 120 caracteres
     * @param segundosMedios tiempo medio de visualización, solo en reels
     */
    record Publicacion(
            String id,
            String texto,
            TipoPublicacion tipo,
            Instant publicadaEn,
            String enlace,
            Long alcance,
            Long visualizaciones,
            Long guardados,
            Long compartidos,
            Long meGusta,
            Long comentarios,
            Long interacciones,
            Double segundosMedios) {
    }

    /** @param motivo por qué no hay cantidad, si no la hay */
    record Conversaciones(Long cantidad, String motivo) {
    }
}
