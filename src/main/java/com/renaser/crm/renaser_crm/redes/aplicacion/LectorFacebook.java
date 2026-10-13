package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Desglose;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Motivo;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Publico;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.TipoFacebook;

/**
 * Lo que el CRM lee de las páginas de Facebook del equipo (specs/008, research R2): un puerto aparte del de
 * Instagram, para que un fallo de Facebook no toque Instagram (FR-020). Solo lectura: ninguna operación
 * publica, responde ni cambia nada en Meta (FR-024).
 *
 * <p>Real ({@code LectorFacebookMeta}) o falso ({@code LectorFacebookFalso}) según
 * {@code renaser.redes.modo}, igual que {@link LectorInstagram}. La historia 3 le añade la ficha
 * ({@link #ficha}) y la 4, el resumen de la página.
 *
 * <p>Las cifras son {@code Long} y pueden ser nulas: nula quiere decir que Meta no la dio, nunca cero
 * (FR-005). La única excepción es {@code compartidos}: Meta no trae {@code shares} cuando nadie compartió la
 * publicación (sondeo V8), así que ausente es 0 (decisión del dueño del 12/10). Los fallos son
 * {@link FalloMeta}, sin ninguna clave en el mensaje.
 */
public interface LectorFacebook {

    /**
     * Las páginas que la clave del usuario del sistema puede leer ({@code me/accounts}), con su foto y si
     * tiene la tarea ANALYZE. Nunca piden ni guardan la clave de una página.
     */
    List<PaginaFacebook> paginas();

    /**
     * Las últimas 25 publicaciones de la página, sin ordenar (la consola las ordena: las más recientes primero, o por espectadores; FR-035).
     *
     * @param conEstadisticas {@code false} si la página no tiene la tarea ANALYZE: no se piden sus
     *                        estadísticas y las cifras de Meta Insights van nulas (las del objeto, como las
     *                        reacciones y los comentarios, sí)
     * @throws FalloMeta si no se pudo leer la página o la clave no sirve
     */
    List<PublicacionFacebook> publicaciones(String paginaId, boolean conEstadisticas);

    /**
     * La ficha de una publicación de la página (historia 3; FR-021 a FR-023; research R9). No rellena
     * {@code paginaNombre}: lo pone el servicio con la lista de páginas, como el {@code usuario} de Instagram.
     *
     * <ul>
     *   <li>Una compartida de otra página ({@code parent_id}) no pide estadísticas: todas sus cifras llevan el
     *       motivo {@code COMPARTIDA} (guardados y seguidores, {@code RED}) y el aviso del mismo nombre
     *       (FR-023).</li>
     *   <li>Sin estadísticas ({@code conEstadisticas} en falso), las cifras de Meta Insights llevan el motivo
     *       {@code PERMISO} y el aviso {@code SIN_PERMISO_ESTADISTICAS}; la vista previa y las cifras del
     *       objeto (comentarios, compartidos, interacciones) sí salen.</li>
     *   <li>«Clics en el enlace» lleva {@code SIN_CONFIRMAR} mientras V3 siga abierta; guardados y seguidores,
     *       siempre {@code RED}.</li>
     * </ul>
     *
     * @param conEstadisticas {@code false} si la página no tiene la tarea ANALYZE (el mismo criterio que
     *                        {@link #publicaciones})
     * @throws PublicacionNoExiste si Meta dice que ya no existe o que la clave no puede leerla (100/33)
     * @throws FalloMeta           si no se pudo leer la publicación o la clave no sirve
     */
    FichaFacebook ficha(String paginaId, String postId, boolean conEstadisticas);

    /**
     * Lo que Meta da de la página para su Resumen (historia 4; FR-027 a FR-034; research R12), <b>sin sumar ni
     * separar los periodos</b>: eso lo hace {@code ResumenesDePagina}, en un solo sitio para el lector real y el
     * falso. Una sola operación, para pedir la clave de la página una vez por resumen.
     *
     * <ul>
     *   <li>Las series diarias van de {@link Rango#desdeAnterior()} a {@link Rango#hasta()}: el periodo y el
     *       anterior en una llamada por grupo, con cada día por el fin que da Meta ({@code end_time}).</li>
     *   <li>Los espectadores ({@code page_total_media_view_unique}) solo si {@code conEspectadores}, y por
     *       semana: el valor de cada día es el de los 7 días que acaban ese día. Nunca se suman días (FR-029).</li>
     *   <li>El público, solo del periodo ({@link Rango#desde()} a {@link Rango#hasta()}); los seguidores por país,
     *       los de hoy, con el motivo {@code SIN_DATO} si Meta responde vacío (sondeo V14).</li>
     *   <li>Un grupo que falla lleva el motivo {@code FALLO_META} con el mensaje de Meta, y el resto sigue.</li>
     *   <li>Sin estadísticas ({@code conEstadisticas} en falso: la página sin ANALYZE) solo se leen los seguidores
     *       de hoy, y las demás piezas van nulas ({@link DatosPagina#soloSeguidores}).</li>
     * </ul>
     *
     * @throws FalloMeta si no se pudo leer la página, ningún grupo respondió o la clave no sirve
     */
    DatosPagina datosPagina(String paginaId, Rango rango, boolean conEspectadores, boolean conEstadisticas);

    // ------------------------------------------------------------------ tipos

    /**
     * Una página de Facebook en el selector (data-model, {@code PaginaFacebook}).
     *
     * @param foto                 URL firmada del CDN de Meta: caduca. Nula si Meta no la da
     * @param puedeVerEstadisticas si la clave tiene la tarea ANALYZE en la página; nulo si Meta no dio
     *                             {@code tasks} (entonces se intenta leer)
     */
    record PaginaFacebook(String paginaId, String nombre, String foto, Boolean puedeVerEstadisticas) {
    }

