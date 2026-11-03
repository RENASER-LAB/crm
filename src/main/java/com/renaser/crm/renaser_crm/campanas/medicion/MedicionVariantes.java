package com.renaser.crm.renaser_crm.campanas.medicion;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.campanas.aplicacion.CamposInvalidosException;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Version;
import com.renaser.crm.renaser_crm.campanas.dominio.VersionRepository;
import com.renaser.crm.renaser_crm.campanas.infraestructura.AlmacenLandings;
import com.renaser.crm.renaser_crm.campanas.montaje.MontadorLanding;
import com.renaser.crm.renaser_crm.shared.JdbcFechas;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * La medición de cada landing (specs/025): el Pixel, el prefijo y las etapas que se configuran en el CRM para una
 * landing subida, lo que se detectó en su HTML y dónde está publicada; y, para una del generador, lo que informó al
 * publicar. De aquí salen la sección «Medición en Meta y en el CRM» de la consola, la configuración que sirve
 * {@code /l/<código>/medicion.js} y la lista de etapas que acepta {@code POST /l/<código>/etapas}.
 */
@Service
public class MedicionVariantes {

    static final String ACTOR = "consola";
    public static final String ORIGEN_HTML = "HTML";
    public static final String ORIGEN_CRM = "CRM";
    public static final String ORIGEN_NINGUNO = "NINGUNO";

    private static final ObjectMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    private static final Pattern PIXEL = Pattern.compile("\\d{10,20}");
    private static final Pattern DOMINIO = Pattern.compile("[A-Za-z0-9.-]{1,253}(:\\d{1,5})?");
    private static final int MAX_RUTA = 300;
    private static final int MAX_CACHE = 500;

    /** Una etapa guardada, en su orden (1…7). */
    public record EtapaGuardada(String nombre, String disparador, int orden) {
    }

    /** La medición guardada de una landing subida. */
    public record Configurada(UUID varianteId, String pixelId, String pixelOrigen, String prefijo,
                              List<EtapaGuardada> etapas, int revision, Instant actualizadoEn) {

        public String evento(EtapaGuardada e) {
            return EtapasMeta.evento(prefijo, e.nombre());
        }
    }

    /** Lo que pide la consola al guardar. */
    public record Pedido(String pixelId, String prefijo, List<EtapaPedida> etapas) {
    }

    public record EtapaPedida(String nombre, String disparador) {
    }

    /** Lo que informa la etapa «entró»: dónde está publicada la página y qué Pixel tiene activos. */
    public record Pagina(String dominio, String ruta, List<String> pixeles) {
    }

    // ------------------------------------------------------------------ lo que ve la consola

    /** Una etapa en la consola, con su nombre en Meta y si ya tiene datos (para avisar al cambiarle el nombre). */
    public record EtapaVista(String nombre, String disparador, int orden, String evento, boolean conDatos) {
    }

    public record PublicadaVista(String dominio, String ruta, List<String> pixeles, Instant ultimaVisita) {
    }

    public record EnlacesVista(int whatsapp, int pago, int registro) {
    }

    /**
     * La sección «Medición en Meta y en el CRM».
     *
     * @param tipo           {@code SUBIDA} o {@code GENERADOR}
     * @param configurada    la landing subida ya tiene medición guardada (si no, lo que se ve es lo propuesto)
     * @param pixelesDelHtml los Pixel que inicia la página (la versión vigente)
     * @param pixelDelHtml   el Pixel viene en la página y queda fijo
     * @param pixelNombre    su nombre en Meta, si el CRM lo vio
     * @param generador      lo que informó el generador al publicar; {@code null} si se publicó antes de esta spec
     */
    public record Vista(String tipo, boolean configurada, List<String> pixelesDelHtml, List<String> eventosEstandar,
                        String pixelId, boolean pixelDelHtml, String pixelNombre, String prefijo,
                        List<EtapaVista> etapas, List<Disparadores.Opcion> disparadores,
                        List<Deteccion.Seccion> secciones, EnlacesVista enlaces, PublicadaVista publicada,
                        Integer revision, Integer version, MedicionDelGenerador generador) {
    }

