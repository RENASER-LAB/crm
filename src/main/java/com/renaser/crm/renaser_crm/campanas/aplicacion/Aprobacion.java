package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.aplicacion.CampanaBloqueadaException.Motivo;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Revision;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Version;
import com.renaser.crm.renaser_crm.campanas.dominio.VersionRepository;
import com.renaser.crm.renaser_crm.campanas.infraestructura.AlmacenLandings;
import com.renaser.crm.renaser_crm.campanas.montaje.FragmentoHtml;
import com.renaser.crm.renaser_crm.campanas.montaje.MontadorLanding;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Mapeo, aprobación y HTML final (US3). Aquí se cumple la regla de la constitución VII: la IA
 * propone el mapeo y encuentra hallazgos, pero lo que se entrega lo aprueba una persona, con todo
 * lo abierto resuelto o descartado con motivo, y queda en la auditoría.
 *
 * <p>Las comprobaciones viven en {@link Situaciones.Situacion#motivos(boolean)}, las mismas que
 * pintan la etiqueta de la consola: si la consola dice «Lista para aprobar», aprobar funciona.
 */
@Service
public class Aprobacion {

    static final String ACTOR = GestionCampanas.ACTOR;
    /** Para el equipo, en llano (specs/011, T037): el detalle técnico (CORS_ORIGENES) está en deploy/landings.md. */
    static final String CORS = "Antes de ponerla en un anuncio, pide al equipo técnico que habilite el sitio donde la "
            + "publiques: si no, el navegador no deja que el registro llegue al CRM";

    /** @param urlPublica solo si es un sitio del generador (specs/010): donde lo sirve el CRM, para el anuncio */
    public record Resultado(UUID varianteId, int version, String endpointRegistro, String descarga,
                            String corsRecordatorio, String urlPublica) {

        public Resultado(UUID varianteId, int version, String endpointRegistro, String descarga, String corsRecordatorio) {
            this(varianteId, version, endpointRegistro, descarga, corsRecordatorio, null);
        }
    }

    public record HtmlFinal(String nombreArchivo, byte[] contenido) {
    }

    /** Lo que manda la consola por cada opción. {@code confirmado} ausente = confirmada si tiene día. */
    public record OpcionPedida(String etiqueta, UUID diaEventoId, Boolean confirmado) {
    }

    private final VarianteRepository variantes;
    private final CampanaRepository campanas;
    private final VersionRepository versiones;
    private final Situaciones situaciones;
    private final EventosDeCampanas eventos;
    private final AlmacenLandings almacen;
    private final MontadorLanding montador;
    private final ConfigDelRegistro registro;
    private final MapeoJson json;
    private final AuditoriaService auditoria;
    private final TransactionTemplate lectura;
    private final Clock reloj;
    private final PasosDeLanding pasos;

    public Aprobacion(VarianteRepository variantes, CampanaRepository campanas, VersionRepository versiones,
                      Situaciones situaciones, EventosDeCampanas eventos, AlmacenLandings almacen,
                      MontadorLanding montador, ConfigDelRegistro registro, MapeoJson json,
                      AuditoriaService auditoria, PlatformTransactionManager transacciones, Clock reloj,
                      PasosDeLanding pasos) {
        this.pasos = pasos;
        this.variantes = variantes;
        this.campanas = campanas;
        this.versiones = versiones;
        this.situaciones = situaciones;
        this.eventos = eventos;
        this.almacen = almacen;
        this.montador = montador;
        this.registro = registro;
        this.json = json;
        this.auditoria = auditoria;
        this.lectura = new TransactionTemplate(transacciones);
        this.lectura.setReadOnly(true);
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ mapeo

    /**
     * Una persona confirma a qué día va cada opción del selector de la vigente (FR-014). 422 si una
     * opción no está en el HTML vigente o el día no es del evento. Lo que no se manda se queda como
     * estaba; lo que usa la versión aprobada se conserva para que su descarga no cambie.
     */
    @Transactional
    public List<MapeoJson.Opcion> confirmarMapeo(UUID varianteId, List<OpcionPedida> pedidas) {
        Variante variante = variantes.bloquear(varianteId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la variante " + varianteId));
        variante.exigirActiva();
        Situaciones.Situacion s = situaciones.de(variante);
        if (s.vigente().isEmpty()) {
            throw new OperacionNoPermitidaException("La variante todavía no tiene HTML");
        }
        Map<String, MapeoJson.Opcion> actuales = Situaciones.porEtiqueta(s.mapeo());
        Map<String, OpcionPedida> porEtiqueta = new java.util.LinkedHashMap<>();
        for (OpcionPedida p : pedidas == null ? List.<OpcionPedida>of() : pedidas) {
            if (p == null || p.etiqueta() == null || !s.opciones().contains(p.etiqueta())) {
                throw new DatoInvalidoException("La opción «" + (p == null ? null : p.etiqueta())
                        + "» no está en el HTML vigente");
            }
            if (p.diaEventoId() != null && s.evento().dia(p.diaEventoId()).isEmpty()) {
                throw new DatoInvalidoException("El día " + p.diaEventoId() + " no es de este evento");
            }
            // FR-012 (specs/011): una landing usa las fechas de su campaña; para otra fecha, otra campaña.
            if (p.diaEventoId() != null && !deLaCampana(s.evento(), p.diaEventoId())) {
                throw new DatoInvalidoException("Esa fecha no es de esta campaña: las landings usan las fechas de su "
                        + "campaña. Para otra fecha, crea otra campaña.");
            }
            porEtiqueta.put(p.etiqueta(), p);
        }

        List<MapeoJson.Opcion> nuevo = new ArrayList<>();
        for (String opcion : s.opciones()) {
            OpcionPedida p = porEtiqueta.get(opcion);
            MapeoJson.Opcion antes = actuales.get(opcion);
            if (p == null) {
                nuevo.add(antes != null ? antes : new MapeoJson.Opcion(opcion, null, false, null));
            } else {
                boolean confirmado = p.diaEventoId() != null && (p.confirmado() == null || p.confirmado());
                nuevo.add(new MapeoJson.Opcion(opcion, p.diaEventoId(), confirmado,
                        antes != null && p.diaEventoId() != null && p.diaEventoId().equals(antes.diaEventoId())
                                ? antes.confianza() : null));
            }
        }
        opcionesAprobada(variante).stream()
                .filter(o -> !s.opciones().contains(o) && actuales.containsKey(o) && actuales.get(o).confirmado())
                .forEach(o -> nuevo.add(actuales.get(o)));

        variante.fijarMapeo(json.mapeo(nuevo), reloj.instant());
        auditoria.registrar(ACTOR, Acciones.VARIANTE_MAPEO_CONFIRMADO, "VARIANTE", varianteId, null,
                json.escribir(nuevo));
        return nuevo;
    }

    // ------------------------------------------------------------------ aprobar

    /** 409 con los motivos del contrato si algo falta (FR-015). Aprobar dos veces la misma versión no cambia nada. */
    @Transactional
    public Resultado aprobar(UUID varianteId, boolean confirmoRevisionManual) {
        Variante variante = variantes.bloquear(varianteId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la variante " + varianteId));
        Situaciones.Situacion s = situaciones.de(variante);
        List<Motivo> motivos = new ArrayList<>(s.motivos(confirmoRevisionManual));
        // specs/033: antes de aprobar, los pasos 3 (medición) y 4 (dónde vivirá, con su dominio habilitado).
        if (!s.archivada()) {
            motivos.addAll(pasos.motivosParaAprobar(s));
        }
        if (!motivos.isEmpty()) {
            throw new CampanaBloqueadaException(motivos);
        }
        int numero = s.vigente().orElseThrow().getNumero();
        variante.aprobar(numero, reloj.instant());
        pasos.alAprobar(varianteId);
        boolean sinIa = s.revision().getEstado() == Revision.Estado.NO_DISPONIBLE;
        auditoria.registrar(ACTOR, sinIa ? Acciones.VARIANTE_APROBADA_SIN_IA : Acciones.VARIANTE_APROBADA,
                "VARIANTE", varianteId, sinIa ? "CONFIRMO_REVISION_MANUAL" : null,
                "{\"version\":" + numero + ",\"revision\":\"" + s.revision().getId() + "\"}");
        if (s.vigente().orElseThrow().esSitio()) {
            // El sitio lo sirve el CRM en su dominio: no hay HTML que descargar ni CORS que abrir.
            return new Resultado(varianteId, numero, registro.endpointRegistro(), null, null,
                    "/l/" + variante.getCodigo() + "/");
        }
        return new Resultado(varianteId, numero, registro.endpointRegistro(),
                "/api/admin/variantes/" + varianteId + "/html-final", CORS);
    }

    // ------------------------------------------------------------------ html final

    private record Preparado(Version version, Variante variante, Campana campana, DatosEvento evento,
                             List<MapeoJson.Opcion> mapeo) {
    }

    /**
     * La versión <b>aprobada</b> montada en modo final (FR-016). Una v3 subida después no la toca:
     * lo desplegado sigue siendo lo que se puede volver a descargar. El HTML de diseño no se
     * modifica nunca (FR-018): esto se genera en cada descarga, igual cada vez.
     */
    public HtmlFinal htmlFinal(UUID varianteId) {
        return htmlFinal(varianteId, false);
    }

    /**
     * Como {@link #htmlFinal(UUID)}; con {@code paraPegar} sale sin {@code <!doctype>}, {@code <html>}, {@code <head>}
     * ni {@code <body>} ({@link FragmentoHtml}): el bloque de código de Systeme.io rechaza un documento completo.
     */
    public HtmlFinal htmlFinal(UUID varianteId, boolean paraPegar) {
        Preparado p = lectura.execute(estado -> {
            Variante variante = variantes.findById(varianteId)
                    .orElseThrow(() -> new RecursoNoEncontradoException("No existe la variante " + varianteId));
            if (variante.getVersionAprobada() == null) {
                throw new OperacionNoPermitidaException("La variante no tiene ninguna versión aprobada");
            }
            Campana campana = campanas.findById(variante.getCampanaId()).orElseThrow();
            Version version = versiones.findByVarianteIdAndNumero(varianteId, variante.getVersionAprobada()).orElseThrow();
            return new Preparado(version, variante, campana,
                    eventos.datos(campana),
                    json.mapeo(variante.getMapeoAprobado() != null ? variante.getMapeoAprobado()
                            : variante.getMapeo()));
        });
        if (p.version().esSitio()) {
            throw new OperacionNoPermitidaException("Esta variante es un sitio del generador: no se descarga, se publica en /l/"
                    + p.variante().getCodigo() + "/");
        }
        String montado = montarFinal(p);
        if (paraPegar) {
            montado = FragmentoHtml.paraPegar(montado);
        }
        auditoria.registrar(ACTOR, Acciones.VARIANTE_HTML_DESCARGADO, "VARIANTE", varianteId, null,
                "{\"version\":" + p.version().getNumero() + "}");
        return new HtmlFinal(slug(p.campana().getNombre()) + "-" + slug(p.variante().getNombre()) + "-v"
                + p.version().getNumero() + ".html", montado.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Una landing pegada o subida como un solo archivo, servida por el CRM en {@code /l/<código>/v<n>/} y en su «Ruta
     * URL» (deploy/landings-subdominio.md). La aprobada sale igual que {@link #htmlFinal(UUID)}: documento completo, con
     * la medición y el registro, sin dejar rastro en la auditoría (la pide cada visitante). Otra versión sale en modo
     * vista previa: se ve, pero no registra ni mide. Vacío si la versión no existe o es un sitio del generador.
     */
    public Optional<String> paginaPublica(UUID varianteId, int numero) {
        Preparado p = lectura.execute(estado -> {
            Variante variante = variantes.findById(varianteId).orElse(null);
            Version version = variante == null ? null
                    : versiones.findByVarianteIdAndNumero(varianteId, numero).orElse(null);
            if (version == null || version.esSitio() || version.getClaveObjeto() == null) {
                return null;
            }
            boolean aprobada = Integer.valueOf(numero).equals(variante.getVersionAprobada());
            Campana campana = campanas.findById(variante.getCampanaId()).orElseThrow();
            return new Preparado(version, variante, campana, eventos.datos(campana),
                    json.mapeo(aprobada && variante.getMapeoAprobado() != null ? variante.getMapeoAprobado()
                            : variante.getMapeo()));
        });
        if (p == null) {
            return Optional.empty();
        }
        if (!Integer.valueOf(numero).equals(p.variante().getVersionAprobada())) {
            String html = new String(almacen.leer(p.version().getClaveObjeto()), StandardCharsets.UTF_8);
            return Optional.of(montador.montar(new MontadorLanding.Entrada(html, MontadorLanding.Modo.VISTA_PREVIA,
                    Sesiones.de(json.textos(p.version().getOpciones()), p.mapeo(), p.evento(), false),
                    p.variante().getCodigo(), numero, registro.config(p.campana().getEventoId()),
                    new MontadorLanding.Medicion(p.campana().getEnlacePago()))));
        }
        return Optional.of(montarFinal(p));
    }

    private String montarFinal(Preparado p) {
        String html = new String(almacen.leer(p.version().getClaveObjeto()), StandardCharsets.UTF_8);
        return montador.montar(new MontadorLanding.Entrada(html, MontadorLanding.Modo.FINAL,
                Sesiones.de(json.textos(p.version().getOpciones()), p.mapeo(), p.evento(), true),
                p.variante().getCodigo(), p.version().getNumero(), registro.config(p.campana().getEventoId()),
                // Siempre con medición (specs/025): las marcas y un solo <script src=…/medicion.js?v=<n>>, esté o no
                // guardada. El Pixel y las etapas no van en el HTML (el guion los lee del CRM en cada visita), así que
                // guardarlos o cambiarlos después de pegar la página no pide volver a copiarla. Sin medición guardada,
                // medicion.js no hace nada.
                new MontadorLanding.Medicion(p.campana().getEnlacePago())));
    }

    /** El día es de la campaña; una campaña de todo el evento (sin días propios) admite cualquiera del evento. */
    static boolean deLaCampana(DatosEvento evento, UUID diaId) {
        boolean conDias = evento.diaCampana() != null || !evento.diasCampana().isEmpty();
        return !conDias || evento.dia(diaId).map(evento::esDeLaCampana).orElse(false);
    }

    private List<String> opcionesAprobada(Variante variante) {
        if (variante.getVersionAprobada() == null) {
            return List.of();
        }
        return versiones.findByVarianteIdAndNumero(variante.getId(), variante.getVersionAprobada())
                .map(v -> json.textos(v.getOpciones())).orElse(List.of());
    }

    /** «Riqueza · Mié 16» → {@code riqueza-mie-16}: sin tildes, espacios ni símbolos en el nombre del archivo. */
    static String slug(String texto) {
        String s = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return s.isEmpty() ? "landing" : s;
    }
}
