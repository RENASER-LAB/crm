package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.CodigosCampana;
import com.renaser.crm.renaser_crm.campanas.dominio.Revision;
import com.renaser.crm.renaser_crm.campanas.dominio.RevisionRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Version;
import com.renaser.crm.renaser_crm.campanas.dominio.VersionRepository;
import com.renaser.crm.renaser_crm.campanas.infraestructura.AlmacenLandings;
import com.renaser.crm.renaser_crm.campanas.medicion.MedicionDelGenerador;
import com.renaser.crm.renaser_crm.campanas.medicion.MedicionVariantes;
import com.renaser.crm.renaser_crm.campanas.montaje.MontadorLanding;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.campanas.revision.HuellaEvento;
import com.renaser.crm.renaser_crm.campanas.revision.LectorLanding;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Variantes y sus versiones (FR-002, FR-004…FR-006).
 *
 * <p><b>Subir una versión</b> va en tres tiempos, y el orden importa:
 * <ol>
 *   <li>se valida el archivo (413/415) y se compara con la vigente: si es el mismo, no pasa nada;</li>
 *   <li>se guarda en el almacén <b>fuera de transacción</b>: subir 5 MB a S3 con una fila bloqueada
 *       frenaría cualquier otra subida a la misma variante. Si el almacén falla, 502 y la base ni se
 *       enteró;</li>
 *   <li>en una transacción corta, con {@code FOR UPDATE} sobre la variante, se numera la versión,
 *       se abre la revisión {@code EN_CURSO} y se publica {@link VersionPorRevisar}. Dos subidas a la
 *       vez salen v2 y v3, nunca dos v2.</li>
 * </ol>
 * Si la base falla después del paso 2 queda un objeto huérfano en el almacén: no lo lee nadie y no
 * cuesta nada. Al revés (fila sin objeto) sería una versión que no se puede ver ni descargar.
 */
@Service
public class GestionVariantes {

    static final String ACTOR = GestionCampanas.ACTOR;
    static final int NOMBRE_MAX = 80;

    /** Resultado de una subida. {@code sinCambios}: era idéntica a la vigente y no se creó versión. */
    public record Subida(UUID varianteId, int numero, boolean sinCambios) {
    }

    private final VarianteRepository variantes;
    private final CampanaRepository campanas;
    private final VersionRepository versiones;
    private final RevisionRepository revisiones;
    private final CodigosCampana codigos;
    private final EventosDeCampanas eventos;
    private final AlmacenLandings almacen;
    private final LectorLanding lector;
    private final MontadorLanding montador;
    private final ConfigDelRegistro registro;
    private final MapeoJson json;
    private final CampanasProperties propiedades;
    private final AuditoriaService auditoria;
    private final ApplicationEventPublisher publicador;
    private final TransactionTemplate tx;
    private final Clock reloj;
    private final org.springframework.jdbc.core.simple.JdbcClient jdbc;
    private final DominioLandings dominios;

