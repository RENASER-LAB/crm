package com.renaser.crm.renaser_crm.campanas.revision;

import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import com.renaser.crm.renaser_crm.campanas.aplicacion.EventosDeCampanas;
import com.renaser.crm.renaser_crm.campanas.aplicacion.MapeoJson;
import com.renaser.crm.renaser_crm.campanas.aplicacion.VersionPorRevisar;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.dominio.HallazgoRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Revision;
import com.renaser.crm.renaser_crm.campanas.dominio.RevisionRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Version;
import com.renaser.crm.renaser_crm.campanas.dominio.VersionRepository;
import com.renaser.crm.renaser_crm.campanas.infraestructura.AlmacenLandings;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Revisa cada versión nueva contra el evento (FR-008…FR-010) y deja el resultado en su revisión.
 *
 * <p><b>Cuándo</b>: después del commit de la subida ({@code AFTER_COMMIT}). Antes, la versión aún no
 * existiría para otra transacción; y dentro, la llamada a la IA (hasta 45 s) tendría la subida
 * esperando. Con {@code renaser.campanas.revision-async=true} corre en un hilo propio y la consola
 * sondea; en los tests corre en línea para leer el resultado sin esperar.
 *
 * <p><b>Cómo</b>, en tres tiempos, igual que la subida: leer lo necesario (transacción corta),
 * leer el HTML y preguntar a la IA (sin transacción: ninguna conexión de la base espera a S3 ni a
 * DeepSeek) y escribir el resultado (otra transacción corta).
 *
 * <p><b>Qué</b>: todos los {@link DetectorIncongruencias} (deterministas, siempre), y después la
 * IA con lo que ya se detectó, para que no lo repita. De la IA solo entra lo que cita un fragmento
 * que existe de verdad en el texto visible: un hallazgo sobre un texto inventado no se puede
 * corregir y enseña a desconfiar de la revisión.
 *
 * <p>Si el almacén no devuelve el HTML, la revisión se queda {@code EN_CURSO} y se relanza a mano:
 * cerrarla «no disponible» dejaría aprobar sin haber pasado ni lo determinista.
 */
@Component
public class RevisorLanding {

    private static final Logger log = LoggerFactory.getLogger(RevisorLanding.class);

    private final VarianteRepository variantes;
    private final CampanaRepository campanas;
    private final VersionRepository versiones;
    private final RevisionRepository revisiones;
    private final HallazgoRepository hallazgos;
    private final EventosDeCampanas eventos;
    private final AlmacenLandings almacen;
    private final LectorLanding lector;
    private final List<DetectorIncongruencias> detectores;
    private final DetectorFechas fechas;
    private final RevisorIa ia;
    private final MapeoJson json;
    private final CampanasProperties propiedades;
    private final TransactionTemplate lectura;
    private final TransactionTemplate escritura;
    private final Clock reloj;
    private final ExecutorService hilos;

    public RevisorLanding(VarianteRepository variantes, CampanaRepository campanas, VersionRepository versiones,
                          RevisionRepository revisiones, HallazgoRepository hallazgos, EventosDeCampanas eventos,
                          AlmacenLandings almacen, LectorLanding lector, List<DetectorIncongruencias> detectores,
                          DetectorFechas fechas, RevisorIa ia, MapeoJson json, CampanasProperties propiedades,
                          PlatformTransactionManager transacciones, Clock reloj) {
        this.variantes = variantes;
        this.campanas = campanas;
        this.versiones = versiones;
        this.revisiones = revisiones;
        this.hallazgos = hallazgos;
        this.eventos = eventos;
        this.almacen = almacen;
        this.lector = lector;
        this.detectores = List.copyOf(detectores);
        this.fechas = fechas;
        this.ia = ia;
        this.json = json;
        this.propiedades = propiedades;
        // REQUIRES_NEW: en AFTER_COMMIT la transacción de la subida sigue ligada al hilo pero ya
        // terminó; unirse a ella sería escribir en algo que nunca va a hacer commit.
        this.lectura = new TransactionTemplate(transacciones);
        this.lectura.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.lectura.setReadOnly(true);
        this.escritura = new TransactionTemplate(transacciones);
        this.escritura.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.reloj = reloj;
        AtomicInteger n = new AtomicInteger();
        // Dos a la vez bastan: son decenas de subidas al día y cada una espera casi todo el rato a la IA.
        this.hilos = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "revision-landing-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void alSubir(VersionPorRevisar evento) {
        if (propiedades.revisionAsync()) {
            hilos.execute(() -> revisarSinLanzar(evento.revisionId()));
        } else {
            revisarSinLanzar(evento.revisionId());
        }
    }

    @PreDestroy
    void cerrar() {
        hilos.shutdownNow();
    }

