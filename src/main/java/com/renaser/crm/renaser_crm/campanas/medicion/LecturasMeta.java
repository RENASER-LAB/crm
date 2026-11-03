package com.renaser.crm.renaser_crm.campanas.medicion;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.shared.JdbcFechas;


/**
 * Lo que registró Meta (specs/025): lee de la Graph API cuántas veces llegó cada etapa a cada Pixel, por hora, y lo
 * guarda ({@code meta_pixel_conteo}), con el estado de cada lectura ({@code meta_pixel_lectura}).
 *
 * <ul>
 *   <li>Qué Pixel se leen: los configurados o activos en las landings subidas con medición, y el de cada landing del
 *       generador publicada con el Pixel real. Las de prueba y las publicadas antes de esta spec no se leen.</li>
 *   <li>Desde cuándo: en la primera lectura, los 7 días que Meta permite; después, desde la última hora leída menos
 *       tres, porque Meta corrige las horas recientes. Una hora releída con otro conteo se actualiza.</li>
 *   <li>Una lectura del mismo Pixel a la vez: {@code leyendo_hasta} hace de cerrojo y la segunda se descarta. «Actualizar
 *       ahora» no vuelve a leer un Pixel leído hace menos de 60 s.</li>
 * </ul>
 */
@Service
public class LecturasMeta {

    private static final Logger log = LoggerFactory.getLogger(LecturasMeta.class);
    /** «Actualizar ahora» no lee otra vez un Pixel leído hace menos que esto. */
    public static final Duration ESPERA_MANUAL = Duration.ofSeconds(60);
    private static final Duration CERROJO = Duration.ofMinutes(5);
    private static final Duration RELECTURA = Duration.ofHours(3);
    private static final Duration CACHE_LISTA = Duration.ofMinutes(5);

    public static final String OK = "OK";
    public static final String SIN_LEER = "SIN_LEER";

    /** El estado de lectura de un Pixel. {@code desde}: la primera lectura menos 7 días (desde cuándo hay datos). */
    public record EstadoPixel(String pixelId, String nombre, String resultado, Instant ultimaLectura, Instant ultimaOk,
                              Instant desde) {
    }

    /** La lista de Pixel de la cuenta del CRM para el selector. {@code estado}: {@code OK} o el motivo del fallo. */
    public record ListaPixeles(String estado, List<GraphPixeles.PixelVisto> pixeles) {
    }

    private final GraphPixeles graph;
    private final MetaAnunciosProperties propiedades;
    private final VarianteRepository variantes;
    private final MedicionVariantes medicion;
    private final JdbcClient jdbc;
    private final Clock reloj;
    private volatile ListaPixeles lista;
    private volatile Instant listaEn = Instant.EPOCH;

