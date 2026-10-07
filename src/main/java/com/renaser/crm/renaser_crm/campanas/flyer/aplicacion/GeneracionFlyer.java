package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.attendee.EventoInfo;
import com.renaser.crm.renaser_crm.attendee.EventoInfoRepository;
import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import com.renaser.crm.renaser_crm.campanas.aplicacion.EventosDeCampanas;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DatosDelFlyer.Datos;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Generar el flyer con IA: <b>cuatro versiones a la vez, cada una con su ángulo y su diseño</b>
 * (specs/003, FR-001, FR-038, T027, T056 y T069, R15 y R20). Las tres primeras van una por ángulo; la
 * cuarta repite «El espejo», en el retrato.
 *
 * <ol>
 *   <li><b>Idempotente</b> por {@code (campaña, idPeticion)}: cada pieza guarda un {@code idPeticion}
 *   derivado del de la petición. Repetirla —doble clic, reintento— devuelve las que ya existen y solo
 *   vuelve a llamar por las piezas que faltaron (FR-033).</li>
 *   <li>Una campaña archivada no genera (409, FR-035).</li>
 *   <li><b>Antes de llamar a la IA</b> comprueba FR-004: sin un día con fecha, hora de inicio y sede,
 *   422 con lo que falta y ninguna llamada.</li>
 *   <li><b>En curso</b>: mientras se generan las de una campaña, otra petición da 409 y no llama a la
 *   IA. Si no, un doble clic que llega antes de que termine el primero pagaría otras cuatro
 *   (análisis del 07/10, U1). El CRM corre en una sola instancia: basta un mapa en memoria, como en
 *   {@code FondoFlyer}.</li>
 *   <li>Pide los cuatro textos al redactor <b>a la vez</b>, con hilos virtuales y fuera de cualquier
 *   transacción: tarda lo que la más lenta, hasta 45 s. Si una llamada llegó al agente y no hubo
 *   texto, su uso se registra igual, con costo desconocido si no lo informó.</li>
 *   <li>Comprueba cada texto con {@link ContenidoFlyer}. El que no cumple cuenta como fallido, y su
 *   costo queda registrado, porque la llamada se pagó (entrevista de T027).</li>
 *   <li>En una sola transacción guarda las que salieron, en el orden de {@link #ORDEN}: cada una con
 *   su número, el diseño de su pieza, su revisión con
 *   {@link RevisionFlyer}, su costo con {@link CostoIa} y su {@code FLYER_GENERADO}. Si la campaña no
 *   tenía ninguna versión ni ninguna en uso, entra en uso la primera sin hallazgos (FR-013).</li>
 *   <li>Si fallaron todas y no había ninguna de antes, 503 con el motivo de la primera. Si falló
 *   alguna, se devuelve con su ángulo, su diseño y su motivo, y si dos titulares salieron iguales, se
 *   avisa (FR-009).</li>
 * </ol>
 */
@Service
public class GeneracionFlyer {

    /**
     * Techo de palabras del titular entero (las dos mitades juntas) en el formato cuadrado, el más
     * estrecho: si cabe ahí, cabe en los tres. Es el de la maqueta con foto de UHGO, con 6 como ideal
     * (entrevista de T027).
     */
    public static final int TITULAR_MAX_PALABRAS = 8;

    static final String ACTOR = "consola";

    /** Una de las versiones de cada generación: el ángulo con que se escribe y el diseño en que se pinta. */
    public record Pieza(VersionFlyer.Angulo angulo, VersionFlyer.Diseno diseno) {
    }

    /**
     * Las piezas de cada generación, en el orden de los números y de la entrada en uso (FR-013, FR-038).
     * Las tres primeras, una por ángulo; la cuarta repite «El espejo» en el retrato (R20).
     */
    public static final List<Pieza> ORDEN = List.of(
            new Pieza(VersionFlyer.Angulo.ESPEJO, VersionFlyer.Diseno.EDITORIAL),
            new Pieza(VersionFlyer.Angulo.RECUPERA, VersionFlyer.Diseno.DORADO),
            new Pieza(VersionFlyer.Angulo.CASO, VersionFlyer.Diseno.CLARO),
            new Pieza(VersionFlyer.Angulo.ESPEJO, VersionFlyer.Diseno.RETRATO));

    /** La versión y si se acaba de crear ({@code false}: era una petición repetida). */
    public record Generada(VersionFlyer version, boolean nueva) {
    }

    /** Una pieza que no salió, con el motivo del redactor. Lleva el diseño: dos piezas comparten «El espejo». */
    public record Fallida(VersionFlyer.Angulo angulo, VersionFlyer.Diseno diseno, String motivo) {
    }

    /**
     * Lo que dejó una petición de generar: las versiones que existen para ella, en el orden de
     * {@link #ORDEN}; las que fallaron en esta llamada; si dos titulares salieron iguales (FR-009);
     * y si se creó alguna ({@code false}: era una petición repetida).
     */
    public record Generacion(List<VersionFlyer> versiones, List<Fallida> fallidas, boolean titularRepetido,
                             boolean nueva) {
    }

    /** Un texto que salió y pasó los límites, a punto de guardarse. */
    private record Listo(RedactorFlyer.Resultado resultado, ContenidoFlyer contenido) {
    }

    /** Campaña → petición que se está generando. */
    private final Map<UUID, UUID> enCurso = new ConcurrentHashMap<>();

    private final CampanaRepository campanas;
    private final FlyerRepository flyers;
    private final VersionFlyerRepository versiones;
    private final HallazgoFlyerRepository hallazgos;
    private final EventosDeCampanas eventos;
    private final EventoInfoRepository infoDeEventos;
    private final DatosDelFlyer datos;
    private final RedactorFlyer redactor;
    private final RevisionFlyer revision;
    private final CostoIa costo;
    private final AuditoriaService auditoria;
    private final CampanasProperties propiedades;
    private final ObjectMapper json;
    private final Clock reloj;
    private final TransactionTemplate transaccion;

    public GeneracionFlyer(CampanaRepository campanas, FlyerRepository flyers, VersionFlyerRepository versiones,
                           HallazgoFlyerRepository hallazgos, EventosDeCampanas eventos,
                           EventoInfoRepository infoDeEventos, DatosDelFlyer datos, RedactorFlyer redactor,
                           RevisionFlyer revision, CostoIa costo, AuditoriaService auditoria,
                           CampanasProperties propiedades, ObjectMapper json, Clock reloj,
                           PlatformTransactionManager transacciones) {
        this.campanas = campanas;
        this.flyers = flyers;
        this.versiones = versiones;
        this.hallazgos = hallazgos;
        this.eventos = eventos;
        this.infoDeEventos = infoDeEventos;
        this.datos = datos;
        this.redactor = redactor;
        this.revision = revision;
        this.costo = costo;
        this.auditoria = auditoria;
        this.propiedades = propiedades;
        this.json = json;
        this.reloj = reloj;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /**
     * @throws DatoNoProcesableException     422 sin {@code idPeticion}
     * @throws RecursoNoEncontradoException  404 si la campaña no existe
     * @throws OperacionNoPermitidaException 409 si está archivada o ya se está generando para ella
     * @throws FaltanDatosException          422 si no tiene un día completo; no se llamó a la IA
     * @throws RedactorNoDisponibleException 503 si no salió ninguna y no había ninguna de antes
     */
    public Generacion generar(UUID campanaId, UUID idPeticion) {
        if (idPeticion == null) {
            throw new DatoNoProcesableException("Falta el idPeticion");
        }
        Map<Pieza, VersionFlyer> hechas = new HashMap<>();
        for (Pieza pieza : ORDEN) {
            versiones.findByCampanaIdAndIdPeticion(campanaId, peticionDe(idPeticion, pieza))
                    .ifPresent(v -> hechas.put(pieza, v));
        }
        if (hechas.size() == ORDEN.size()) {
            return resultado(hechas, List.of(), false);
        }
        Campana campana = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        if (campana.getEstado() == Campana.Estado.ARCHIVADA) {
            throw new OperacionNoPermitidaException(
                    "La campaña está archivada: su flyer se puede ver y descargar, pero no generar");
        }
        Flyer flyer = flyers.findById(campanaId).orElse(null);
        Datos d = datos.de(campanaId, flyer == null ? null : flyer.getDiasAnunciados());
        if (!d.faltan().isEmpty()) {
            throw new FaltanDatosException(d.faltan());
        }
        if (enCurso.putIfAbsent(campanaId, idPeticion) != null) {
            throw new OperacionNoPermitidaException(
                    "Ya se está generando el flyer de esta campaña: espera a que termine");
        }
        try {
            List<Pieza> faltan = ORDEN.stream().filter(p -> !hechas.containsKey(p)).toList();
            Map<Pieza, RedactorFlyer.Resultado> resultados = redactarALaVez(campana, flyer, d, faltan);

            Map<Pieza, Listo> listos = new LinkedHashMap<>();
            List<Fallida> fallidas = new ArrayList<>();
            for (Pieza pieza : faltan) {
                RedactorFlyer.Resultado r = resultados.get(pieza);
                if (!r.disponible() || r.borrador() == null) {
                    if (r.llegoAlAgente()) {
                        // La llamada se hizo y pudo gastar: queda registrada aunque no haya texto, con su
                        // costo si lo informó y desconocido si no (FR-031, SC-006; análisis del 06/10).
                        costo.registrarTexto(campanaId, null, r.uso());
                    }
                    fallidas.add(new Fallida(pieza.angulo(), pieza.diseno(), r.motivo() == null ? "sin texto" : r.motivo()));
                    continue;
                }
                try {
                    listos.put(pieza, new Listo(r, r.borrador().comprobado()));
                } catch (ContenidoFlyer.Invalido e) {
                    costo.registrarTexto(campanaId, null, r.uso());
                    fallidas.add(new Fallida(pieza.angulo(), pieza.diseno(),
                            "el texto no cumplió los límites (" + e.getMessage() + ")"));
                }
            }
            if (listos.isEmpty() && hechas.isEmpty()) {
                throw new RedactorNoDisponibleException(fallidas.getFirst().motivo());
            }
            if (!listos.isEmpty()) {
                try {
                    transaccion.executeWithoutResult(estado -> guardar(campanaId, idPeticion, d, listos, hechas));
                } catch (DataIntegrityViolationException e) {
                    // Otra versión, por ejemplo una corrección a mano, tomó a la vez el mismo número.
                    throw new OperacionNoPermitidaException("Otra versión se guardó a la vez; vuelve a intentarlo");
                }
            }
            return resultado(hechas, fallidas, !listos.isEmpty());
        } finally {
            enCurso.remove(campanaId, idPeticion);
        }
    }

    /**
     * El {@code idPeticion} de una pieza, derivado del de la petición: así repetirla encuentra cada
     * versión sin cambiar la restricción única de V20 (R15). Lleva el diseño, porque dos piezas comparten
     * ángulo (R20).
     */
    static UUID peticionDe(UUID idPeticion, Pieza pieza) {
        return UUID.nameUUIDFromBytes((idPeticion + ":" + pieza.angulo() + ":" + pieza.diseno())
                .getBytes(StandardCharsets.UTF_8));
    }

    /** Las llamadas al redactor, a la vez. El redactor no lanza; si algo lanza igual, esa pieza falla. */
    private Map<Pieza, RedactorFlyer.Resultado> redactarALaVez(Campana campana, Flyer flyer, Datos d,
                                                               List<Pieza> piezas) {
        Map<Pieza, RedactorFlyer.Resultado> resultados = new HashMap<>();
        Map<Pieza, Future<RedactorFlyer.Resultado>> pendientes = new LinkedHashMap<>();
        try (ExecutorService hilos = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Pieza pieza : piezas) {
                RedactorFlyer.Peticion p = peticion(campana, flyer, d, pieza.angulo());
                pendientes.put(pieza, hilos.submit(() -> redactor.redactar(p)));
            }
            for (var pendiente : pendientes.entrySet()) {
                try {
                    resultados.put(pendiente.getKey(), pendiente.getValue().get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    resultados.put(pendiente.getKey(), RedactorFlyer.Resultado.sinLlamada("interrumpido"));
                } catch (Exception e) {
                    resultados.put(pendiente.getKey(), RedactorFlyer.Resultado.sinLlamada("error inesperado"));
                }
            }
        }
        return resultados;
    }

    private void guardar(UUID campanaId, UUID idPeticion, Datos d, Map<Pieza, Listo> listos,
                         Map<Pieza, VersionFlyer> hechas) {
        Instant ahora = reloj.instant();
        int numero = versiones.siguienteNumero(campanaId);
        Flyer flyer = flyers.findById(campanaId).orElse(null);
        // FR-013: solo en la primera tanda de la campaña, y si nada está en uso.
        boolean puedeEntrar = numero == 1 && (flyer == null || flyer.getVersionEnUsoId() == null);
        VersionFlyer aPonerEnUso = null;

        for (Pieza pieza : ORDEN) {
            Listo listo = listos.get(pieza);
            if (listo == null) {
                continue;
            }
            RedactorFlyer.Resultado r = listo.resultado();
            VersionFlyer.Angulo angulo = pieza.angulo();
            VersionFlyer.Diseno diseno = pieza.diseno();
            VersionFlyer version = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campanaId, numero, angulo,
                    diseno, json.writeValueAsString(listo.contenido()), r.fotoIdeal(), r.sinCaso(), r.titularSobra(),
                    peticionDe(idPeticion, pieza), ahora));

            List<RevisionFlyer.Encontrado> encontrados = revision.revisar(listo.contenido(), d.dias(), d.zona());
            for (RevisionFlyer.Encontrado e : encontrados) {
                hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), version.getId(), e.tipo(), Hallazgo.Severidad.BLOQUEANTE,
                        Hallazgo.Origen.DETERMINISTA, e.campo(), e.fragmento(), e.esperado()));
            }
            costo.registrarTexto(campanaId, version.getId(), r.uso());
            if (puedeEntrar && aPonerEnUso == null && encontrados.isEmpty()) {
                aPonerEnUso = version;
            }
            auditoria.registrar(ACTOR, Acciones.FLYER_GENERADO, "FLYER_VERSION", version.getId(), null,
                    "v" + numero + " · " + angulo + " · " + diseno
                            + (encontrados.isEmpty() ? "" : " · " + encontrados.size() + " hallazgos")
                            + (version == aPonerEnUso ? " · en uso" : ""));
            hechas.put(pieza, version);
            numero++;
        }
        if (aPonerEnUso != null) {
            Flyer enUso = flyer == null ? new Flyer(campanaId, ahora) : flyer;
            enUso.ponerEnUso(aPonerEnUso.getId(), ahora);
            flyers.save(enUso);
        }
    }

    private Generacion resultado(Map<Pieza, VersionFlyer> hechas, List<Fallida> fallidas, boolean nueva) {
        List<VersionFlyer> enOrden = ORDEN.stream().filter(hechas::containsKey).map(hechas::get).toList();
        return new Generacion(enOrden, List.copyOf(fallidas), titularRepetido(enOrden), nueva);
    }

    /** Dos de las versiones con el mismo titular entero, sin contar mayúsculas, tildes ni signos (FR-009). */
    private boolean titularRepetido(List<VersionFlyer> versiones) {
        Set<String> vistos = new HashSet<>();
        for (VersionFlyer v : versiones) {
            String titular = normalizado(v.getContenido());
            if (!titular.isEmpty() && !vistos.add(titular)) {
                return true;
            }
        }
        return false;
    }

    private String normalizado(String contenidoJson) {
        JsonNode c = json.readTree(contenidoJson);
        String titular = c.path("titular").asString("") + " " + c.path("titularAcento").asString("");
        String sinTildes = Normalizer.normalize(titular, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return sinTildes.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }

    private RedactorFlyer.Peticion peticion(Campana campana, Flyer flyer, Datos d, VersionFlyer.Angulo angulo) {
        String nombreEvento = eventos.evento(campana.getEventoId()).getNombre();
        List<String> info = infoDeEventos.findByEventoIdOrderByOrdenAsc(campana.getEventoId()).stream()
                .map(EventoInfo::getTexto)
                .filter(t -> t != null && !t.isBlank())
                .toList();
        List<RedactorFlyer.Dia> dias = d.dias().stream()
                .map(dia -> new RedactorFlyer.Dia(dia.fecha(), dia.inicio(), dia.fin(), dia.sede()))
                .toList();

        // FR-009 (T038): todo lo ya escrito para la campaña, de la más nueva a la más antigua. Las
        // «no sirve» van con su motivo como ejemplo de lo que no hay que repetir; las demás, como
        // titulares que no se repiten ni se parafrasean. Sin tope: cada una son unos 15 tokens.
        List<RedactorFlyer.Titular> anteriores = new ArrayList<>();
        List<RedactorFlyer.NoSirve> noSirve = new ArrayList<>();
        Set<String> vistos = new HashSet<>();
        for (VersionFlyer v : versiones.findByCampanaIdOrderByNumeroDesc(campana.getId())) {
            JsonNode c = json.readTree(v.getContenido());
            String titular = c.path("titular").asString("");
            String acento = c.path("titularAcento").asString("");
            if (titular.isBlank() || !vistos.add(titular + "|" + acento)) {
                continue;
            }
            if (v.getVeredicto() == VersionFlyer.Veredicto.NO_SIRVE) {
                noSirve.add(new RedactorFlyer.NoSirve(titular, acento, v.getMotivoValoracion()));
            } else {
                anteriores.add(new RedactorFlyer.Titular(titular, acento));
            }
        }
        return new RedactorFlyer.Peticion(angulo, new RedactorFlyer.Evento(nombreEvento, info), dias,
                new RedactorFlyer.Marca(propiedades.flyers().marca().nombre()),
                flyer == null ? null : flyer.getNombrePonente(), TITULAR_MAX_PALABRAS, anteriores, noSirve);
    }
}