    private void revisarSinLanzar(UUID revisionId) {
        try {
            revisar(revisionId);
        } catch (RuntimeException e) {
            // Nunca hacia arriba: la subida ya hizo commit y el 201 ya es verdad. La revisión queda
            // EN_CURSO y la consola ofrece relanzarla.
            log.error("La revisión {} no terminó; queda EN_CURSO para relanzarla", revisionId, e);
        }
    }

    /** Punto de entrada también para quien quiera revisar a mano (tests, un futuro job). */
    public void revisar(UUID revisionId) {
        Contexto ctx = lectura.execute(estado -> contexto(revisionId));
        if (ctx == null) {
            return;
        }
        String html;
        try {
            // Un sitio del generador (specs/010) se revisa entero: las fechas pueden estar en cualquier
            // página y, con cuestionario, el formulario vive en registro/.
            html = ctx.version().esSitio()
                    ? com.renaser.crm.renaser_crm.campanas.aplicacion.Sitios.htmlParaRevisar(almacen,
                            com.renaser.crm.renaser_crm.campanas.aplicacion.Sitios.Manifiesto.leer(ctx.version().getSitio()))
                    : new String(almacen.leer(ctx.version().getClaveObjeto()), StandardCharsets.UTF_8);
        } catch (AlmacenLandings.AlmacenNoDisponibleException e) {
            log.warn("Revisión {}: el almacén no devolvió {}; queda EN_CURSO", revisionId,
                    ctx.version().getClaveObjeto());
            return;
        }
        LandingLeida landing = lector.leer(html);

        List<HallazgoPropuesto> deterministas = deterministas(landing, ctx.evento(), ctx.version().esSitio());
        RevisorIa.Resultado deIa = ia.revisar(landing, ctx.evento(),
                deterministas.stream().map(HallazgoPropuesto::fragmento).toList());
        List<HallazgoPropuesto> todos = new ArrayList<>(deterministas);
        todos.addAll(soloLiterales(deIa, landing, deterministas));
        List<MapeoJson.Opcion> propuesto = mapeoPropuesto(landing.opciones(), ctx.evento(), deIa);

        escritura.executeWithoutResult(estado -> guardar(revisionId, todos, deIa, propuesto));
    }

    // ------------------------------------------------------------------ pasos

    private record Contexto(Version version, DatosEvento evento) {
    }

    private Contexto contexto(UUID revisionId) {
        Optional<Revision> revision = revisiones.findById(revisionId);
        if (revision.isEmpty() || revision.get().getEstado() != Revision.Estado.EN_CURSO) {
            return null;
        }
        Version version = versiones.findById(revision.get().getVersionId()).orElseThrow();
        Variante variante = variantes.findById(version.getVarianteId()).orElseThrow();
        Campana campana = campanas.findById(variante.getCampanaId()).orElseThrow();
        return new Contexto(version, eventos.datos(campana));
    }

    private List<HallazgoPropuesto> deterministas(LandingLeida landing, DatosEvento evento, boolean sitio) {
        Map<String, HallazgoPropuesto> unicos = new LinkedHashMap<>();
        for (DetectorIncongruencias d : detectores) {
            // Un sitio del generador (specs/010) manda la fecha de su sesión por su cuenta: con una sola sesión
            // no hay selector y no hace falta. Nombre y WhatsApp se exigen igual.
            List<HallazgoPropuesto> propuestos = sitio && d instanceof DetectorFormulario f ? f.detectarEnSitio(landing) : d.detectar(landing, evento);
            for (HallazgoPropuesto h : propuestos) {
                unicos.putIfAbsent(h.tipo() + "|" + h.fragmento(), h);
            }
        }
        return List.copyOf(unicos.values());
    }

    /** De la IA, solo lo que cita un texto que existe y que no se detectó ya. */
    private static List<HallazgoPropuesto> soloLiterales(RevisorIa.Resultado deIa, LandingLeida landing,
                                                         List<HallazgoPropuesto> yaDetectados) {
        if (!deIa.disponible()) {
            return List.of();
        }
        List<HallazgoPropuesto> salida = new ArrayList<>();
        for (HallazgoPropuesto h : deIa.hallazgos()) {
            boolean literal = h.fragmento() != null && !h.fragmento().isBlank()
                    && landing.fragmentos().stream().anyMatch(f -> f.texto().contains(h.fragmento()));
            boolean repetido = yaDetectados.stream().anyMatch(d -> d.fragmento().equals(h.fragmento()))
                    || salida.stream().anyMatch(d -> d.tipo() == h.tipo() && d.fragmento().equals(h.fragmento()));
            if (!literal) {
                log.info("Hallazgo de la IA descartado: el fragmento «{}» no está en el HTML", h.fragmento());
            } else if (!repetido) {
                salida.add(h);
            }
        }
        return salida;
    }