    public LecturasMeta(GraphPixeles graph, MetaAnunciosProperties propiedades, VarianteRepository variantes,
                        MedicionVariantes medicion, JdbcClient jdbc, Clock reloj) {
        this.graph = graph;
        this.propiedades = propiedades;
        this.variantes = variantes;
        this.medicion = medicion;
        this.jdbc = jdbc;
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ qué leer

    /** Los Pixel de todas las landings activas que se comparan con Meta. */
    public Set<String> pixelesALeer() {
        Set<String> pixeles = new LinkedHashSet<>();
        for (Variante v : variantes.findAll()) {
            if (!v.archivada()) {
                pixeles.addAll(pixelesDe(v));
            }
        }
        return pixeles;
    }

    /** Los de una campaña: lo que lee «Actualizar ahora». */
    public Set<String> pixelesDeCampana(UUID campanaId) {
        Set<String> pixeles = new LinkedHashSet<>();
        for (Variante v : variantes.findByCampanaIdOrderByCreadoEnAsc(campanaId)) {
            if (!v.archivada()) {
                pixeles.addAll(pixelesDe(v));
            }
        }
        return pixeles;
    }

    /** El configurado o el del generador (real), y los activos en la página publicada si tiene medición. */
    public Set<String> pixelesDe(Variante v) {
        Set<String> pixeles = new LinkedHashSet<>(medicion.pixelesDeVariante(v));
        if (medicion.configurada(v.getId()).isPresent()) {
            medicion.publicada(v.getId()).ifPresent(p -> pixeles.addAll(p.pixeles()));
        }
        return pixeles;
    }

    // ------------------------------------------------------------------ leer

    /** El trabajo programado: todos, uno por uno. Un Pixel que falla no frena a los demás. */
    public int leerTodos() {
        int leidos = 0;
        for (String pixel : pixelesALeer()) {
            if (leer(pixel, false)) {
                leidos++;
            }
        }
        return leidos;
    }

    /** «Actualizar ahora»: los Pixel de la campaña, salvo los leídos hace menos de 60 s. */
    public int leerCampana(UUID campanaId) {
        int leidos = 0;
        for (String pixel : pixelesDeCampana(campanaId)) {
            if (leer(pixel, true)) {
                leidos++;
            }
        }
        return leidos;
    }

    /**
     * Lee un Pixel y guarda sus conteos. {@code false} si no se leyó: otra lectura lo tiene tomado o, con
     * {@code manual}, se leyó hace menos de 60 s.
     */
    public boolean leer(String pixel, boolean manual) {
        Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MILLIS);
        asegurarFila(pixel, null);
        String condicion = "pixel_id = :p and (leyendo_hasta is null or leyendo_hasta < :ahora)"
                + (manual ? " and (ultima_lectura is null or ultima_lectura < :reciente)" : "");
        JdbcClient.StatementSpec tomar = jdbc.sql("update crm.meta_pixel_lectura set leyendo_hasta = :hasta, "
                        + "ultima_lectura = :ahora where " + condicion)
                .param("hasta", Timestamp.from(ahora.plus(CERROJO))).param("ahora", Timestamp.from(ahora))
                .param("p", pixel);
        if (manual) {
            tomar = tomar.param("reciente", Timestamp.from(ahora.minus(ESPERA_MANUAL)));
        }
        if (tomar.update() == 0) {
            return false;
        }
        Instant leidoHasta = jdbc.sql("select leido_hasta from crm.meta_pixel_lectura where pixel_id = :p")
                .param("p", pixel).query((rs, i) -> JdbcFechas.instante(rs, 1)).optional().orElse(null);
        Instant tope = ahora.minus(Duration.ofDays(MetaAnunciosProperties.DIAS_PRIMERA_LECTURA))
                .truncatedTo(ChronoUnit.HOURS);
        Instant desde = leidoHasta == null ? tope : leidoHasta.minus(RELECTURA).truncatedTo(ChronoUnit.HOURS);
        if (desde.isBefore(tope)) {
            desde = tope;
        }
        try {
            List<GraphPixeles.ConteoHora> conteos = graph.conteos(pixel, desde, ahora);
            for (GraphPixeles.ConteoHora c : conteos) {
                if (sirve(c.evento())) {
                    guardarConteo(pixel, c, ahora);
                }
            }
            jdbc.sql("update crm.meta_pixel_lectura set resultado = :r, motivo = null, ultima_ok = :ahora, "
                            + "primera_lectura = coalesce(primera_lectura, :ahora), leido_hasta = :hora, "
                            + "leyendo_hasta = null where pixel_id = :p")
                    .param("r", OK).param("ahora", Timestamp.from(ahora))
                    .param("hora", Timestamp.from(ahora.truncatedTo(ChronoUnit.HOURS))).param("p", pixel).update();
            log.info("meta.lectura pixel=***{} conteos={}", ultimos4(pixel), conteos.size());
        } catch (RuntimeException e) {
            FalloMeta.Motivo motivo = e instanceof FalloMeta f ? f.motivo() : FalloMeta.Motivo.NO_RESPONDE;
            jdbc.sql("update crm.meta_pixel_lectura set resultado = :r, motivo = :m, leyendo_hasta = null "
                            + "where pixel_id = :p")
                    .param("r", motivo.name()).param("m", motivo.name()).param("p", pixel).update();
            // Nunca la respuesta de Meta ni el token: solo el motivo resumido.
            log.warn("meta.lectura pixel=***{} fallo={}", ultimos4(pixel), motivo);
        }
        return true;
    }

    /** Las etapas (y las dos estándar que el CRM puede agregar) son lo que se compara; el resto no se guarda. */
    static boolean sirve(String evento) {
        return evento.startsWith("Etapa_") || evento.equals("PageView") || evento.equals("Lead");
    }

    private void guardarConteo(String pixel, GraphPixeles.ConteoHora c, Instant ahora) {
        Timestamp hora = Timestamp.from(c.hora().truncatedTo(ChronoUnit.HOURS));
        int cambiadas = actualizarConteo(pixel, c.evento(), hora, c.conteo(), ahora);
        if (cambiadas == 0) {
            try {
                jdbc.sql("insert into crm.meta_pixel_conteo (pixel_id, evento, hora, conteo, leido_en) "
                                + "values (:p, :e, :h, :c, :t)")
                        .param("p", pixel).param("e", c.evento()).param("h", hora).param("c", c.conteo())
                        .param("t", Timestamp.from(ahora)).update();
            } catch (DataIntegrityViolationException carrera) {
                actualizarConteo(pixel, c.evento(), hora, c.conteo(), ahora);
            }
        }
    }

    private int actualizarConteo(String pixel, String evento, Timestamp hora, long conteo, Instant ahora) {
        return jdbc.sql("update crm.meta_pixel_conteo set conteo = :c, leido_en = :t "
                        + "where pixel_id = :p and evento = :e and hora = :h")
                .param("c", conteo).param("t", Timestamp.from(ahora)).param("p", pixel).param("e", evento)
                .param("h", hora).update();
    }