    /** Lo que lleva {@code medicion.js}: nada de la persona, nada que no esté ya a la vista en la página. */
    public record ParaGuion(String codigo, int version, int revision, String pixel, boolean agregar,
                            List<String> pixelesHtml, String prefijo, List<EtapaGuardada> etapas, String formulario) {
    }

    private final VarianteRepository variantes;
    private final VersionRepository versiones;
    private final CampanaRepository campanas;
    private final AlmacenLandings almacen;
    private final JdbcClient jdbc;
    private final AuditoriaService auditoria;
    private final Clock reloj;
    /** La detección de las versiones subidas antes de V51, que no la tienen guardada. Son inmutables. */
    private final Map<String, Deteccion> detectadas = new ConcurrentHashMap<>();

    public MedicionVariantes(VarianteRepository variantes, VersionRepository versiones, CampanaRepository campanas,
                             AlmacenLandings almacen, JdbcClient jdbc, AuditoriaService auditoria, Clock reloj) {
        this.variantes = variantes;
        this.versiones = versiones;
        this.campanas = campanas;
        this.almacen = almacen;
        this.jdbc = jdbc;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ detección

    /** Lo que tiene el HTML de una subida (el montado: encauzado). Se guarda con la versión al subirla. */
    public static Deteccion detectar(String html, String enlacePago) {
        return DetectorMedicion.detectar(MontadorLanding.encauzar(html), enlacePago);
    }

    /** La detección de una versión subida: la guardada o, si es de antes de V51, la del HTML. Vacía en un sitio. */
    public Deteccion deteccion(Version version, Campana campana) {
        if (version == null || version.esSitio()) {
            return Deteccion.VACIA;
        }
        Deteccion guardada = Deteccion.leer(version.getDeteccion());
        if (guardada != null) {
            return guardada;
        }
        String clave = version.getId() + "|" + (campana.getEnlacePago() == null ? "" : campana.getEnlacePago());
        Deteccion d = detectadas.get(clave);
        if (d == null) {
            String html;
            try {
                html = new String(almacen.leer(version.getClaveObjeto()), StandardCharsets.UTF_8);
            } catch (RuntimeException almacenCaido) {
                // Sin el HTML no se sabe qué tiene: la página de la landing se sigue viendo, sin lo detectado.
                return Deteccion.VACIA;
            }
            d = detectar(html, campana.getEnlacePago());
            if (detectadas.size() >= MAX_CACHE) {
                detectadas.clear();
            }
            detectadas.put(clave, d);
        }
        return d;
    }

    // ------------------------------------------------------------------ leer

    public Optional<Configurada> configurada(UUID varianteId) {
        return jdbc.sql("select variante_id, pixel_id, pixel_origen, prefijo, etapas, revision, actualizado_en "
                        + "from crm.campana_medicion where variante_id = :v")
                .param("v", varianteId)
                .query((rs, i) -> new Configurada(rs.getObject("variante_id", UUID.class), rs.getString("pixel_id"),
                        rs.getString("pixel_origen"), rs.getString("prefijo"), etapas(rs.getString("etapas")),
                        rs.getInt("revision"), JdbcFechas.instante(rs, "actualizado_en")))
                .optional();
    }

    public Optional<PublicadaVista> publicada(UUID varianteId) {
        return jdbc.sql("select dominio, ruta, pixeles, ultima_visita from crm.campana_publicada where variante_id = :v")
                .param("v", varianteId)
                .query((rs, i) -> new PublicadaVista(rs.getString("dominio"), rs.getString("ruta"),
                        textos(rs.getString("pixeles")), JdbcFechas.instante(rs, "ultima_visita")))
                .optional();
    }

    /** El nombre del Pixel en Meta, si el CRM lo vio alguna vez en la lista de la cuenta. */
    public Optional<String> nombreDelPixel(String pixelId) {
        if (pixelId == null) {
            return Optional.empty();
        }
        return jdbc.sql("select nombre from crm.meta_pixel_lectura where pixel_id = :p and nombre is not null")
                .param("p", pixelId).query(String.class).optional();
    }

    /**
     * La sección de la consola para la variante. Con la vigente subida: lo detectado y la medición (guardada o
     * propuesta). Con la vigente del generador: lo que informó al publicar la aprobada (o la vigente).
     */
    public Vista vista(Variante variante, Campana campana, String nombreEvento, Optional<Version> vigente) {
        if (vigente.isPresent() && vigente.get().esSitio()) {
            Version delGenerador = variante.getVersionAprobada() == null ? vigente.get()
                    : versiones.findByVarianteIdAndNumero(variante.getId(), variante.getVersionAprobada())
                            .filter(Version::esSitio).orElse(vigente.get());
            MedicionDelGenerador g = MedicionDelGenerador.leer(delGenerador.getMedicion());
            String pixel = g == null ? null : g.pixelId();
            return new Vista("GENERADOR", g != null, List.of(), List.of(), pixel, false,
                    nombreDelPixel(pixel).orElse(null), g == null ? null : g.prefijo(),
                    g == null ? List.of() : g.etapas().stream()
                            .map(e -> new EtapaVista(e.nombre(), e.disparador(), e.orden(), e.evento(),
                                    conDatos(variante.getId(), e.evento())))
                            .toList(),
                    List.of(), List.of(), null, null, null, delGenerador.getNumero(), g);
        }
        Deteccion d = vigente.map(v -> deteccion(v, campana)).orElse(Deteccion.VACIA);
        Optional<Configurada> guardada = configurada(variante.getId());
        boolean delHtml = d.tienePixel();
        String pixel = delHtml ? d.pixeles().getFirst() : guardada.map(Configurada::pixelId).orElse(null);
        String prefijo = guardada.map(Configurada::prefijo)
                .orElseGet(() -> prefijoLibre(EtapasMeta.prefijoPropuesto(nombreEvento), pixel, variante.getId()));
        List<EtapaGuardada> etapas = guardada.map(Configurada::etapas).orElseGet(() -> propuestas(d));
        return new Vista("SUBIDA", guardada.isPresent(), d.pixeles(), d.eventos(), pixel, delHtml,
                nombreDelPixel(pixel).orElse(null), prefijo,
                etapas.stream().map(e -> {
                    String evento = EtapasMeta.evento(prefijo, e.nombre());
                    return new EtapaVista(e.nombre(), e.disparador(), e.orden(), evento,
                            guardada.isPresent() && conDatos(variante.getId(), evento));
                }).toList(),
                Disparadores.posibles(d), d.secciones(), new EnlacesVista(d.whatsapp(), d.pago(), d.registro()),
                publicada(variante.getId()).orElse(null), guardada.map(Configurada::revision).orElse(null),
                vigente.map(Version::getNumero).orElse(null), null);
    }

    /** Las de la marca que esta página puede cumplir. */
    static List<EtapaGuardada> propuestas(Deteccion d) {
        List<EtapaGuardada> lista = new ArrayList<>();
        for (String[] e : Disparadores.DE_LA_MARCA) {
            if (Disparadores.falta(e[1], d).isEmpty()) {
                lista.add(new EtapaGuardada(e[0], e[1], lista.size() + 1));
            }
        }
        return lista;
    }

    private boolean conDatos(UUID varianteId, String evento) {
        return jdbc.sql("select count(*) from crm.campana_etapa where variante_id = :v and evento = :e")
                .param("v", varianteId).param("e", evento).query(Long.class).single() > 0;
    }

    /** El propuesto, o con {@code _2}, {@code _3}… si otra landing ya lo usa con el mismo Pixel. */
    private String prefijoLibre(String propuesto, String pixel, UUID varianteId) {
        if (pixel == null) {
            return propuesto;
        }
        String candidato = propuesto;
        for (int n = 2; prefijoOcupado(candidato, pixel, varianteId) && n < 100; n++) {
            String sufijo = "_" + n;
            candidato = (propuesto.length() + sufijo.length() > 24 ? propuesto.substring(0, 24 - sufijo.length())
                    : propuesto) + sufijo;
        }
        return candidato;
    }

    private boolean prefijoOcupado(String prefijo, String pixel, UUID varianteId) {
        return jdbc.sql("select count(*) from crm.campana_medicion where pixel_id = :p and lower(prefijo) = :x "
                        + "and variante_id <> :v")
                .param("p", pixel).param("x", prefijo.toLowerCase(Locale.ROOT)).param("v", varianteId)
                .query(Long.class).single() > 0;
    }

    // ------------------------------------------------------------------ guardar

    /**
     * Guarda la medición de una landing subida (422 con cada campo en llano si algo no vale). Se aplica sola en la
     * próxima visita: {@code medicion.js} la lee del CRM. Si el HTML trae su Pixel, ese queda fijo.
     */
    @Transactional
    public Configurada guardar(UUID varianteId, Pedido pedido) {
        Variante variante = variantes.bloquear(varianteId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la variante " + varianteId));
        variante.exigirActiva();
        if (variante.getVersionVigente() == null) {
            throw new OperacionNoPermitidaException("Sube primero la página de la landing para configurar su medición");
        }
        Version vigente = versiones.findByVarianteIdAndNumero(varianteId, variante.getVersionVigente()).orElseThrow();
        if (vigente.esSitio()) {
            throw new OperacionNoPermitidaException("Las etapas de una landing del generador se cambian en el generador "
                    + "de landings");
        }
        Campana campana = campanas.findById(variante.getCampanaId()).orElseThrow();
        Deteccion d = deteccion(vigente, campana);
        if (vigente.getDeteccion() == null) {
            jdbc.sql("update crm.campana_version set deteccion = :d where id = :id")
                    .param("d", d.escribir()).param("id", vigente.getId()).update();
        }
        Pedido p = pedido == null ? new Pedido(null, null, List.of()) : pedido;
        Map<String, String> errores = new LinkedHashMap<>();

        String pixel;
        String origen;
        if (d.tienePixel()) {
            pixel = d.pixeles().getFirst();
            origen = ORIGEN_HTML;
        } else if (p.pixelId() == null || p.pixelId().isBlank()) {
            pixel = null;
            origen = ORIGEN_NINGUNO;
        } else {
            pixel = p.pixelId().strip();
            origen = ORIGEN_CRM;
            if (!PIXEL.matcher(pixel).matches()) {
                errores.put("pixelId", "Escribe el número del Pixel: de 10 a 20 dígitos, sin letras.");
            }
        }

        String prefijo = p.prefijo() == null ? "" : p.prefijo().strip();
        if (!EtapasMeta.PREFIJO.matcher(prefijo).matches()) {
            errores.put("prefijo", "Usa de 1 a 24 letras sin tilde, números o _.");
        } else if (pixel != null && prefijoOcupado(prefijo, pixel, varianteId)) {
            errores.put("prefijo", "Otra landing ya usa el prefijo «" + prefijo + "» con este Pixel: elige otro.");
        }

        List<EtapaPedida> pedidas = p.etapas() == null ? List.of() : p.etapas();
        if (pedidas.size() > EtapasMeta.MAX_ETAPAS) {
            errores.put("etapas", "Puedes medir hasta " + EtapasMeta.MAX_ETAPAS + " etapas.");
        }
        List<EtapaGuardada> etapas = new ArrayList<>();
        List<String> claves = new ArrayList<>();
        List<String> momentos = new ArrayList<>();
        for (int i = 0; i < pedidas.size(); i++) {
            EtapaPedida e = pedidas.get(i);
            String nombre = e == null || e.nombre() == null ? "" : e.nombre().strip().replaceAll("\\s+", " ");
            String disparador = e == null ? null : e.disparador();
            String clave = EtapasMeta.clave(nombre);
            String campo = "etapas." + i + ".";
            if (clave.isEmpty()) {
                errores.put(campo + "nombre", "Ponle un nombre con letras o números.");
            } else if (nombre.length() > EtapasMeta.MAX_NOMBRE) {
                errores.put(campo + "nombre", "Usa hasta " + EtapasMeta.MAX_NOMBRE + " letras.");
            } else if (EtapasMeta.evento(prefijo, nombre).length() > EtapasMeta.MAX_NOMBRE_EVENTO) {
                errores.put(campo + "nombre", "El nombre en Meta pasa de 50 letras: acórtalo o usa un prefijo más corto.");
            } else if (claves.contains(clave)) {
                errores.put(campo + "nombre", "Ya hay una etapa con este nombre.");
            }
            Optional<String> falta = Disparadores.falta(disparador, d);
            if (falta.isPresent()) {
                errores.put(campo + "disparador", falta.get());
            } else if (momentos.contains(disparador)) {
                errores.put(campo + "disparador", "Otra etapa ya cuenta en este momento: elige otro.");
            }
            claves.add(clave);
            momentos.add(disparador);
            etapas.add(new EtapaGuardada(nombre, disparador, i + 1));
        }
        if (!errores.isEmpty()) {
            throw new CamposInvalidosException(errores);
        }

        Instant ahora = reloj.instant();
        Optional<Configurada> antes = configurada(varianteId);
        int revision = antes.map(c -> c.revision() + 1).orElse(1);
        String etapasJson = JSON.writeValueAsString(etapas);
        try {
            if (antes.isPresent()) {
                jdbc.sql("update crm.campana_medicion set pixel_id = :p, pixel_origen = :o, prefijo = :x, etapas = :e, "
                                + "revision = :r, actualizado_en = :t where variante_id = :v")
                        .param("p", pixel).param("o", origen).param("x", prefijo).param("e", etapasJson)
                        .param("r", revision).param("t", Timestamp.from(ahora)).param("v", varianteId).update();
            } else {
                jdbc.sql("insert into crm.campana_medicion (variante_id, pixel_id, pixel_origen, prefijo, etapas, "
                                + "revision, actualizado_en) values (:v, :p, :o, :x, :e, :r, :t)")
                        .param("v", varianteId).param("p", pixel).param("o", origen).param("x", prefijo)
                        .param("e", etapasJson).param("r", revision).param("t", Timestamp.from(ahora)).update();
            }
        } catch (DataIntegrityViolationException choque) {
            throw new CamposInvalidosException(Map.of("prefijo",
                    "Otra landing ya usa el prefijo «" + prefijo + "» con este Pixel: elige otro."));
        }
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("pixel", pixel);
        detalle.put("origen", origen);
        detalle.put("prefijo", prefijo);
        detalle.put("etapas", etapas.stream().map(e -> EtapasMeta.evento(prefijo, e.nombre())).toList());
        detalle.put("revision", revision);
        auditoria.registrar(ACTOR, Acciones.VARIANTE_MEDICION_GUARDADA, "VARIANTE", varianteId, null,
                JSON.writeValueAsString(detalle));
        return new Configurada(varianteId, pixel, origen, prefijo, etapas, revision, ahora);
    }

    // ------------------------------------------------------------------ la landing publicada

    /**
     * La configuración para {@code medicion.js} de la versión {@code numero}; vacía si la landing no existe, está
     * archivada, es del generador (mide con su kit), no tiene esa versión o no tiene medición.
     */
    @Transactional(readOnly = true)
    public Optional<ParaGuion> paraGuion(String codigo, int numero) {
        Optional<Variante> variante = variantes.findByCodigo(codigo).filter(v -> !v.archivada());
        if (variante.isEmpty()) {
            return Optional.empty();
        }
        Optional<Version> version = versiones.findByVarianteIdAndNumero(variante.get().getId(), numero)
                .filter(v -> !v.esSitio());
        Optional<Configurada> c = configurada(variante.get().getId());
        if (version.isEmpty() || c.isEmpty() || c.get().etapas().isEmpty()) {
            return Optional.empty();
        }
        Campana campana = campanas.findById(variante.get().getCampanaId()).orElseThrow();
        Deteccion d = deteccion(version.get(), campana);
        String pixel = d.tienePixel() ? d.pixeles().getFirst() : c.get().pixelId();
        return Optional.of(new ParaGuion(codigo, numero, c.get().revision(), pixel,
                pixel != null && !d.tienePixel(), d.pixeles(), c.get().prefijo(), c.get().etapas(), d.formulario()));
    }

    /** La etapa configurada con ese nombre en Meta, si la landing (subida) la tiene. */
    public Optional<EtapaGuardada> etapa(UUID varianteId, String evento) {
        return configurada(varianteId).flatMap(c -> c.etapas().stream()
                .filter(e -> EtapasMeta.evento(c.prefijo(), e.nombre()).equals(evento)).findFirst());
    }

    /** Dónde está publicada y qué Pixel tiene activos, como lo informó la última visita (solo landings subidas). */
    public void anotarPublicada(UUID varianteId, Pagina pagina) {
        if (pagina == null || pagina.dominio() == null || !DOMINIO.matcher(pagina.dominio().strip()).matches()) {
            return;
        }
        String dominio = pagina.dominio().strip().toLowerCase(Locale.ROOT);
        String ruta = pagina.ruta() == null || pagina.ruta().isBlank() ? "/" : pagina.ruta().strip();
        int corte = ruta.indexOf('?') >= 0 ? ruta.indexOf('?') : ruta.indexOf('#');
        if (corte >= 0) {
            ruta = ruta.substring(0, corte);
        }
        if (!ruta.startsWith("/")) {
            ruta = "/" + ruta;
        }
        if (ruta.length() > MAX_RUTA) {
            ruta = ruta.substring(0, MAX_RUTA);
        }
        List<String> pixeles = (pagina.pixeles() == null ? List.<String>of() : pagina.pixeles()).stream()
                .filter(x -> x != null && PIXEL.matcher(x).matches()).distinct().limit(10).toList();
        Timestamp ahora = Timestamp.from(reloj.instant());
        String pixelesJson = JSON.writeValueAsString(pixeles);
        int cambiadas = jdbc.sql("update crm.campana_publicada set dominio = :d, ruta = :r, pixeles = :p, "
                        + "ultima_visita = :t where variante_id = :v")
                .param("d", dominio).param("r", ruta).param("p", pixelesJson).param("t", ahora).param("v", varianteId)
                .update();
        if (cambiadas == 0) {
            try {
                jdbc.sql("insert into crm.campana_publicada (variante_id, dominio, ruta, pixeles, ultima_visita) "
                                + "values (:v, :d, :r, :p, :t)")
                        .param("v", varianteId).param("d", dominio).param("r", ruta).param("p", pixelesJson)
                        .param("t", ahora).update();
            } catch (DataIntegrityViolationException otraVisitaALaVez) {
                // Dos visitas a la vez: la otra ya la anotó.
            }
        }
    }

    // ------------------------------------------------------------------ Meta

    /** Los Pixel de una variante que se comparan con Meta: el configurado (o el del generador real) y los activos. */
    public Set<String> pixelesDeVariante(Variante variante) {
        Set<String> pixeles = new java.util.LinkedHashSet<>();
        configurada(variante.getId()).map(Configurada::pixelId).ifPresent(pixeles::add);
        delGenerador(variante).filter(MedicionDelGenerador::real).map(MedicionDelGenerador::pixelId)
                .ifPresent(pixeles::add);
        return pixeles;
    }

    /** Lo que informó el generador con la versión aprobada (o la vigente, si no hay aprobada). */
    public Optional<MedicionDelGenerador> delGenerador(Variante variante) {
        Integer numero = variante.getVersionAprobada() != null ? variante.getVersionAprobada()
                : variante.getVersionVigente();
        if (numero == null) {
            return Optional.empty();
        }
        return versiones.findByVarianteIdAndNumero(variante.getId(), numero).filter(Version::esSitio)
                .map(v -> MedicionDelGenerador.leer(v.getMedicion()));
    }

    /** La versión que manda es un sitio del generador. */
    public boolean esDelGenerador(Variante variante) {
        Integer numero = variante.getVersionAprobada() != null ? variante.getVersionAprobada()
                : variante.getVersionVigente();
        return numero != null && versiones.findByVarianteIdAndNumero(variante.getId(), numero)
                .map(Version::esSitio).orElse(false);
    }

    // ------------------------------------------------------------------ internos

    private static List<EtapaGuardada> etapas(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        return List.copyOf(JSON.readValue(json, new TypeReference<List<EtapaGuardada>>() { }));
    }

    private static List<String> textos(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        return List.copyOf(JSON.readValue(json, new TypeReference<List<String>>() { }));
    }
}