    /**
     * Qué día es cada opción del selector. Primero el detector de fechas (confianza 1.0: lo leyó
     * del texto y el día existe); si no puede, lo que diga la IA siempre que el día sea del evento.
     * Nada llega confirmado: eso lo hace una persona.
     */
    private List<MapeoJson.Opcion> mapeoPropuesto(List<String> opciones, DatosEvento evento, RevisorIa.Resultado deIa) {
        List<MapeoJson.Opcion> salida = new ArrayList<>();
        for (String opcion : opciones) {
            Optional<DatosEvento.Dia> dia = fechas.diaDeOpcion(opcion, evento);
            if (dia.isPresent()) {
                salida.add(new MapeoJson.Opcion(opcion, dia.get().id(), false, 1.0));
                continue;
            }
            Optional<RevisorIa.Opcion> sugerida = deIa.mapeo().stream()
                    .filter(m -> opcion.equals(m.etiqueta()) && evento.dia(m.diaEventoId()).isPresent())
                    .findFirst();
            salida.add(sugerida
                    .map(m -> new MapeoJson.Opcion(opcion, m.diaEventoId(), false, m.confianza()))
                    .orElse(new MapeoJson.Opcion(opcion, null, false, null)));
        }
        return salida;
    }

    private void guardar(UUID revisionId, List<HallazgoPropuesto> propuestos, RevisorIa.Resultado deIa,
                         List<MapeoJson.Opcion> propuesto) {
        Revision revision = revisiones.findById(revisionId).orElseThrow();
        if (revision.getEstado() != Revision.Estado.EN_CURSO) {
            return;
        }
        Version version = versiones.findById(revision.getVersionId()).orElseThrow();
        Variante variante = variantes.bloquear(version.getVarianteId()).orElseThrow();

        // Lo abierto de pasadas anteriores de esta variante queda como historial: la nueva manda.
        List<UUID> anteriores = revisiones.findByVersionIdIn(
                        versiones.findByVarianteIdOrderByNumeroDesc(variante.getId()).stream().map(Version::getId).toList())
                .stream().map(Revision::getId).filter(id -> !id.equals(revisionId)).toList();
        if (!anteriores.isEmpty()) {
            hallazgos.findByRevisionIdInAndEstado(anteriores, Hallazgo.Estado.ABIERTO).forEach(Hallazgo::resolver);
        }

        for (HallazgoPropuesto h : propuestos) {
            hallazgos.save(new Hallazgo(Uuid7.nuevo(reloj), revisionId, h.tipo(), h.severidad(), h.origen(),
                    h.fragmento(), texto(h.esperado()), texto(h.sugerencia())));
        }
        Revision.Estado estado = !deIa.disponible() ? Revision.Estado.NO_DISPONIBLE
                : propuestos.isEmpty() ? Revision.Estado.SIN_HALLAZGOS : Revision.Estado.CON_HALLAZGOS;
        revision.terminar(estado, deIa.disponible() ? "DETERMINISTA+IA" : "DETERMINISTA",
                json.mapeo(propuesto), deIa.disponible() ? null : deIa.motivo(), reloj.instant());

        if (!variante.archivada() && variante.getVersionVigente() != null
                && variante.getVersionVigente() == version.getNumero()) {
            variante.fijarMapeo(json.mapeo(fusionar(propuesto, json.mapeo(variante.getMapeo()),
                    opcionesAprobada(variante))), reloj.instant());
        }
        log.info("Revisión {} de la variante {} v{}: {} ({} hallazgos)", revisionId, variante.getId(),
                version.getNumero(), estado, propuestos.size());
    }

    /**
     * El mapeo nuevo de la variante: lo confirmado se conserva si su etiqueta sigue en el HTML (una
     * v2 que solo corrige un texto no obliga a confirmar otra vez). También se conserva lo que usa
     * la versión aprobada, que se sigue descargando mientras la nueva no se apruebe.
     */
    static List<MapeoJson.Opcion> fusionar(List<MapeoJson.Opcion> propuesto, List<MapeoJson.Opcion> actual,
                                           List<String> deLaAprobada) {
        Map<String, MapeoJson.Opcion> confirmadas = new LinkedHashMap<>();
        actual.stream().filter(MapeoJson.Opcion::confirmado).forEach(o -> confirmadas.putIfAbsent(o.etiqueta(), o));
        List<MapeoJson.Opcion> salida = new ArrayList<>();
        for (MapeoJson.Opcion p : propuesto) {
            salida.add(confirmadas.getOrDefault(p.etiqueta(), p));
        }
        for (String etiqueta : deLaAprobada) {
            MapeoJson.Opcion c = confirmadas.get(etiqueta);
            if (c != null && salida.stream().noneMatch(o -> o.etiqueta().equals(etiqueta))) {
                salida.add(c);
            }
        }
        return salida;
    }

    private List<String> opcionesAprobada(Variante variante) {
        if (variante.getVersionAprobada() == null) {
            return List.of();
        }
        return versiones.findByVarianteIdAndNumero(variante.getId(), variante.getVersionAprobada())
                .map(v -> json.textos(v.getOpciones())).orElse(List.of());
    }

    private static String texto(String s) {
        return s == null ? "" : s;
    }
}