    /**
     * Una fila de Contenido de una página (data-model, {@code PublicacionFacebook}).
     *
     * @param tipo            del primer adjunto y de {@code status_type} (research R9)
     * @param texto           la primera línea, hasta 120 caracteres, como en Instagram
     * @param compartida      si es una publicación compartida de otra página ({@code parent_id}): sin cifras de
     *                        Meta Insights (FR-023)
     * @param visualizaciones {@code post_media_view}
     * @param espectadores    {@code post_total_media_view_unique}, la entrada {@code lifetime} (sondeo V13)
     * @param compartidos     {@code shares.count}; 0 si Meta no trae {@code shares} (sondeo V8)
     * @param clics           {@code post_clicks}
     */
    record PublicacionFacebook(
            String id,
            TipoFacebook tipo,
            Instant publicadaEn,
            String enlace,
            String texto,
            boolean compartida,
            Long visualizaciones,
            Long espectadores,
            Long reacciones,
            Long comentarios,
            Long compartidos,
            Long clics) {
    }

    // ------------------------------------------------------------------ el resumen de la página (historia 4)

    /**
     * Los tres instantes del resumen: el periodo es {@code (desde, hasta]} y el anterior, de la misma duración,
     * {@code (desdeAnterior, desde]}.
     */
    record Rango(Instant desdeAnterior, Instant desde, Instant hasta) {

        public Rango {
            Objects.requireNonNull(desdeAnterior, "desdeAnterior");
            Objects.requireNonNull(desde, "desde");
            Objects.requireNonNull(hasta, "hasta");
            if (!desdeAnterior.isBefore(desde) || !desde.isBefore(hasta)) {
                throw new IllegalArgumentException("El rango va de desdeAnterior a desde y de desde a hasta.");
            }
        }
    }

    /**
     * Un valor de Meta por su fin ({@code end_time}): el de un día, o el de la semana que acaba ese día.
     *
     * @param valor un número, o las reacciones de ese día por tipo ({@code {}} es un día sin reacciones)
     */
    record Dia<T>(Instant fin, T valor) {

        public Dia {
            Objects.requireNonNull(fin, "fin");
            Objects.requireNonNull(valor, "valor");
        }
    }

    /**
     * Una serie de Meta: sus días, o el motivo por el que no los hay (como {@link Desglose}). Una lista vacía
     * sin motivo quiere decir que Meta respondió sin ningún día.
     */
    record Serie<T>(List<Dia<T>> dias, Motivo motivo, String detalle) {

        public Serie {
            dias = dias == null ? List.of() : List.copyOf(dias);
            if (motivo != null && !dias.isEmpty()) {
                throw new IllegalArgumentException("Una serie lleva sus días o un motivo, no los dos.");
            }
            if (detalle != null && motivo == null) {
                throw new IllegalArgumentException("El detalle explica un motivo: sin motivo no hay detalle.");
            }
        }

        public static <T> Serie<T> de(List<Dia<T>> dias) {
            return new Serie<>(dias, null, null);
        }

        public static <T> Serie<T> noDisponible(Motivo motivo, String detalle) {
            return new Serie<>(List.of(), Objects.requireNonNull(motivo, "motivo"), detalle);
        }
    }

    /**
     * Lo que Meta da de una página para su Resumen (research R12), en bruto.
     *
     * @param seguidores         {@code followers_count}, el total de hoy; nulo si Meta no lo dio
     * @param visualizaciones    {@code page_media_view}, por día
     * @param interacciones      {@code page_post_engagements}, por día
     * @param visitas            {@code page_views_total}, por día
     * @param reproducciones3s   {@code page_video_views}, por día
     * @param tiempoVideo        {@code page_video_view_time}, por día, en milisegundos
     * @param clicsAcciones      {@code page_total_actions}, por día
     * @param seguidoresGanados  {@code page_daily_follows_unique}, por día
     * @param seguidoresPerdidos {@code page_daily_unfollows_unique}, por día
     * @param espectadoresSemana {@code page_total_media_view_unique} con {@code period=week}; nula si no se pidió
     * @param reacciones         {@code page_actions_post_reactions_total}, por día y por tipo
     * @param publico            {@code page_media_view} por {@code is_from_followers} y por {@code is_from_ads}, del
     *                           periodo
     * @param seguidoresPorPais  {@code page_follows_country}, todos, de mayor a menor
     */
    record DatosPagina(
            Long seguidores,
            Serie<Long> visualizaciones,
            Serie<Long> interacciones,
            Serie<Long> visitas,
            Serie<Long> reproducciones3s,
            Serie<Long> tiempoVideo,
            Serie<Long> clicsAcciones,
            Serie<Long> seguidoresGanados,
            Serie<Long> seguidoresPerdidos,
            Serie<Long> espectadoresSemana,
            Serie<Map<String, Long>> reacciones,
            Publico publico,
            Desglose seguidoresPorPais) {

        /** La página sin ANALYZE: solo los seguidores de hoy; las estadísticas no se pidieron. */
        public static DatosPagina soloSeguidores(Long seguidores) {
            return new DatosPagina(seguidores, null, null, null, null, null, null, null, null, null, null, null, null);
        }

        /** Si se pidieron las estadísticas (la página tiene ANALYZE). */
        public boolean conEstadisticas() {
            return visualizaciones != null;
        }
    }
}
