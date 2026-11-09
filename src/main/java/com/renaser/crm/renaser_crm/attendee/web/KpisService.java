package com.renaser.crm.renaser_crm.attendee.web;

import com.renaser.crm.renaser_crm.shared.EtiquetaMensaje;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.attendee.web.KpisResponse.Conteo;
import com.renaser.crm.renaser_crm.attendee.web.KpisResponse.Opcion;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * KPIs de ventas y del bot: el embudo de un evento, qué tal atiende el bot y la salud del canal.
 *
 * <p><b>Sólo lectura.</b> Todo sale de {@link KpisLector}; aquí se cuenta.
 *
 * <p><b>Criterios, porque cada número podría contarse de otra forma:</b>
 * <ul>
 *   <li>El rango son fechas de Lima, ambas incluidas. Por defecto, los últimos 30 días con hoy.</li>
 *   <li>El embudo es una <b>cohorte</b>: inscritos son los asistentes creados en el rango, y
 *       confirmados y asistieron se cuentan <i>de esos mismos</i>, aunque confirmaran o fueran después.
 *       Así cada paso está dentro del anterior y el porcentaje entre pasos tiene sentido.</li>
 *   <li>Confirmados sigue a {@link MetricasService} ({@code CONFIRMADO}, {@code ASISTIO},
 *       {@code RESPONDIO}) y suma a quien pasó por la puerta sin confirmar: entrar es la mejor
 *       confirmación.</li>
 *   <li>Conversaciones iniciadas no se filtra por evento: el primer «hola» no dice a qué evento
 *       viene. Es la boca del embudo para todos.</li>
 *   <li>Interesados son teléfonos, no mensajes: quien tocó el evento en el menú (su id va en el
 *       {@code boton_id}), quien empezó o terminó la inscripción por WhatsApp. Un texto libre
 *       («¿cuándo es el de Arequipa?») no se atribuye a un evento: haría falta entenderlo.</li>
 *   <li>Lo que «salió» excluye {@code FAILED}, {@code RECHAZADO}, {@code SUPRIMIDO} y
 *       {@code DIFERIDO}, igual que en Conversaciones.</li>
 *   <li>Orígenes de envío desconocidos (uno nuevo como {@code MENU}) se cuentan tal cual llegan: la
 *       lista no está cerrada. Solo {@code AGENDA} y {@code CONSOLA} no son el bot.</li>
 * </ul>
 */
@Service
public class KpisService {

    static final int DIAS_POR_DEFECTO = 30;
    static final int DIAS_MAXIMOS = 366;
    private static final int TOP = 10;

    private static final Set<String> NO_SALIERON = Set.of("FAILED", "RECHAZADO", "SUPRIMIDO", "DIFERIDO");
    private static final Set<String> FRENADOS = Set.of("RECHAZADO", "SUPRIMIDO");
    private static final Set<String> FALLOS = Set.of("FAILED", "RECHAZADO", "SUPRIMIDO");
    private static final Set<String> NO_SON_DEL_BOT = Set.of("AGENDA", "CONSOLA");
    private static final Set<String> CONFIRMADOS = Set.of("CONFIRMADO", "ASISTIO", "RESPONDIO");

    static final String PREFIJO_RESPUESTA = "bot:RESPUESTA:";
    static final String PREFIJO_EVENTO = "bot:EVENTO:";
    static final String PREFIJO_INSCRIBIRME = "bot:INSCRIBIRME";
    static final String PREFIJO_PERSONA = "bot:HABLAR_CON_PERSONA";

    private final KpisLector lector;
    private final EventoRepository eventos;
    private final Clock reloj;
    private final ZoneId zona;

    public KpisService(KpisLector lector, EventoRepository eventos, Clock reloj, ZoneId zona) {
        this.lector = lector;
        this.eventos = eventos;
        this.reloj = reloj;
        this.zona = zona;
    }