    private void asegurarFila(String pixel, String nombre) {
        int hay = jdbc.sql("select count(*) from crm.meta_pixel_lectura where pixel_id = :p").param("p", pixel)
                .query(Integer.class).single();
        if (hay > 0) {
            if (nombre != null) {
                jdbc.sql("update crm.meta_pixel_lectura set nombre = :n where pixel_id = :p")
                        .param("n", nombre).param("p", pixel).update();
            }
            return;
        }
        try {
            jdbc.sql("insert into crm.meta_pixel_lectura (pixel_id, nombre) values (:p, :n)")
                    .param("p", pixel).param("n", nombre).update();
        } catch (DataIntegrityViolationException otraLecturaALaVez) {
            // Ya la creó otra lectura.
        }
    }

    // ------------------------------------------------------------------ la lista de Pixel

    /** La lista de Pixel que ve la cuenta del CRM, guardada 5 minutos. Sin token o si Meta falla, vacía y el motivo. */
    public ListaPixeles pixelesDeLaCuenta() {
        Instant ahora = reloj.instant();
        ListaPixeles guardada = lista;
        if (guardada != null && Duration.between(listaEn, ahora).compareTo(CACHE_LISTA) < 0) {
            return guardada;
        }
        ListaPixeles nueva;
        try {
            List<GraphPixeles.PixelVisto> vistos = graph.pixeles();
            vistos.forEach(p -> asegurarFila(p.id(), p.nombre()));
            nueva = new ListaPixeles(OK, vistos);
        } catch (FalloMeta f) {
            nueva = new ListaPixeles(f.motivo().name(), List.of());
        } catch (RuntimeException e) {
            nueva = new ListaPixeles(FalloMeta.Motivo.NO_RESPONDE.name(), List.of());
        }
        lista = nueva;
        listaEn = ahora;
        return nueva;
    }

    /** Para las pruebas y al cambiar de token: la próxima vez se vuelve a pedir la lista. */
    public void olvidarLista() {
        lista = null;
        listaEn = Instant.EPOCH;
    }

    // ------------------------------------------------------------------ lo que ve la consola

    public Map<String, EstadoPixel> estados(Collection<String> pixeles) {
        Map<String, EstadoPixel> estados = new HashMap<>();
        for (String p : pixeles) {
            EstadoPixel e = jdbc.sql("select pixel_id, nombre, resultado, ultima_lectura, ultima_ok, primera_lectura "
                            + "from crm.meta_pixel_lectura where pixel_id = :p")
                    .param("p", p)
                    .query((rs, i) -> {
                        Instant primera = JdbcFechas.instante(rs, "primera_lectura");
                        String resultado = rs.getString("resultado");
                        return new EstadoPixel(rs.getString("pixel_id"), rs.getString("nombre"),
                                resultado == null ? SIN_LEER : resultado, JdbcFechas.instante(rs, "ultima_lectura"),
                                JdbcFechas.instante(rs, "ultima_ok"),
                                primera == null ? null
                                        : primera.minus(Duration.ofDays(MetaAnunciosProperties.DIAS_PRIMERA_LECTURA)));
                    })
                    .optional().orElse(new EstadoPixel(p, null, propiedades.tieneToken() ? SIN_LEER
                            : FalloMeta.Motivo.SIN_TOKEN.name(), null, null, null));
            // Sin token, lo que haya guardado se sigue viendo, pero el motivo es ese.
            if (!propiedades.tieneToken() && e.ultimaOk() == null) {
                e = new EstadoPixel(e.pixelId(), e.nombre(), FalloMeta.Motivo.SIN_TOKEN.name(), e.ultimaLectura(),
                        e.ultimaOk(), e.desde());
            }
            estados.put(p, e);
        }
        return estados;
    }

    /** Cuántas veces llegó cada evento al Pixel, sumando todas las horas leídas. Un evento que Meta no informó no está. */
    public Map<String, Long> conteos(String pixel, Collection<String> eventos) {
        Map<String, Long> conteos = new HashMap<>();
        if (eventos.isEmpty()) {
            return conteos;
        }
        jdbc.sql("select evento, sum(conteo) as total from crm.meta_pixel_conteo where pixel_id = :p "
                        + "and evento in (:e) group by evento")
                .param("p", pixel).param("e", List.copyOf(eventos))
                .query((rs, i) -> Map.entry(rs.getString("evento"), rs.getLong("total")))
                .list().forEach(x -> conteos.put(x.getKey(), x.getValue()));
        return conteos;
    }

    /** El nombre del Pixel en Meta, si el CRM lo vio. */
    public Optional<String> nombre(String pixel) {
        return medicion.nombreDelPixel(pixel);
    }

    private static String ultimos4(String pixel) {
        return pixel.length() <= 4 ? pixel : pixel.substring(pixel.length() - 4);
    }
}
