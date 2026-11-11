package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Version;
import com.renaser.crm.renaser_crm.campanas.dominio.VersionRepository;
import com.renaser.crm.renaser_crm.campanas.medicion.EtapasMeta;
import com.renaser.crm.renaser_crm.campanas.medicion.LecturasMeta;
import com.renaser.crm.renaser_crm.campanas.medicion.MedicionDelGenerador;
import com.renaser.crm.renaser_crm.campanas.medicion.MedicionVariantes;
import com.renaser.crm.renaser_crm.campanas.medicion.MetaAnunciosProperties;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.ToLongFunction;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * El recorrido en la landing: hasta dónde llega la gente en una landing del generador servida en {@code /l/}
 * (las etapas del embudo del kit, {@code landing-service/contratos/src/embudo.ts}) y, desde la spec 025, en una
 * landing subida y publicada fuera del CRM (Systeme.io), con las etapas configuradas en el CRM que manda
 * {@code medicion.js}. Es la parte de arriba del embudo de la campaña ({@link EmbudoCampanas} empieza en
 * «registros»). Junto a cada etapa, lo que registró Meta ({@link LecturasMeta}).
 *
 * <p>Sin datos de la persona (principio I): la landing manda un id de visita al azar que vive lo que dura la
 * pestaña, el nombre de la etapa y las UTM. No se guarda IP ni nada que la una con su registro. Cada etapa
 * cuenta una vez por visita (la tabla lo garantiza) y una visita no manda más de {@link #MAX_ETAPAS}.
 */
@Service
public class RecorridoLanding {

    /** Lo mismo que acepta el kit (embudo.ts): hasta 7 etapas, con nombre en Meta de hasta 50 caracteres. */
    public static final int MAX_ETAPAS = 7;
    private static final Pattern EVENTO = Pattern.compile("Etapa_[A-Za-z0-9_]{1,44}");
    private static final Pattern DISPARADOR = Pattern.compile(
            "entro|formulario|registro|califico|clic:(registro|whatsapp|pago)|bajo:(25|50|75|100)|seccion:[a-z0-9_-]{1,40}|paso:[1-9][0-9]?");
    private static final Pattern UUID_TEXTO = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final int MAX_UTM = 120;

    /**
     * Lo que manda la landing por cada etapa. {@code pagina}: solo con «entró» de una landing subida, dónde está
     * publicada y qué Pixel tiene activos (specs/025).
     */
    /**
     * @param prueba la visita viene del enlace de prueba del paso 6 (specs/033): cuenta para comprobar que abre, pero
     *               no entra en las cifras
     */
    public record EtapaRecibida(Integer v, String visita, String evento, String nombre, Integer orden, String disparador,
                                Map<String, String> utm, MedicionVariantes.Pagina pagina, Boolean prueba) {

        public EtapaRecibida(Integer v, String visita, String evento, String nombre, Integer orden, String disparador,
                             Map<String, String> utm, MedicionVariantes.Pagina pagina) {
            this(v, visita, evento, nombre, orden, disparador, utm, pagina, null);
        }

        public EtapaRecibida(Integer v, String visita, String evento, String nombre, Integer orden, String disparador,
                             Map<String, String> utm) {
            this(v, visita, evento, nombre, orden, disparador, utm, null, null);
        }
    }

    /**
     * @param meta                cuántas veces registró Meta la etapa; {@code null} si Meta no la informó o no se
     *                            compara
     * @param eventos             solo en el total de la campaña, si junta etapas del mismo nombre de varias landings:
     *                            sus nombres en Meta ({@code evento} es el primero); {@code null} si es una sola
     * @param sinVisitas          solo en el total de la campaña: {@code true} si ninguna landing de la fila tiene
     *                            visitas en el CRM (solo la midió Meta), así que su 0 no es una caída ni la base de la
     *                            siguiente; {@code null} si alguna tiene
     * @param personasComparables solo en el total de la campaña: las visitas distintas del CRM de las landings de la
     *                            fila que se comparan con Meta (Pixel leído, sin modo de prueba ni publicada antes de
     *                            guardar su Pixel), la base de «Meta recibió N %» (QA F-06); {@code null} si ninguna se
     *                            compara
     * @param sinCaida            solo en el total de la campaña: {@code true} si la fila no se compara con la anterior
     *                            (QA F-05): no las configuran las mismas landings con visitas o su orden se contradice
     *                            entre landings. No muestra caída ni puede ser «Aquí se va más gente»; {@code null} si
     *                            se compara
     */
    public record EtapaContada(String evento, String nombre, int orden, String disparador, long personas, Long meta,
                               List<String> eventos, Boolean sinVisitas, Long personasComparables, Boolean sinCaida) {

        public EtapaContada(String evento, String nombre, int orden, String disparador, long personas, Long meta) {
            this(evento, nombre, orden, disparador, personas, meta, null, null, null, null);
        }

        public EtapaContada(String evento, String nombre, int orden, String disparador, long personas) {
            this(evento, nombre, orden, disparador, personas, null);
        }
    }

    /**
     * Lo que una landing ({@code variante}) suma al total de la campaña: sus etapas en su orden (lo del CRM y, si no
     * está archivada, las configuradas), si tiene visitas en el CRM y el Pixel con que se compara con Meta
     * ({@link #seComparaConMeta}; si no se compara, {@code null}).
     */
    record Aporte(UUID variante, boolean conVisitas, List<EtapaContada> etapas, String pixel) {
    }

    public record RecorridoVersion(int version, long visitas, List<EtapaContada> etapas) {
    }

    /** @param meta cómo se compara esta landing con Meta (specs/025) */
    public record RecorridoVariante(UUID varianteId, String nombre, Integer versionAprobada, long visitas,
                                    List<EtapaContada> etapas, List<RecorridoVersion> porVersion, MetaVariante meta) {
    }

    /** @param meta lo que registró Meta de la campaña: estado, hora y desde cuándo hay datos (specs/025) */
    public record RecorridoCampana(long visitas, List<EtapaContada> etapas, List<RecorridoVariante> porVariante,
                                   MetaCampana meta) {
    }

    /**
     * Cómo se compara una landing con Meta.
     *
     * @param estado {@code OK} (se compara), {@code SIN_MEDICION} (subida sin medición), {@code SIN_PIXEL} (con medición
     *               pero sin Pixel), {@code PRUEBA} (del generador en modo de prueba: no envía a Meta), {@code ANTES} (del
     *               generador, publicada antes de guardar su Pixel) o el de la lectura de su Pixel ({@code SIN_LEER},
     *               {@code SIN_TOKEN}, {@code SIN_ACCESO}, {@code NO_RESPONDE})
     */
    public record MetaVariante(String tipo, String estado, String pixelId, String pixelNombre) {
    }

    /** Un Pixel de la campaña y cómo fue su última lectura. */
    public record MetaPixel(String id, String nombre, String estado, Instant actualizadoEn, Instant intentadoEn,
                            Instant desde) {
    }

    /**
     * La franja de Meta: el estado general (el peor de sus Pixel), cuándo se actualizó, desde cuándo hay datos y cuándo
     * se lee otra vez. Sin el token ni la respuesta de Meta: solo códigos que la consola dice en llano.
     */
    public record MetaCampana(String estado, String pixelNombre, Instant actualizadoEn, Instant intentadoEn,
                              Instant desde, Instant proximaLectura, int cadaMinutos, List<MetaPixel> pixeles) {
    }

    /** La etapa no se acepta: 400 si viene mal, 404 si la landing no existe. */
    public static class EtapaRechazadaException extends RuntimeException {
        private final boolean noExiste;

        public EtapaRechazadaException(String mensaje, boolean noExiste) {
            super(mensaje);
            this.noExiste = noExiste;
        }

        public boolean noExiste() {
            return noExiste;
        }
    }

    private final CampanaRepository campanas;
    private final VarianteRepository variantes;
    private final VersionRepository versiones;
    private final JdbcClient jdbc;
    private final MedicionVariantes medicion;
    private final LecturasMeta lecturas;
    private final Clock reloj;
    private final PasosDeLanding pasos;

    public RecorridoLanding(CampanaRepository campanas, VarianteRepository variantes, VersionRepository versiones,
                            JdbcClient jdbc, MedicionVariantes medicion, LecturasMeta lecturas, Clock reloj,
                            PasosDeLanding pasos) {
        this.pasos = pasos;
        this.campanas = campanas;
        this.variantes = variantes;
        this.versiones = versiones;
        this.jdbc = jdbc;
        this.medicion = medicion;
        this.lecturas = lecturas;
        this.reloj = reloj;
    }

    /**
     * Guarda una etapa de la landing {@code codigo}. Repetida (la misma visita, la misma etapa) o de una visita que
     * ya mandó {@link #MAX_ETAPAS}, no hace nada.
     *
     * @return true si se guardó
     */
    @Transactional
    public boolean registrar(String codigo, EtapaRecibida e) {
        if (e == null || e.v() == null || e.v() < 1 || e.visita() == null || !UUID_TEXTO.matcher(e.visita()).matches()
                || e.evento() == null || !EVENTO.matcher(e.evento()).matches() || e.orden() == null || e.orden() < 1
                || e.orden() > MAX_ETAPAS || e.disparador() == null || !DISPARADOR.matcher(e.disparador()).matches()
                || e.nombre() == null || e.nombre().isBlank() || e.nombre().strip().length() > 40) {
            throw new EtapaRechazadaException("Etapa no válida", false);
        }
        Variante variante = variantes.findByCodigo(codigo).filter(v -> !v.archivada())
                .orElseThrow(() -> new EtapaRechazadaException("No existe la landing " + codigo, true));
        Version version = versiones.findByVarianteIdAndNumero(variante.getId(), e.v())
                .orElseThrow(() -> new EtapaRechazadaException("No existe la versión " + e.v() + " de " + codigo, true));
        String nombre = e.nombre().strip();
        int orden = e.orden();
        String disparador = e.disparador();
        if (!version.esSitio()) {
            // Una landing subida (specs/025): solo las etapas configuradas en el CRM, con su nombre y su orden.
            MedicionVariantes.EtapaGuardada configurada = medicion.etapa(variante.getId(), e.evento())
                    .orElseThrow(() -> new EtapaRechazadaException("La etapa " + e.evento() + " no está configurada", false));
            nombre = configurada.nombre();
            orden = configurada.orden();
            disparador = configurada.disparador();
            if ("entro".equals(disparador) && e.pagina() != null) {
                medicion.anotarPublicada(variante.getId(), e.pagina());
                pasos.visita(variante.getId(), e.pagina().dominio());
            }
        }
        if (Boolean.TRUE.equals(e.prueba())) {
            return false; // la visita de prueba ya sirvió para comprobar que abre: no entra en las cifras
        }
        UUID visita = UUID.fromString(e.visita());
        long yaTiene = jdbc.sql("select count(*) from crm.campana_etapa where variante_id = :v and visita = :visita")
                .param("v", variante.getId()).param("visita", visita).query(Long.class).single();
        if (yaTiene >= MAX_ETAPAS) {
            return false;
        }
        boolean repetida = jdbc.sql("select count(*) from crm.campana_etapa where variante_id = :v and visita = :visita "
                        + "and evento = :evento")
                .param("v", variante.getId()).param("visita", visita).param("evento", e.evento())
                .query(Long.class).single() > 0;
        if (repetida) {
            return false;
        }
        Map<String, String> utm = e.utm() == null ? Map.of() : e.utm();
        try {
            jdbc.sql("insert into crm.campana_etapa (id, variante_id, version, visita, evento, nombre, orden, disparador, "
                            + "utm_source, utm_medium, utm_campaign, utm_content) values (:id, :v, :n, :visita, :evento, "
                            + ":nombre, :orden, :disparador, :us, :um, :uc, :ut)")
                    .param("id", Uuid7.nuevo()).param("v", variante.getId()).param("n", e.v()).param("visita", visita)
                    .param("evento", e.evento()).param("nombre", nombre).param("orden", orden)
                    .param("disparador", disparador)
                    .param("us", utm(utm, "source")).param("um", utm(utm, "medium"))
                    .param("uc", utm(utm, "campaign")).param("ut", utm(utm, "content"))
                    .update();
        } catch (DataIntegrityViolationException carrera) {
            return false; // la misma etapa llegó dos veces a la vez
        }
        return true;
    }

    /** El recorrido de una campaña: el total, cada variante y, dentro de cada una, cada versión. */
    @Transactional(readOnly = true)
    public RecorridoCampana de(UUID campanaId) {
        if (!campanas.existsById(campanaId)) {
            throw new RecursoNoEncontradoException("No existe la campaña " + campanaId);
        }
        String deLaCampana = "variante_id in (select id from crm.campana_variante where campana_id = :c)";
        List<Variante> suyas = variantes.findByCampanaIdOrderByCreadoEnAsc(campanaId);
        Map<UUID, MetaVariante> comoSeCompara = new LinkedHashMap<>();
        Set<String> pixelesCampana = new LinkedHashSet<>();
        for (Variante v : suyas) {
            MetaVariante m = metaDe(v);
            comoSeCompara.put(v.getId(), m);
            // Solo los que se comparan: el Pixel de una landing en modo de prueba no recibe nada y no se lee.
            if (m.pixelId() != null && !v.archivada() && !"PRUEBA".equals(m.estado())) {
                pixelesCampana.add(m.pixelId());
            }
        }
        Map<String, LecturasMeta.EstadoPixel> estados = lecturas.estados(pixelesCampana);
        // Las etapas configuradas se ven aunque el CRM no haya contado a nadie en ellas (QA F-01): Meta puede
        // haberlas recibido (un bloqueador corta el aviso al CRM) y su cifra «En Meta» tiene que verse.
        List<RecorridoVariante> porVariante = new ArrayList<>();
        List<Aporte> aportes = new ArrayList<>();
        for (Variante v : suyas) {
            List<RecorridoVersion> porVersion = jdbc.sql("select distinct version from crm.campana_etapa "
                            + "where variante_id = :v order by version")
                    .param("v", v.getId()).query(Integer.class).list().stream()
                    .map(n -> new RecorridoVersion(n,
                            visitas("variante_id = :v and version = :n", v.getId(), n),
                            conConfiguradas(etapas("variante_id = :v and version = :n", v.getId(), n),
                                    configuradas(v, n))))
                    .toList();
            MetaVariante m = conEstado(comoSeCompara.get(v.getId()), estados);
            List<EtapaContada> configuradas = configuradas(v, null);
            List<EtapaContada> delCrm = etapas("variante_id = :v", v.getId(), null);
            List<EtapaContada> etapas = conConfiguradas(delCrm, configuradas);
            long visitas = visitas("variante_id = :v", v.getId(), null);
            porVariante.add(new RecorridoVariante(v.getId(), v.getNombre(), v.getVersionAprobada(), visitas,
                    conMeta(etapas, m.pixelId() == null ? List.of() : List.of(m.pixelId()), estados), porVersion, m));
            // Al total: lo que contó el CRM de cada landing y, si no está archivada, sus configuradas, con el nombre
            // configurado (el que mandó la página puede ser otro).
            aportes.add(new Aporte(v.getId(), visitas > 0, conNombreConfigurado(v.archivada() ? delCrm : etapas, configuradas),
                    seComparaConMeta(v.archivada(), m, estados) ? m.pixelId() : null));
        }
        return new RecorridoCampana(visitas(deLaCampana, campanaId, null),
                totalDeLaCampana(aportes, lecturas::conteos, this::visitasDistintas),
                List.copyOf(porVariante), metaCampana(pixelesCampana, estados));
    }

    /**
     * Las visitas distintas que llegaron a alguna de esas etapas (por su nombre en Meta) de esas landings: la misma
     * visita en dos landings o en dos etapas de la fila cuenta una vez, como en el resto del recorrido.
     */
    private long visitasDistintas(Map<UUID, Set<String>> etapasPorLanding) {
        if (etapasPorLanding.isEmpty()) {
            return 0;
        }
        StringBuilder donde = new StringBuilder();
        Map<String, Object> parametros = new HashMap<>();
        int i = 0;
        for (Map.Entry<UUID, Set<String>> landing : etapasPorLanding.entrySet()) {
            donde.append(i == 0 ? "" : " or ").append("(variante_id = :v").append(i).append(" and evento in (:e")
                    .append(i).append("))");
            parametros.put("v" + i, landing.getKey());
            parametros.put("e" + i, List.copyOf(landing.getValue()));
            i++;
        }
        return jdbc.sql("select count(distinct visita) from crm.campana_etapa where " + donde).params(parametros)
                .query(Long.class).single();
    }

    /**
     * La landing se compara con Meta (QA F-06): tiene Pixel (el configurado o el activo en la página) leído bien alguna
     * vez y no está archivada, en modo de prueba (no envía nada a Meta) ni publicada antes de guardar su Pixel. Que otra
     * landing de la campaña tenga el mismo Pixel no la vuelve comparable.
     */
    static boolean seComparaConMeta(boolean archivada, MetaVariante m, Map<String, LecturasMeta.EstadoPixel> estados) {
        if (archivada || m == null || m.pixelId() == null || "PRUEBA".equals(m.estado()) || "ANTES".equals(m.estado())) {
            return false;
        }
        LecturasMeta.EstadoPixel e = estados.get(m.pixelId());
        return e != null && e.ultimaOk() != null;
    }

    /**
     * El total de la campaña: las etapas de las landings que tienen algo que mostrar (visitas en el CRM o lo que
     * registró Meta), juntas por su nombre configurado (el que se ve, sin distinguir tildes ni mayúsculas), una fila por
     * nombre; dos etapas distintas de una misma landing no se juntan (QA F-04). Una landing sin nada no suma filas con 0
     * que inventen caídas; una fila de landings sin visitas en el CRM lo dice ({@code sinVisitas}).
     *
     * <ul>
     *   <li><b>Orden</b> (QA F-05): el de cada landing, juntos. Si una etapa va antes que otra en alguna landing, va antes
     *   en el total; entre etapas sin relación, primero la de menor orden configurado y, a igual orden, la que apareció
     *   antes. Si las landings se contradicen (una pone A antes de B y otra al revés), esas filas van por su menor orden
     *   y no muestran caída. El {@code orden} de cada fila es su posición en el total.</li>
     *   <li><b>En el CRM</b>: visitas distintas en toda la campaña (la misma visita en dos landings de la fila es una
     *   persona, como en el total de visitas).</li>
     *   <li><b>En Meta</b>: cada Pixel y nombre en Meta una sola vez (dos landings con el mismo Pixel y los mismos nombres
     *   en Meta no se cuentan dos veces).</li>
     *   <li><b>Caídas</b> (QA F-05): una fila solo se compara con la anterior con visitas en el CRM si las dos son de las
     *   mismas landings con visitas; si no, o si su orden se contradice, {@code sinCaida}. Una fila {@code sinVisitas}
     *   no se compara ni es la base de la siguiente: no suma nada al CRM.</li>
     *   <li><b>Meta recibió N %</b> (QA F-06): {@code personasComparables} son las visitas del CRM solo de las landings
     *   de la fila que se comparan con Meta ({@link #seComparaConMeta}); {@code null} si ninguna se compara.</li>
     * </ul>
     *
     * @param conteos          lo que registró Meta de un Pixel para esos nombres en Meta ({@link LecturasMeta#conteos})
     * @param visitasDistintas las visitas distintas del CRM en esas etapas (nombre en Meta) de esas landings; solo se
     *                         pregunta si se juntan varias etapas con visitas
     */
    static List<EtapaContada> totalDeLaCampana(List<Aporte> aportes,
                                               BiFunction<String, Collection<String>, Map<String, Long>> conteos,
                                               ToLongFunction<Map<UUID, Set<String>>> visitasDistintas) {
        Map<String, Set<String>> eventosPorPixel = new LinkedHashMap<>();
        for (Aporte a : aportes) {
            if (a.pixel() != null) {
                a.etapas().forEach(e -> eventosPorPixel.computeIfAbsent(a.pixel(), p -> new LinkedHashSet<>()).add(e.evento()));
            }
        }
        Map<String, Map<String, Long>> enMeta = new LinkedHashMap<>();
        eventosPorPixel.forEach((pixel, eventos) -> enMeta.put(pixel, conteos.apply(pixel, List.copyOf(eventos))));

        Map<String, Fila> porNombre = new LinkedHashMap<>();
        Map<String, Fila> porEvento = new LinkedHashMap<>();
        List<List<Paso>> secuencias = new ArrayList<>();
        for (int landing = 0; landing < aportes.size(); landing++) {
            Aporte a = aportes.get(landing);
            Map<String, Long> deSuPixel = a.pixel() == null ? Map.of() : enMeta.getOrDefault(a.pixel(), Map.of());
            boolean conMeta = a.etapas().stream().anyMatch(e -> deSuPixel.getOrDefault(e.evento(), 0L) > 0);
            if (!a.conVisitas() && !conMeta) {
                continue; // sin visitas ni datos de Meta: no suma filas al total
            }
            List<Paso> secuencia = new ArrayList<>();
            for (EtapaContada e : a.etapas()) {
                // El mismo nombre en Meta va siempre a la misma fila, aunque en otra landing se vea distinto.
                // Se juntan etapas de landings distintas; dos de la misma landing nunca son una fila.
                Fila fila = porEvento.get(e.evento());
                if (fila == null) {
                    String clave = claveDeNombre(e);
                    Fila delNombre = porNombre.get(clave);
                    if (delNombre != null && delNombre.landings.contains(landing)) {
                        clave = "evento:" + e.evento();
                    }
                    fila = porNombre.computeIfAbsent(clave, k -> new Fila(e, porNombre.size()));
                    porEvento.put(e.evento(), fila);
                }
                fila.sumar(e, a, landing, deSuPixel);
                secuencia.add(new Paso(fila, e.orden()));
            }
            secuencias.add(secuencia);
        }
        List<Fila> filas = enOrden(List.copyOf(porNombre.values()), secuencias);

        // Las caídas: solo entre filas de las mismas landings con visitas, sin contradicción de orden.
        Fila anterior = null;
        for (Fila f : filas) {
            if (f.landingsConVisitas.isEmpty()) {
                continue; // solo la midió Meta: ni caída ni base de la siguiente
            }
            f.sinCaida = anterior != null && (f.contradictoria || anterior.contradictoria
                    || !f.landingsConVisitas.equals(anterior.landingsConVisitas));
            anterior = f;
        }
        List<EtapaContada> total = new ArrayList<>();
        for (int i = 0; i < filas.size(); i++) {
            total.add(filas.get(i).etapa(i + 1, visitasDistintas));
        }
        return List.copyOf(total);
    }

    /** Una etapa de una landing en el total: su fila y su orden en esa landing. */
    private record Paso(Fila fila, int orden) {
    }

    /**
     * Las filas en el orden de las landings, juntas (QA F-05): A va antes que B si alguna landing pone A antes que B
     * (orden menor). Las que se contradicen (un ciclo: A antes de B en una landing y B antes de A en otra) van juntas,
     * por su menor orden y, a igual orden, por cuál apareció antes, y quedan marcadas ({@code contradictoria}). Entre
     * filas sin relación, primero la de menor orden configurado y, a igual orden, la que apareció antes.
     */
    private static List<Fila> enOrden(List<Fila> filas, List<List<Paso>> secuencias) {
        int n = filas.size();
        boolean[][] antes = new boolean[n][n];
        for (List<Paso> secuencia : secuencias) {
            for (Paso p : secuencia) {
                for (Paso q : secuencia) {
                    if (p.orden() < q.orden() && p.fila() != q.fila()) {
                        antes[p.fila().aparicion][q.fila().aparicion] = true;
                    }
                }
            }
        }
        boolean[][] llega = new boolean[n][];
        for (int i = 0; i < n; i++) {
            llega[i] = antes[i].clone();
        }
        for (int k = 0; k < n; k++) {
            for (int i = 0; i < n; i++) {
                if (llega[i][k]) {
                    for (int j = 0; j < n; j++) {
                        llega[i][j] |= llega[k][j];
                    }
                }
            }
        }
        // Grupos: las filas que se alcanzan entre sí (se contradicen) son un grupo; las demás, un grupo cada una.
        int[] grupo = new int[n];
        Arrays.fill(grupo, -1);
        List<List<Fila>> grupos = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (grupo[i] >= 0) {
                continue;
            }
            List<Fila> suyo = new ArrayList<>();
            for (int j = i; j < n; j++) {
                if (j == i || (llega[i][j] && llega[j][i])) {
                    grupo[j] = grupos.size();
                    suyo.add(filas.get(j));
                }
            }
            if (suyo.size() > 1) {
                suyo.forEach(f -> f.contradictoria = true);
                suyo.sort(Comparator.<Fila>comparingInt(f -> f.orden).thenComparingInt(f -> f.aparicion));
            }
            grupos.add(suyo);
        }
        int m = grupos.size();
        boolean[][] grupoAntes = new boolean[m][m];
        int[] pendientes = new int[m];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                if (antes[i][j] && grupo[i] != grupo[j] && !grupoAntes[grupo[i]][grupo[j]]) {
                    grupoAntes[grupo[i]][grupo[j]] = true;
                    pendientes[grupo[j]]++;
                }
            }
        }
        Comparator<Integer> prioridad = Comparator.<Integer>comparingInt(g -> grupos.get(g).stream().mapToInt(f -> f.orden).min().orElse(0))
                .thenComparingInt(g -> grupos.get(g).stream().mapToInt(f -> f.aparicion).min().orElse(0));
        boolean[] puesto = new boolean[m];
        List<Fila> ordenadas = new ArrayList<>(n);
        for (int vuelta = 0; vuelta < m; vuelta++) {
            Integer siguiente = null;
            for (int g = 0; g < m; g++) {
                if (!puesto[g] && pendientes[g] == 0 && (siguiente == null || prioridad.compare(g, siguiente) < 0)) {
                    siguiente = g;
                }
            }
            if (siguiente == null) {
                break; // no pasa: entre grupos no hay ciclos
            }
            puesto[siguiente] = true;
            ordenadas.addAll(grupos.get(siguiente));
            for (int g = 0; g < m; g++) {
                if (grupoAntes[siguiente][g]) {
                    pendientes[g]--;
                }
            }
        }
        return ordenadas;
    }

    private static List<EtapaContada> conNombreConfigurado(List<EtapaContada> etapas, List<EtapaContada> configuradas) {
        Map<String, String> nombres = new HashMap<>();
        configuradas.forEach(c -> nombres.putIfAbsent(c.evento(), c.nombre()));
        return etapas.stream()
                .map(e -> {
                    String nombre = nombres.get(e.evento());
                    return nombre == null || nombre.equals(e.nombre()) ? e
                            : new EtapaContada(e.evento(), nombre, e.orden(), e.disparador(), e.personas(), e.meta());
                })
                .toList();
    }

    private static String claveDeNombre(EtapaContada e) {
        String clave = EtapasMeta.clave(e.nombre()).toLowerCase(Locale.ROOT);
        return clave.isEmpty() ? "evento:" + e.evento() : clave;
    }

    /** Una fila del total: las etapas de un mismo nombre en las landings de la campaña. */
    private static final class Fila {
        private final String nombre;
        private final String disparador;
        /** En qué lugar apareció entre las filas del total (desempate del orden). */
        private final int aparicion;
        private final Set<String> eventos = new LinkedHashSet<>();
        private final Set<String> leidosEnMeta = new HashSet<>();
        private final Set<Integer> landings = new HashSet<>();
        /** Las landings de la fila que tienen visitas en el CRM: con ellas se decide si se compara con la anterior. */
        private final Set<Integer> landingsConVisitas = new HashSet<>();
        /** Las landings de la fila que se comparan con Meta. */
        private final Set<UUID> comparables = new HashSet<>();
        /** Las visitas en el CRM de cada etapa de la fila con visitas, por landing (nombre en Meta → visitas). */
        private final Map<UUID, Map<String, Long>> conPersonas = new LinkedHashMap<>();
        private int orden;
        private Long meta;
        private boolean contradictoria;
        private boolean sinCaida;

        Fila(EtapaContada primera, int aparicion) {
            this.nombre = primera.nombre();
            this.disparador = primera.disparador();
            this.orden = primera.orden();
            this.aparicion = aparicion;
        }

        void sumar(EtapaContada e, Aporte a, int landing, Map<String, Long> deSuPixel) {
            eventos.add(e.evento());
            landings.add(landing);
            orden = Math.min(orden, e.orden());
            if (e.personas() > 0) {
                conPersonas.computeIfAbsent(a.variante(), v -> new LinkedHashMap<>()).putIfAbsent(e.evento(), e.personas());
            }
            if (a.conVisitas()) {
                landingsConVisitas.add(landing);
            }
            if (a.pixel() != null) {
                comparables.add(a.variante());
                if (leidosEnMeta.add(a.pixel() + " " + e.evento())) {
                    Long n = deSuPixel.get(e.evento());
                    if (n != null) {
                        meta = (meta == null ? 0 : meta) + n;
                    }
                }
            }
        }

        EtapaContada etapa(int posicion, ToLongFunction<Map<UUID, Set<String>>> visitasDistintas) {
            List<String> todos = List.copyOf(eventos);
            long personas = distintas(conPersonas, visitasDistintas);
            Long personasComparables = null;
            if (!comparables.isEmpty()) {
                Map<UUID, Map<String, Long>> deLasComparables = new LinkedHashMap<>();
                conPersonas.forEach((v, etapas) -> {
                    if (comparables.contains(v)) {
                        deLasComparables.put(v, etapas);
                    }
                });
                personasComparables = deLasComparables.size() == conPersonas.size() ? personas
                        : distintas(deLasComparables, visitasDistintas);
            }
            return new EtapaContada(todos.getFirst(), nombre, posicion, disparador, personas, meta,
                    todos.size() > 1 ? todos : null, landingsConVisitas.isEmpty() ? Boolean.TRUE : null,
                    personasComparables, sinCaida ? Boolean.TRUE : null);
        }

        /** Una sola etapa con visitas: ya son visitas distintas. Varias: la misma visita puede estar en más de una. */
        private static long distintas(Map<UUID, Map<String, Long>> etapas, ToLongFunction<Map<UUID, Set<String>>> visitasDistintas) {
            List<Long> cuantas = etapas.values().stream().flatMap(m -> m.values().stream()).toList();
            if (cuantas.size() <= 1) {
                return cuantas.isEmpty() ? 0 : cuantas.getFirst();
            }
            Map<UUID, Set<String>> donde = new LinkedHashMap<>();
            etapas.forEach((v, m) -> donde.put(v, new LinkedHashSet<>(m.keySet())));
            return visitasDistintas.applyAsLong(donde);
        }
    }

    /**
     * Las etapas configuradas de la landing, con 0 en el CRM. Del generador: las que informó al publicar esa versión
     * (o la aprobada, o la vigente, sin {@code numero}). Subida: las configuradas en el CRM, que {@code medicion.js}
     * aplica a cualquier versión publicada. Sin medición, ninguna.
     */
    private List<EtapaContada> configuradas(Variante v, Integer numero) {
        Optional<Version> version = numero == null ? Optional.empty()
                : versiones.findByVarianteIdAndNumero(v.getId(), numero);
        boolean delGenerador = numero == null ? medicion.esDelGenerador(v) : version.map(Version::esSitio).orElse(false);
        if (delGenerador) {
            Optional<MedicionDelGenerador> g = numero == null ? medicion.delGenerador(v)
                    : version.map(x -> MedicionDelGenerador.leer(x.getMedicion()));
            if (g.isEmpty()) {
                return List.of();
            }
            List<EtapaContada> lista = new ArrayList<>();
            for (MedicionDelGenerador.Etapa e : g.get().etapas()) {
                if (e != null && e.evento() != null && e.nombre() != null) {
                    lista.add(new EtapaContada(e.evento(), e.nombre().strip(),
                            e.orden() == null ? lista.size() + 1 : e.orden(), e.disparador(), 0));
                }
            }
            return lista;
        }
        return medicion.configurada(v.getId())
                .map(c -> c.etapas().stream()
                        .map(e -> new EtapaContada(c.evento(e), e.nombre(), e.orden(), e.disparador(), 0))
                        .toList())
                .orElse(List.of());
    }

    /**
     * Lo que contó el CRM más las etapas configuradas que todavía no tienen a nadie, una vez cada una (por su nombre
     * en Meta) y en el orden de la landing: el configurado manda (el que mandó la página puede ser otro). Una etapa
     * que ya no está configurada (p. ej., renombrada) sigue con su orden; a igual orden, primero las del CRM.
     */
    static List<EtapaContada> conConfiguradas(List<EtapaContada> delCrm, List<EtapaContada> configuradas) {
        Map<String, EtapaContada> configurada = new LinkedHashMap<>();
        configuradas.forEach(e -> configurada.putIfAbsent(e.evento(), e));
        boolean cambia = false;
        List<EtapaContada> todas = new ArrayList<>();
        Set<String> ya = new HashSet<>();
        for (EtapaContada e : delCrm) {
            ya.add(e.evento());
            EtapaContada c = configurada.get(e.evento());
            if (c != null && c.orden() != e.orden()) {
                cambia = true;
                todas.add(new EtapaContada(e.evento(), e.nombre(), c.orden(), e.disparador(), e.personas(), e.meta()));
            } else {
                todas.add(e);
            }
        }
        for (EtapaContada c : configurada.values()) {
            if (ya.add(c.evento())) {
                cambia = true;
                todas.add(c);
            }
        }
        if (!cambia) {
            return delCrm;
        }
        todas.sort(Comparator.comparingInt(EtapaContada::orden)); // estable: no desordena las del CRM
        return List.copyOf(todas);
    }

    // ------------------------------------------------------------------ Meta (specs/025)

    /** Cómo se compara la landing con Meta, sin mirar todavía la lectura de su Pixel. */
    private MetaVariante metaDe(Variante v) {
        if (medicion.esDelGenerador(v)) {
            Optional<MedicionDelGenerador> g = medicion.delGenerador(v);
            if (g.isEmpty()) {
                return new MetaVariante("GENERADOR", "ANTES", null, null);
            }
            if (!g.get().real()) {
                return new MetaVariante("GENERADOR", "PRUEBA", g.get().pixelId(), null);
            }
            return new MetaVariante("GENERADOR", LecturasMeta.SIN_LEER, g.get().pixelId(), null);
        }
        Optional<MedicionVariantes.Configurada> c = medicion.configurada(v.getId());
        if (c.isEmpty()) {
            return new MetaVariante("SUBIDA", "SIN_MEDICION", null, null);
        }
        if (c.get().pixelId() == null) {
            return new MetaVariante("SUBIDA", "SIN_PIXEL", null, null);
        }
        return new MetaVariante("SUBIDA", LecturasMeta.SIN_LEER, c.get().pixelId(), null);
    }

    private static MetaVariante conEstado(MetaVariante m, Map<String, LecturasMeta.EstadoPixel> estados) {
        if (m.pixelId() == null || "PRUEBA".equals(m.estado()) || !estados.containsKey(m.pixelId())) {
            return m;
        }
        LecturasMeta.EstadoPixel e = estados.get(m.pixelId());
        return new MetaVariante(m.tipo(), e.resultado(), m.pixelId(), e.nombre());
    }

    /** Cada etapa con lo que registró Meta en esos Pixel (los que se leyeron bien alguna vez). */
    private List<EtapaContada> conMeta(List<EtapaContada> etapas, Collection<String> pixeles,
                                       Map<String, LecturasMeta.EstadoPixel> estados) {
        List<String> leidos = pixeles.stream()
                .filter(p -> estados.containsKey(p) && estados.get(p).ultimaOk() != null).toList();
        if (leidos.isEmpty() || etapas.isEmpty()) {
            return etapas;
        }
        List<String> eventos = etapas.stream().map(EtapaContada::evento).toList();
        Map<String, Long> suma = new LinkedHashMap<>();
        for (String p : leidos) {
            lecturas.conteos(p, eventos).forEach((evento, n) -> suma.merge(evento, n, Long::sum));
        }
        List<EtapaContada> con = new ArrayList<>();
        for (EtapaContada e : etapas) {
            con.add(new EtapaContada(e.evento(), e.nombre(), e.orden(), e.disparador(), e.personas(), suma.get(e.evento())));
        }
        return con;
    }

    private MetaCampana metaCampana(Collection<String> pixeles, Map<String, LecturasMeta.EstadoPixel> estados) {
        List<MetaPixel> lista = pixeles.stream().map(estados::get).filter(java.util.Objects::nonNull)
                .map(e -> new MetaPixel(e.pixelId(), e.nombre(), e.resultado(), e.ultimaOk(), e.ultimaLectura(), e.desde()))
                .toList();
        String estado = "SIN_PIXEL";
        String nombre = null;
        for (String candidato : List.of("SIN_TOKEN", "SIN_ACCESO", "NO_RESPONDE", LecturasMeta.SIN_LEER, LecturasMeta.OK)) {
            Optional<MetaPixel> p = lista.stream().filter(x -> candidato.equals(x.estado())).findFirst();
            if (p.isPresent()) {
                estado = candidato;
                nombre = p.get().nombre();
                break;
            }
        }
        Instant actualizado = lista.stream().map(MetaPixel::actualizadoEn).filter(java.util.Objects::nonNull)
                .min(Instant::compareTo).orElse(null);
        Instant intentado = lista.stream().map(MetaPixel::intentadoEn).filter(java.util.Objects::nonNull)
                .max(Instant::compareTo).orElse(null);
        Instant desde = lista.stream().map(MetaPixel::desde).filter(java.util.Objects::nonNull)
                .min(Instant::compareTo).orElse(null);
        return new MetaCampana(estado, nombre, actualizado, intentado, desde, proximaLectura(),
                MetaAnunciosProperties.MINUTOS_ENTRE_LECTURAS, lista);
    }

    /** La próxima media hora en punto: cuando corre el trabajo programado. */
    private Instant proximaLectura() {
        Instant ahora = reloj.instant();
        Instant hora = ahora.truncatedTo(ChronoUnit.HOURS);
        Instant media = hora.plus(MetaAnunciosProperties.MINUTOS_ENTRE_LECTURAS, ChronoUnit.MINUTES);
        return ahora.isBefore(media) ? media : hora.plus(1, ChronoUnit.HOURS);
    }

    private long visitas(String donde, UUID id, Integer version) {
        return parametros(jdbc.sql("select count(distinct visita) from crm.campana_etapa where " + donde), donde, id,
                version).query(Long.class).single();
    }

    /** Cada etapa con las personas (visitas) que llegaron, en el orden de la landing. */
    private List<EtapaContada> etapas(String donde, UUID id, Integer version) {
        return parametros(jdbc.sql("select evento, max(nombre) as nombre, min(orden) as orden, max(disparador) as disparador, "
                + "count(distinct visita) as personas from crm.campana_etapa where " + donde
                + " group by evento order by min(orden), evento"), donde, id, version)
                .query((rs, i) -> new EtapaContada(rs.getString("evento"), rs.getString("nombre"), rs.getInt("orden"),
                        rs.getString("disparador"), rs.getLong("personas")))
                .list();
    }

    private static JdbcClient.StatementSpec parametros(JdbcClient.StatementSpec consulta, String donde, UUID id,
                                                       Integer version) {
        JdbcClient.StatementSpec c = consulta.param(donde.contains(":c") ? "c" : "v", id);
        return version == null ? c : c.param("n", version);
    }

    private static String utm(Map<String, String> utm, String clave) {
        return Optional.ofNullable(utm.get(clave)).map(String::strip).filter(s -> !s.isEmpty())
                .map(s -> s.length() > MAX_UTM ? s.substring(0, MAX_UTM) : s).orElse(null);
    }
}