    @Transactional(readOnly = true)
    public KpisResponse calcular(UUID eventoId, LocalDate desdeDia, LocalDate hastaDia) {
        LocalDate hasta = hastaDia != null ? hastaDia : LocalDate.now(reloj.withZone(zona));
        LocalDate desde = desdeDia != null ? desdeDia : hasta.minusDays(DIAS_POR_DEFECTO - 1L);
        if (desde.isAfter(hasta)) {
            throw new IllegalArgumentException("La fecha «desde» (" + desde + ") es posterior a «hasta» (" + hasta + ").");
        }
        if (ChronoUnit.DAYS.between(desde, hasta) >= DIAS_MAXIMOS) {
            throw new IllegalArgumentException("El rango pasa de " + DIAS_MAXIMOS + " días.");
        }
        if (eventoId != null && !eventos.existsById(eventoId)) {
            throw new RecursoNoEncontradoException("No existe el evento " + eventoId);
        }
        Instant ini = desde.atStartOfDay(zona).toInstant();
        Instant fin = hasta.plusDays(1).atStartOfDay(zona).toInstant();

        List<Instant> conversaciones = lector.conversacionesCreadas(ini, fin);
        List<KpisLector.Inscrito> inscritos = lector.inscritos(ini, fin, eventoId);
        Map<UUID, String> canal = canalDeCadaUno(lector.consentimientos(ini, fin, eventoId));
        List<KpisLector.Toque> toques = lector.toquesDelBot(ini, fin);
        List<KpisLector.Envio> envios = lector.envios(ini, fin);
        List<KpisLector.InscripcionEnCurso> enCurso = lector.inscripcionesEnCurso(ini, fin, eventoId);

        // Inscripción por WhatsApp: terminadas son asistentes con consentimiento del chat.
        Set<String> terminadas = inscritos.stream()
                .filter(i -> "WHATSAPP".equals(canal.get(i.id())))
                .map(KpisLector.Inscrito::telefono).collect(Collectors.toSet());
        Set<String> empezadas = new HashSet<>(terminadas);
        enCurso.forEach(e -> empezadas.add(e.telefono()));
        if (eventoId == null) {
            // El paso de la inscripción no guarda el evento en outbox: solo vale sin filtro.
            envios.stream().filter(e -> "INSCRIPCION".equals(e.origen()))
                    .map(KpisLector.Envio::telefono).filter(Objects::nonNull).forEach(empezadas::add);
        }

        Set<String> interesados = new HashSet<>(empezadas);
        toques.stream().filter(t -> hablaDelEvento(t.botonId(), eventoId))
                .map(KpisLector.Toque::telefono).filter(Objects::nonNull).forEach(interesados::add);

        KpisResponse.Embudo embudo = new KpisResponse.Embudo(
                conversaciones.size(),
                interesados.size(),
                inscritos.size(),
                contar(inscritos.stream().map(i -> canal.getOrDefault(i.id(), "SIN_DATO")).toList(), Integer.MAX_VALUE),
                inscritos.stream().filter(i -> CONFIRMADOS.contains(i.estado()) || i.escaneos() > 0).count(),
                inscritos.stream().filter(i -> i.escaneos() > 0).count());

        return new KpisResponse(
                new KpisResponse.Rango(desde, hasta, eventoId, zona.getId()),
                embudo,
                bot(ini, fin, toques, envios, empezadas.size(), terminadas.size()),
                canal(envios, eventoId),
                serie(desde, hasta, inscritos, conversaciones),
                flujos(lector.recorridoDelBot(ini, fin, eventoId)));
    }

    // ------------------------------------------------------------------ flujos