    public GestionVariantes(VarianteRepository variantes, CampanaRepository campanas, VersionRepository versiones,
                            RevisionRepository revisiones, CodigosCampana codigos, EventosDeCampanas eventos,
                            AlmacenLandings almacen, LectorLanding lector, MontadorLanding montador,
                            ConfigDelRegistro registro, MapeoJson json, CampanasProperties propiedades,
                            AuditoriaService auditoria, ApplicationEventPublisher publicador,
                            PlatformTransactionManager transacciones, Clock reloj,
                            org.springframework.jdbc.core.simple.JdbcClient jdbc, DominioLandings dominios) {
        this.jdbc = jdbc;
        this.dominios = dominios;
        this.variantes = variantes;
        this.campanas = campanas;
        this.versiones = versiones;
        this.revisiones = revisiones;
        this.codigos = codigos;
        this.eventos = eventos;
        this.almacen = almacen;
        this.lector = lector;
        this.montador = montador;
        this.registro = registro;
        this.json = json;
        this.propiedades = propiedades;
        this.auditoria = auditoria;
        this.publicador = publicador;
        this.tx = new TransactionTemplate(transacciones);
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ variantes

    @Transactional
    public Variante crear(UUID campanaId, String nombre, String saludoWa) {
        Campana campana = campanaActiva(campanaId);
        Variante variante = nueva(campana, nombre, saludoWa, null);
        auditoria.registrar(ACTOR, Acciones.VARIANTE_CREADA, "VARIANTE", variante.getId(), null,
                "{\"campana\":\"" + campanaId + "\"}");
        return variante;
    }

    /**
     * «Otra landing para otro anuncio» (specs/011, FR-023): un clic. Sin nombre se llama «Landing N»; hereda
     * días, sede y precios de su campaña y tiene su propio código (su enlace mide de dónde vino cada inscripción).
     * Con {@code prepararConIA} deja en cola su borrador; quien llama lo arranca al terminar la transacción
     * ({@link BorradoresIA#lanzarPendientes}).
     *
     * <p>Idempotente por {@code clave}: un reintento devuelve la misma landing. Las altas de una misma campaña van
     * en fila (bloqueo de la campaña), así dos clics no se pisan el número.
     */
    @Transactional
    public Variante crearOtra(UUID campanaId, UUID clave, String nombre, String saludoWa, boolean prepararConIA,
                              BorradoresIA borradores) {
        return crearOtra(campanaId, clave, nombre, saludoWa, prepararConIA, borradores, null);
    }

    /**
     * @param redCuentaId la cuenta de Meta desde la que se anuncia esta variante, de cualquier marca (spec 029, regla
     *                    15); {@code null} = sin cuenta. Misma landing, mismo formulario y mismo bot: solo cambia el
     *                    código, que es lo que distingue de dónde vino cada registro
     */
    @Transactional
    public Variante crearOtra(UUID campanaId, UUID clave, String nombre, String saludoWa, boolean prepararConIA,
                              BorradoresIA borradores, UUID redCuentaId) {
        if (clave == null) {
            throw new IllegalArgumentException("Falta la cabecera Idempotency-Key");
        }
        Campana campana = campanaActiva(campanaId);
        jdbc.sql("select id from crm.campana where id = :c for update").param("c", campanaId).query(UUID.class).list();
        List<UUID> previa = jdbc.sql("select entidad_id from crm.auditoria where accion = :a and clave = :k")
                .param("a", Acciones.VARIANTE_CREADA).param("k", clave.toString()).query(UUID.class).list();
        if (!previa.isEmpty()) {
            return variante(previa.getFirst());
        }
        String limpio = nombre == null || nombre.isBlank() ? landingLibre(campanaId) : nombre;
        Variante variante = nueva(campana, limpio, saludoWa, null);
        if (redCuentaId != null) {
            variante.anunciarDesde(cuentaQueAnuncia(redCuentaId));
        }
        auditoria.registrarConClave(ACTOR, Acciones.VARIANTE_CREADA, "VARIANTE", variante.getId(), clave.toString(),
                null, "{\"campana\":\"" + campanaId + "\",\"ia\":" + prepararConIA + "}");
        if (prepararConIA) {
            borradores.encolar(campanaId, variante.getId(), false);
        }
        return variante;
    }

    /** Comprueba que la cuenta exista y siga en el CRM (no «tombstone»): puede ser de cualquier marca. */
    private UUID cuentaQueAnuncia(UUID redCuentaId) {
        boolean existe = !jdbc.sql("select id from crm.red_cuenta where id = :id and tombstone = false")
                .param("id", redCuentaId).query(UUID.class).list().isEmpty();
        if (!existe) {
            throw new com.renaser.crm.renaser_crm.shared.RechazoConCodigoException(422, "cuenta_desconocida",
                    "Esa cuenta de Meta no existe o ya no está en el CRM: elige otra.");
        }
        return redCuentaId;
    }

    /** «Landing 2», «Landing 3»…: el primer número libre después de las que ya tiene (archivadas incluidas). */
    private String landingLibre(UUID campanaId) {
        List<Variante> suyas = variantes.findByCampanaIdOrderByCreadoEnAsc(campanaId);
        for (int n = suyas.size() + 1; ; n++) {
            String candidato = "Landing " + n;
            if (!variantes.existsByCampanaIdAndNombreIgnoreCase(campanaId, candidato)) {
                return candidato;
            }
        }
    }

    @Transactional
    public Variante editar(UUID varianteId, String nombre, String saludoWa) {
        Variante variante = variante(varianteId);
        String limpio = nombre == null ? variante.getNombre() : GestionCampanas.nombre(nombre, NOMBRE_MAX);
        // Solo si la frase cambia: no se rechaza una variante por la frase corta que el equipo ya tenía (A-02).
        if (!FraseDeEntrada.normalizar(saludoWa).equals(FraseDeEntrada.normalizar(variante.getSaludoWa()))) {
            FraseDeEntrada.exigirLargo(saludoWa);
        }
        boolean repetido = variantes.findByCampanaIdOrderByCreadoEnAsc(variante.getCampanaId()).stream()
                .anyMatch(v -> !v.getId().equals(varianteId) && v.getNombre().equalsIgnoreCase(limpio));
        if (repetido) {
            throw new OperacionNoPermitidaException("Ya hay una variante llamada «" + limpio + "» en esta campaña");
        }
        variante.editar(limpio, GestionCampanas.saludo(saludoWa), reloj.instant());
        auditoria.registrar(ACTOR, Acciones.VARIANTE_EDITADA, "VARIANTE", varianteId, null, null);
        return variante;
    }

    /**
     * La «Ruta URL» de la landing ({@link DominioLandings}) y el dominio donde se abre: vacía la quita. Sin dominio
     * pedido conserva el que tenía (o el principal). 409 {@code ruta_ocupada} si otra landing ya la usa en ese
     * dominio; si dos la piden a la vez, la restricción única de la base deja a una sola (también 409).
     */
    @Transactional
    public Variante fijarRutaUrl(UUID varianteId, String escrita, String dominioPedido) {
        String ruta = DominioLandings.normalizar(escrita);
        Variante variante = variante(varianteId);
        variante.exigirActiva();
        String dominio = ruta == null ? null
                : dominioPedido == null || dominioPedido.isBlank()
                        ? (variante.getDominioUrl() != null ? variante.getDominioUrl() : dominios.elegir(null))
                        : dominios.elegir(dominioPedido);
        if (Objects.equals(ruta, variante.getRutaUrl()) && Objects.equals(dominio, variante.getDominioUrl())) {
            return variante;
        }
        String suyo = dominios.deLaLanding(dominio);
        if (ruta != null && variantes.findAllByRutaUrl(ruta).stream()
                .anyMatch(o -> !o.getId().equals(varianteId) && Objects.equals(dominios.deLaLanding(o.getDominioUrl()), suyo))) {
            throw new ConflictoException("ruta_ocupada", "La ruta «" + ruta + "» ya la usa otra landing"
                    + (suyo == null ? "" : " en " + suyo) + ": elige otra");
        }
        variante.fijarRutaUrl(ruta, dominio, reloj.instant());
        variantes.flush();
        auditoria.registrar(ACTOR, Acciones.VARIANTE_EDITADA, "VARIANTE", varianteId, null,
                ruta == null ? "{\"rutaUrl\":null}"
                        : "{\"rutaUrl\":\"" + ruta + "\",\"dominio\":" + (dominio == null ? "null" : "\"" + dominio + "\"") + "}");
        return variante;
    }

    /** El HTML ya desplegado sigue registrando: la atribución lo marcará «desde archivada». */
    @Transactional
    public Variante archivar(UUID varianteId) {
        Variante variante = variante(varianteId);
        if (!variante.archivada()) {
            variante.archivar(reloj.instant());
            auditoria.registrar(ACTOR, Acciones.VARIANTE_ARCHIVADA, "VARIANTE", varianteId, null, null);
        }
        return variante;
    }

    /**
     * Una variante nueva con una copia del HTML vigente como v1 (US1 esc. 6), en la misma campaña o
     * en otra (de este evento o de otro). Se revisa desde cero y no hereda descartes ni mapeo: lo que
     * se descartó contra un evento no tiene por qué valer contra otro.
     */
    public Variante duplicar(UUID varianteId, UUID campanaDestinoId, String nombre) {
        Variante origen = variante(varianteId);
        Campana destino = campanaActiva(campanaDestinoId);
        Optional<Version> vigente = origen.getVersionVigente() == null ? Optional.empty()
                : versiones.findByVarianteIdAndNumero(origen.getId(), origen.getVersionVigente());
        byte[] contenido = vigente.map(v -> almacen.leer(v.getClaveObjeto())).orElse(null);

        UUID nuevaId = Uuid7.nuevo(reloj);
        String sha = contenido == null ? null : HuellaEvento.sha256(contenido);
        String clave = contenido == null ? null : clave(destino.getId(), nuevaId, 1, sha);
        if (contenido != null) {
            almacen.guardar(clave, contenido);
        }
        return tx.execute(estado -> {
            Variante copia = nueva(destino, nombre, origen.getSaludoWa(), origen.getId(), nuevaId);
            auditoria.registrar(ACTOR, Acciones.VARIANTE_DUPLICADA, "VARIANTE", copia.getId(), null,
                    "{\"origen\":\"" + origen.getId() + "\",\"campana\":\"" + destino.getId() + "\"}");
            if (contenido != null) {
                Variante bloqueada = variantes.bloquear(copia.getId()).orElseThrow();
                registrarVersion(bloqueada, destino, contenido, sha, clave);
            }
            return copia;
        });
    }

    // ------------------------------------------------------------------ versiones

    public Subida subirVersion(UUID varianteId, String nombreArchivo, byte[] recibido) {
        byte[] contenido = completarDocumento(recibido);
        validar(nombreArchivo, contenido);
        String sha = HuellaEvento.sha256(contenido);

        Variante variante = variante(varianteId);
        variante.exigirActiva();
        Campana campana = campanaActiva(variante.getCampanaId());
        if (esLaVigente(variante, sha)) {
            return new Subida(varianteId, variante.getVersionVigente(), true);
        }

        int prevista = variante.getVersionVigente() == null ? 1 : variante.getVersionVigente() + 1;
        String clave = clave(campana.getId(), varianteId, prevista, sha);
        almacen.guardar(clave, contenido);

        return tx.execute(estado -> {
            Variante bloqueada = variantes.bloquear(varianteId).orElseThrow();
            bloqueada.exigirActiva();
            // Otra subida pudo colarse entre la lectura y el bloqueo: se vuelve a comparar ya en exclusiva.
            if (esLaVigente(bloqueada, sha)) {
                return new Subida(varianteId, bloqueada.getVersionVigente(), true);
            }
            return new Subida(varianteId, registrarVersion(bloqueada, campana, contenido, sha, clave), false);
        });
    }

    /**
     * Sube un sitio de varias páginas hecho con el generador (specs/010) como versión nueva de la variante.
     *
     * <p>El generador lo compila con la base {@code /l/<código>/v<n>/}, así que tiene que saber de antemano
     * qué número le toca: lo manda en {@code numero} y, si otra subida se coló, se rechaza (409) para que
     * vuelva a compilar con el número nuevo. Los archivos se guardan antes que la base, como el HTML suelto;
     * la revisión es la de siempre, sobre el texto de todas las páginas.
     */
    public Subida subirSitio(UUID varianteId, int numero, byte[] zip) {
        return subirSitio(varianteId, numero, zip, null);
    }

    /**
     * Como {@link #subirSitio(UUID, int, byte[])}, con lo que informa el generador para compararla con Meta
     * (specs/025, AC-19): su Pixel, si se compiló con el real o el de prueba, el prefijo y las etapas. Se guarda con
     * la versión; {@code null} = un generador anterior, que no lo manda (la consola pide volver a publicarla).
     */
    public Subida subirSitio(UUID varianteId, int numero, byte[] zip, MedicionDelGenerador medicionDelGenerador) {
        if (medicionDelGenerador != null && !medicionDelGenerador.problemas().isEmpty()) {
            throw new DatoInvalidoException("La medición que mandó el generador no vale: "
                    + String.join("; ", medicionDelGenerador.problemas()));
        }
        Sitios.Desempacado sitio = Sitios.desempacar(zip);
        String sha = HuellaEvento.sha256(zip);
        Variante variante = variante(varianteId);
        variante.exigirActiva();
        Campana campana = campanaActiva(variante.getCampanaId());
        int prevista = variante.getVersionVigente() == null ? 1 : variante.getVersionVigente() + 1;
        if (numero != prevista) {
            throw new OperacionNoPermitidaException("Al sitio le toca la v" + prevista + ", no la v" + numero
                    + ": vuelve a compilarlo con /l/" + variante.getCodigo() + "/v" + prevista + "/");
        }
        String prefijo = prefijoSitio(campana.getId(), varianteId, prevista, sha);
        sitio.archivos().forEach((ruta, contenido) ->
                almacen.guardar(prefijo + ruta, contenido, Sitios.tipo(ruta).orElseThrow()));
        Sitios.Manifiesto manifiesto = new Sitios.Manifiesto(prefijo, sitio.paginas(), sitio.archivos().size(), zip.length);
        byte[] principal = sitio.archivos().get("index.html");

        return tx.execute(estado -> {
            Variante bloqueada = variantes.bloquear(varianteId).orElseThrow();
            bloqueada.exigirActiva();
            int ahoraToca = bloqueada.getVersionVigente() == null ? 1 : bloqueada.getVersionVigente() + 1;
            if (ahoraToca != numero) {
                throw new OperacionNoPermitidaException("Otra subida se adelantó: al sitio le toca la v" + ahoraToca);
            }
            Instant ahora = reloj.instant();
            Version version = versiones.save(new Version(Uuid7.nuevo(reloj), bloqueada.getId(), numero,
                    prefijo + "index.html", sha, principal.length, "[]", ACTOR, ahora, manifiesto.escribir(), null,
                    medicionDelGenerador == null ? null : medicionDelGenerador.escribir()));
            bloqueada.nuevaVigente(numero, ahora);
            auditoria.registrar(ACTOR, Acciones.VARIANTE_VERSION_SUBIDA, "VARIANTE", bloqueada.getId(), "SITIO",
                    "{\"version\":" + numero + ",\"sha256\":\"" + sha + "\",\"bytes\":" + zip.length
                            + ",\"archivos\":" + manifiesto.archivos() + "}");
            abrirRevision(bloqueada, campana, version);
            return new Subida(varianteId, numero, false);
        });
    }

    /**
     * Relanza la revisión de la vigente (202): una revisión nueva {@code EN_CURSO} con la huella de
     * ahora. Sirve para la desactualizada y para una que se quedó colgada por un reinicio.
     */
    public UUID relanzarRevision(UUID varianteId) {
        return tx.execute(estado -> {
            Variante variante = variante(varianteId);
            variante.exigirActiva();
            if (variante.getVersionVigente() == null) {
                throw new OperacionNoPermitidaException("La variante todavía no tiene HTML");
            }
            Campana campana = campanaActiva(variante.getCampanaId());
            Version vigente = versiones.findByVarianteIdAndNumero(varianteId, variante.getVersionVigente()).orElseThrow();
            return abrirRevision(variante, campana, vigente);
        });
    }

    /**
     * El HTML de una versión montado en modo vista previa: con el guion, pero sin POST. Se usa el
     * mapeo que haya (confirmado o propuesto) para que el selector se pueda probar antes de aprobar.
     */
    @Transactional(readOnly = true)
    public String vistaPrevia(UUID varianteId, int numero) {
        Variante variante = variante(varianteId);
        Campana campana = campanas.findById(variante.getCampanaId()).orElseThrow();
        Version version = versiones.findByVarianteIdAndNumero(varianteId, numero)
                .orElseThrow(() -> new RecursoNoEncontradoException("La variante no tiene la v" + numero));
        if (version.esSitio()) {
            // El sitio ya trae su registro; se muestra desde su dirección, en modo vista previa (no registra).
            return vistaPreviaDeSitio(variante.getCodigo(), numero);
        }
        DatosEvento evento = eventos.datos(campana);
        String html = new String(almacen.leer(version.getClaveObjeto()), StandardCharsets.UTF_8);
        return montador.montar(new MontadorLanding.Entrada(html, MontadorLanding.Modo.VISTA_PREVIA,
                Sesiones.de(json.textos(version.getOpciones()), json.mapeo(variante.getMapeo()), evento, false),
                // Con las mismas marcas que la página final (siempre con medición); en vista previa el guion no mide.
                variante.getCodigo(), numero, registro.config(campana.getEventoId()), new MontadorLanding.Medicion(campana.getEnlacePago())));
    }

    /** Un marco con la versión servida en {@code /l/<código>/v<n>/?rn_vista=1}: el kit no registra ni mide. */
    static String vistaPreviaDeSitio(String codigo, int numero) {
        return "<!doctype html><html lang=\"es\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" "
                + "content=\"width=device-width,initial-scale=1\"><style>html,body{margin:0;height:100%}"
                + "iframe{border:0;width:100%;height:100%;display:block}</style></head><body><iframe src=\"/l/"
                + codigo + "/v" + numero + "/?rn_vista=1\" title=\"Vista previa\"></iframe></body></html>";
    }

    // ------------------------------------------------------------------ internos

    /** Dentro de la transacción y con la variante bloqueada. Devuelve el número asignado. */
    private int registrarVersion(Variante variante, Campana campana, byte[] contenido, String sha, String clave) {
        int numero = variante.getVersionVigente() == null ? 1 : variante.getVersionVigente() + 1;
        Instant ahora = reloj.instant();
        String html = new String(contenido, StandardCharsets.UTF_8);
        String opciones = json.escribir(lector.leer(html).opciones());
        // Lo que tiene para medirlo (specs/025): Pixel, eventos estándar, secciones y enlaces.
        String deteccion = MedicionVariantes.detectar(html, campana.getEnlacePago()).escribir();
        Version version = versiones.save(new Version(Uuid7.nuevo(reloj), variante.getId(), numero, clave, sha,
                contenido.length, opciones, ACTOR, ahora, null, deteccion, null));
        variante.nuevaVigente(numero, ahora);
        auditoria.registrar(ACTOR, Acciones.VARIANTE_VERSION_SUBIDA, "VARIANTE", variante.getId(), null,
                "{\"version\":" + numero + ",\"sha256\":\"" + sha + "\",\"bytes\":" + contenido.length + "}");
        abrirRevision(variante, campana, version);
        return numero;
    }

    private UUID abrirRevision(Variante variante, Campana campana, Version version) {
        DatosEvento evento = eventos.datos(campana);
        Revision revision = revisiones.save(new Revision(Uuid7.nuevo(reloj), version.getId(),
                HuellaEvento.de(evento), reloj.instant()));
        publicador.publishEvent(new VersionPorRevisar(variante.getId(), revision.getId()));
        return revision.getId();
    }

    private Variante nueva(Campana campana, String nombre, String saludoWa, UUID duplicadaDe) {
        return nueva(campana, nombre, saludoWa, duplicadaDe, Uuid7.nuevo(reloj));
    }

    private Variante nueva(Campana campana, String nombre, String saludoWa, UUID duplicadaDe, UUID id) {
        campana.exigirActiva();
        String limpio = GestionCampanas.nombre(nombre, NOMBRE_MAX);
        FraseDeEntrada.exigirLargo(saludoWa);
        if (variantes.existsByCampanaIdAndNombreIgnoreCase(campana.getId(), limpio)) {
            throw new OperacionNoPermitidaException("Ya hay una variante llamada «" + limpio + "» en esta campaña");
        }
        return variantes.save(new Variante(id, campana.getId(), limpio, codigos.nuevo(),
                GestionCampanas.saludo(saludoWa), duplicadaDe, ACTOR, reloj.instant()));
    }

    private boolean esLaVigente(Variante variante, String sha) {
        return variante.getVersionVigente() != null
                && versiones.findByVarianteIdAndNumero(variante.getId(), variante.getVersionVigente())
                        .map(v -> v.getSha256().equals(sha)).orElse(false);
    }

    /** 413 si pasa del máximo; 415 si no se llama .html o no tiene pinta de HTML. */
    private void validar(String nombreArchivo, byte[] contenido) {
        if (contenido == null || contenido.length == 0) {
            throw new ArchivoRechazadoException("El archivo está vacío", false);
        }
        if (contenido.length > propiedades.maxBytes()) {
            throw new ArchivoRechazadoException("El HTML pesa " + (contenido.length + 1023) / 1024 + " KB y el máximo es "
                    + propiedades.maxBytes() / 1024 + " KB", true);
        }
        String nombre = nombreArchivo == null ? "" : nombreArchivo.toLowerCase(Locale.ROOT);
        if (!nombre.endsWith(".html") && !nombre.endsWith(".htm")) {
            throw new ArchivoRechazadoException("Solo se aceptan archivos .html", false);
        }
        String texto = new String(contenido, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        if (!texto.contains("<html") && !texto.contains("<body")) {
            throw new ArchivoRechazadoException("El archivo no parece HTML: no tiene <html> ni <body>", false);
        }
    }

    private static final java.util.regex.Pattern PARECE_HTML = java.util.regex.Pattern.compile(
            "<(div|section|form|main|style|header|footer|article|p|h[1-6]|span|a|img|script|link|meta)\\b");

    /**
     * Un fragmento —el bloque que marketing pega en Systeme.io: {@code <style>} + {@code <div>} +
     * {@code <script>}, sin {@code <html>} ni {@code <body>}— se guarda envuelto en un documento
     * completo, con UTF-8 y viewport de móvil. Así se ve en la vista previa, el montaje encuentra su
     * {@code </body>} y el HTML final se publica tal cual. Un documento completo no se toca.
     */
    public static byte[] completarDocumento(byte[] contenido) {
        if (contenido == null || contenido.length == 0) {
            return contenido;
        }
        String texto = new String(contenido, StandardCharsets.UTF_8);
        String bajo = texto.toLowerCase(Locale.ROOT);
        if (bajo.contains("<html") || bajo.contains("<body") || !PARECE_HTML.matcher(bajo).find()) {
            return contenido;
        }
        return ("<!doctype html>\n<html lang=\"es\">\n<head>\n<meta charset=\"utf-8\">\n"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n</head>\n<body>\n"
                + texto.strip() + "\n</body>\n</html>\n").getBytes(StandardCharsets.UTF_8);
    }

    /** Inmutable y legible: {@code campanas/{campaña}/{variante}/v{n}-{sha[0..12]}.html}. */
    /** Donde viven los archivos de un sitio: {@code campanas/<c>/<v>/v<n>-<sha12>/}. */
    static String prefijoSitio(UUID campanaId, UUID varianteId, int numero, String sha) {
        return "campanas/" + campanaId + "/" + varianteId + "/v" + numero + "-" + sha.substring(0, 12) + "/";
    }

    static String clave(UUID campanaId, UUID varianteId, int numero, String sha) {
        return "campanas/" + campanaId + "/" + varianteId + "/v" + numero + "-" + sha.substring(0, 12) + ".html";
    }

    private Variante variante(UUID varianteId) {
        return variantes.findById(varianteId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la variante " + varianteId));
    }

    private Campana campanaActiva(UUID campanaId) {
        Campana campana = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        campana.exigirActiva();
        return campana;
    }
}