    /**
     * Por flujo (respuesta de entrada): cuántas personas lo abrieron y cuántas de ellas tocaron
     * «Inscribirme» de ese evento en ese momento o después. Un teléfono cuenta una vez por flujo.
     */
    private KpisResponse.Flujos flujos(List<KpisLector.PasoRecorrido> pasos) {
        Map<UUID, Map<String, Instant>> entradas = new LinkedHashMap<>();
        Map<UUID, UUID> eventoDe = new HashMap<>();
        Map<String, List<KpisLector.PasoRecorrido>> inscribirme = new HashMap<>();
        for (KpisLector.PasoRecorrido p : pasos) {
            if ("FLUJO".equals(p.paso()) && p.respuestaId() != null && p.telefono() != null) {
                entradas.computeIfAbsent(p.respuestaId(), k -> new LinkedHashMap<>()).putIfAbsent(p.telefono(), p.creadoEn());
                eventoDe.putIfAbsent(p.respuestaId(), p.eventoId());
            } else if ("INSCRIBIRME".equals(p.paso()) && p.telefono() != null) {
                inscribirme.computeIfAbsent(p.telefono(), k -> new ArrayList<>()).add(p);
            }
        }
        Map<UUID, String> titulos = entradas.isEmpty() ? Map.of() : lector.titulosDeRespuestas();
        List<KpisResponse.Flujo> porFlujo = entradas.entrySet().stream()
                .map(e -> {
                    UUID evento = eventoDe.get(e.getKey());
                    long llegaron = e.getValue().entrySet().stream()
                            .filter(t -> inscribirme.getOrDefault(t.getKey(), List.of()).stream()
                                    .anyMatch(i -> Objects.equals(i.eventoId(), evento)
                                            && (t.getValue() == null || i.creadoEn() == null || !i.creadoEn().isBefore(t.getValue()))))
                            .count();
                    return new KpisResponse.Flujo(e.getKey().toString(),
                            titulos.getOrDefault(e.getKey(), "Respuesta borrada"), e.getValue().size(), llegaron);
                })
                .sorted(Comparator.comparingLong(KpisResponse.Flujo::personas).reversed()
                        .thenComparing(KpisResponse.Flujo::titulo))
                .limit(TOP)
                .toList();
        return new KpisResponse.Flujos(porFlujo,
                pasos.stream().filter(p -> "IA_RESPONDIO".equals(p.paso())).count(),
                pasos.stream().filter(p -> "IA_NO_SUPO".equals(p.paso())).count(),
                pasos.stream().filter(p -> "FLUJOS_OFRECIDOS".equals(p.paso())).count());
    }

    // ------------------------------------------------------------------ bot

    private KpisResponse.Bot bot(Instant ini, Instant fin, List<KpisLector.Toque> toques,
                                 List<KpisLector.Envio> envios, long empezadas, long terminadas) {
        Map<String, Long> entrantes = lector.entrantesPorTipo(ini, fin);
        List<String> origenesQueSalieron = envios.stream().filter(e -> salio(e.estado()))
                .map(e -> e.origen() == null ? "SIN_ORIGEN" : e.origen()).toList();

        List<Long> esperas = primerasRespuestas(lector.hilosNuevos(ini, fin));

        return new KpisResponse.Bot(
                entrantes.values().stream().mapToLong(Long::longValue).sum(),
                entrantes.getOrDefault("TEXTO", 0L),
                entrantes.getOrDefault("BOTON", 0L),
                contar(origenesQueSalieron, Integer.MAX_VALUE),
                origenesQueSalieron.stream().filter(o -> !NO_SON_DEL_BOT.contains(o)).count(),
                envios.stream().filter(e -> "FALLBACK".equals(e.origen())).count(),
                toques.stream().filter(t -> t.botonId().startsWith(PREFIJO_PERSONA))
                        .map(KpisLector.Toque::conversacionId).distinct().count(),
                mediana(esperas),
                esperas.size(),
                topMenu(toques),
                topRespuestas(toques),
                empezadas,
                terminadas);
    }

    /**
     * Segundos entre el primer mensaje de la persona y la primera respuesta que de verdad salió,
     * por conversación. Una plantilla anterior al primer mensaje (la confirmación de la landing) no
     * es una respuesta. Las conversaciones sin respuesta no entran.
     */
    static List<Long> primerasRespuestas(List<KpisLector.MensajeDeHilo> mensajes) {
        Map<UUID, Instant> primerEntrante = new HashMap<>();
        Map<UUID, Long> espera = new LinkedHashMap<>();
        for (KpisLector.MensajeDeHilo m : mensajes) {
            if (m.creadoEn() == null || espera.containsKey(m.conversacionId())) {
                continue;
            }
            if ("ENTRANTE".equals(m.direccion())) {
                primerEntrante.putIfAbsent(m.conversacionId(), m.creadoEn());
            } else if ("SALIENTE".equals(m.direccion()) && salio(m.estado())) {
                Instant desde = primerEntrante.get(m.conversacionId());
                if (desde != null && !m.creadoEn().isBefore(desde)) {
                    espera.put(m.conversacionId(), Duration.between(desde, m.creadoEn()).toSeconds());
                }
            }
        }
        return List.copyOf(espera.values());
    }

    /** Con un número par, la media de los dos del centro (hacia abajo: son segundos). */
    static Long mediana(List<Long> valores) {
        if (valores.isEmpty()) {
            return null;
        }
        List<Long> orden = valores.stream().sorted().toList();
        int medio = orden.size() / 2;
        return orden.size() % 2 == 1 ? orden.get(medio) : (orden.get(medio - 1) + orden.get(medio)) / 2;
    }

    /** Opciones del menú y de la lista de eventos. Las respuestas configuradas van en su propia tabla. */
    static List<Opcion> topMenu(List<KpisLector.Toque> toques) {
        Map<String, List<KpisLector.Toque>> porBoton = toques.stream()
                .filter(t -> !t.botonId().startsWith(PREFIJO_RESPUESTA))
                .collect(Collectors.groupingBy(KpisLector.Toque::botonId));
        return top(porBoton.entrySet().stream()
                .map(e -> new Opcion(e.getKey(), tituloVisible(e.getValue(), e.getKey()), e.getValue().size())));
    }

    private List<Opcion> topRespuestas(List<KpisLector.Toque> toques) {
        Map<UUID, String> titulos = lector.titulosDeRespuestas();
        Map<UUID, List<KpisLector.Toque>> porRespuesta = new HashMap<>();
        for (KpisLector.Toque t : toques) {
            UUID id = idDeRespuesta(t.botonId());
            if (id != null) {
                porRespuesta.computeIfAbsent(id, k -> new ArrayList<>()).add(t);
            }
        }
        return top(porRespuesta.entrySet().stream().map(e -> new Opcion(e.getKey().toString(),
                titulos.getOrDefault(e.getKey(), tituloVisible(e.getValue(), "Respuesta borrada")),
                e.getValue().size())));
    }

    /** {@code bot:RESPUESTA:<uuid>}; lo que no se entienda se ignora en vez de romper el panel. */
    static UUID idDeRespuesta(String botonId) {
        if (botonId == null || !botonId.startsWith(PREFIJO_RESPUESTA)) {
            return null;
        }
        String resto = botonId.substring(PREFIJO_RESPUESTA.length());
        int dos = resto.indexOf(':');
        try {
            return UUID.fromString(dos < 0 ? resto : resto.substring(0, dos));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * ¿Este toque habla del evento? Sin filtro, cualquier evento de la lista o «Inscribirme».
     * Con filtro, el botón tiene que llevar el id del evento.
     */
    static boolean hablaDelEvento(String botonId, UUID eventoId) {
        if (botonId == null) {
            return false;
        }
        if (eventoId == null) {
            return botonId.startsWith(PREFIJO_EVENTO) || botonId.startsWith(PREFIJO_INSCRIBIRME);
        }
        return botonId.toLowerCase(Locale.ROOT).contains(eventoId.toString());
    }

    /** El título que más veces vio la gente (el menú se edita: puede haber cambiado). */
    private static String tituloVisible(List<KpisLector.Toque> toques, String siNoHay) {
        return toques.stream().map(KpisLector.Toque::texto).filter(t -> t != null && !t.isBlank())
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()))
                .entrySet().stream()
                .max(Map.Entry.<String, Long>comparingByValue().thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
                .map(Map.Entry::getKey).orElse(siNoHay);
    }

    private static List<Opcion> top(java.util.stream.Stream<Opcion> opciones) {
        return opciones.sorted(Comparator.comparingLong(Opcion::veces).reversed().thenComparing(Opcion::titulo))
                .limit(TOP).toList();
    }

    // ------------------------------------------------------------------ canal

    /**
     * Con evento, solo los envíos a sus asistentes. Lo que el bot contesta a quien todavía no es
     * asistente no tiene evento y queda fuera.
     */
    private KpisResponse.Canal canal(List<KpisLector.Envio> todos, UUID eventoId) {
        List<KpisLector.Envio> envios = todos;
        if (eventoId != null) {
            Set<UUID> suyos = new HashSet<>(lector.asistentesDe(eventoId));
            envios = todos.stream().filter(e -> e.asistenteId() != null && suyos.contains(e.asistenteId())).toList();
        }
        List<String> motivos = envios.stream().filter(e -> FRENADOS.contains(e.estado()))
                .map(e -> e.motivo() == null || e.motivo().isBlank() ? "SIN_MOTIVO" : e.motivo()).toList();

        Map<String, long[]> porPlantilla = new HashMap<>();
        for (KpisLector.Envio e : envios) {
            if (e.plantilla() == null || e.plantilla().isBlank()) {
                continue;
            }
            long[] n = porPlantilla.computeIfAbsent(e.plantilla(), k -> new long[2]);
            n[1]++;
            if (FALLOS.contains(e.estado())) {
                n[0]++;
            }
        }
        List<KpisResponse.PlantillaFallos> plantillas = porPlantilla.entrySet().stream()
                .filter(e -> e.getValue()[0] > 0)
                .map(e -> new KpisResponse.PlantillaFallos(e.getKey(),
                        EtiquetaMensaje.dePlantilla(e.getKey()), e.getValue()[0], e.getValue()[1]))
                .sorted(Comparator.comparingLong(KpisResponse.PlantillaFallos::fallos).reversed()
                        .thenComparing(KpisResponse.PlantillaFallos::plantilla))
                .limit(TOP).toList();

        return new KpisResponse.Canal(envios.size(),
                contar(envios.stream().map(e -> e.estado() == null ? "SIN_ESTADO" : e.estado()).toList(), Integer.MAX_VALUE),
                contar(motivos, TOP), plantillas);
    }

    // ------------------------------------------------------------------ serie

    private List<KpisResponse.Dia> serie(LocalDate desde, LocalDate hasta, List<KpisLector.Inscrito> inscritos,
                                         List<Instant> conversaciones) {
        Map<LocalDate, Long> porDiaInscritos = porDia(inscritos.stream().map(KpisLector.Inscrito::creadoEn).toList());
        Map<LocalDate, Long> porDiaConversaciones = porDia(conversaciones);
        List<KpisResponse.Dia> dias = new ArrayList<>();
        for (LocalDate d = desde; !d.isAfter(hasta); d = d.plusDays(1)) {
            dias.add(new KpisResponse.Dia(d, porDiaInscritos.getOrDefault(d, 0L),
                    porDiaConversaciones.getOrDefault(d, 0L)));
        }
        return dias;
    }

    private Map<LocalDate, Long> porDia(List<Instant> instantes) {
        return instantes.stream().filter(Objects::nonNull)
                .collect(Collectors.groupingBy(i -> LocalDate.ofInstant(i, zona), Collectors.counting()));
    }

    // ------------------------------------------------------------------ utilidades

    /** El canal del primer consentimiento: es el que creó al asistente. */
    private static Map<UUID, String> canalDeCadaUno(List<KpisLector.Consentimiento> consentimientos) {
        Map<UUID, KpisLector.Consentimiento> primero = new HashMap<>();
        for (KpisLector.Consentimiento c : consentimientos) {
            primero.merge(c.asistenteId(), c, (a, b) ->
                    b.otorgadoEn() != null && (a.otorgadoEn() == null || b.otorgadoEn().isBefore(a.otorgadoEn())) ? b : a);
        }
        Map<UUID, String> canal = new HashMap<>();
        primero.forEach((id, c) -> canal.put(id, c.canal() == null ? "SIN_DATO" : c.canal()));
        return canal;
    }

    private static boolean salio(String estado) {
        return estado == null || !NO_SALIERON.contains(estado.toUpperCase(Locale.ROOT));
    }

    /** Cuenta cada valor, de más a menos (a igualdad, por orden alfabético). */
    static List<Conteo> contar(List<String> valores, int limite) {
        return valores.stream().collect(Collectors.groupingBy(Function.identity(), Collectors.counting()))
                .entrySet().stream()
                .map(e -> new Conteo(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingLong(Conteo::cantidad).reversed().thenComparing(Conteo::clave))
                .limit(limite).toList();
    }
}
