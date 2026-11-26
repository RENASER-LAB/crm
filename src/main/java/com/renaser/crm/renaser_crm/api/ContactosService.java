package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.shared.EtiquetaMensaje;
import com.renaser.crm.renaser_crm.api.dto.ContactoFicha;
import com.renaser.crm.renaser_crm.api.dto.ContactoPage;
import com.renaser.crm.renaser_crm.api.dto.ContactoResumen;
import com.renaser.crm.renaser_crm.api.dto.TableroOportunidades;
import com.renaser.crm.renaser_crm.contactos.EtapasManuales;
import com.renaser.crm.renaser_crm.contactos.Etiquetas;
import com.renaser.crm.renaser_crm.contactos.EtiquetasYNotas;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink.Temperatura;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Contactos (la ficha 360 y su lista) y el pipeline de oportunidades, para la consola.
 *
 * <p>Todo sale de {@link IndiceContactos}: una persona es un teléfono, y sus filas de asistente,
 * interesado, conversación, etiquetas y supresión se juntan ahí. Este servicio solo decide qué se
 * enseña y en qué orden.
 */
@Service
public class ContactosService {

    private static final int TAMANO_MAXIMO = 200;
    private static final int MENSAJES_EN_FICHA = 5;
    private static final int MENSAJES_EN_LINEA = 50;
    private static final int LINEA_MAXIMO = 200;
    private static final Duration VENTANA = Duration.ofHours(24);
    private static final Pattern DESTINO = Pattern.compile("\"a\"\\s*:\\s*\"([A-Z_]+)\"");

    /** Los filtros de {@code /contactos}. Todos opcionales y combinados. */
    public record Filtro(String q, UUID eventoId, EtapaOportunidad etapa, String etiqueta,
                         Temperatura temperatura, UUID campanaId) {

        public Filtro(String q, UUID eventoId, EtapaOportunidad etapa, String etiqueta, Temperatura temperatura) {
            this(q, eventoId, etapa, etiqueta, temperatura, null);
        }

        Filtro sinEtapa() {
            return new Filtro(q, eventoId, null, etiqueta, temperatura, campanaId);
        }
    }

    private final IndiceContactos indices;
    private final ContactoLector lector;
    private final WhatsAppLector whatsapp;
    private final EtiquetasYNotas anotaciones;
    private final EtapasManuales manuales;
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final Clock reloj;

    public ContactosService(IndiceContactos indices, ContactoLector lector, WhatsAppLector whatsapp,
                            EtiquetasYNotas anotaciones, EtapasManuales manuales, JdbcClient jdbc,
                            ObjectMapper json, Clock reloj) {
        this.indices = indices;
        this.lector = lector;
        this.whatsapp = whatsapp;
        this.anotaciones = anotaciones;
        this.manuales = manuales;
        this.jdbc = jdbc;
        this.json = json;
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ lista

    @Transactional(readOnly = true)
    public ContactoPage listar(Filtro filtro, int page, int size) {
        IndiceContactos.Indice indice = indices.construir();
        int tamano = Math.clamp(size, 1, TAMANO_MAXIMO);

        List<IndiceContactos.Persona> candidatas = indice.personas().stream()
                .filter(p -> pasa(p, filtro.sinEtapa()))
                .toList();
        List<ContactoResumen> todas = candidatas.stream()
                .filter(p -> filtro.etapa() == null || p.etapa(filtro.eventoId()) == filtro.etapa())
                .sorted(Comparator.comparing(IndiceContactos.Persona::ultimaActividad,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .map(p -> resumen(p, filtro.eventoId()))
                .toList();

        Map<String, Long> conteos = new LinkedHashMap<>();
        conteos.put("todas", (long) candidatas.size());
        for (EtapaOportunidad e : EtapaOportunidad.values()) {
            conteos.put(e.name(), candidatas.stream().filter(p -> p.etapa(filtro.eventoId()) == e).count());
        }

        int desde = Math.min(Math.max(page, 0) * tamano, todas.size());
        int hasta = Math.min(desde + tamano, todas.size());
        return new ContactoPage(todas.subList(desde, hasta), todas.size(), conteos);
    }

    private static boolean pasa(IndiceContactos.Persona p, Filtro f) {
        if (f.eventoId() != null && !p.estaEnEvento(f.eventoId())) {
            return false;
        }
        if (f.etiqueta() != null && !p.etiquetas().contains(f.etiqueta())) {
            return false;
        }
        if (f.temperatura() != null && p.temperatura(f.eventoId()) != f.temperatura()) {
            return false;
        }
        if (f.campanaId() != null && !p.vieneDeCampana(f.eventoId(), f.campanaId())) {
            return false;
        }
        return f.q() == null || f.q().isBlank() || coincide(p, f.q());
    }

    private static boolean coincide(IndiceContactos.Persona p, String q) {
        String aguja = q.trim().toLowerCase(Locale.ROOT);
        String digitos = aguja.replaceAll("\\D", "");
        if (!digitos.isEmpty() && p.telefono().replaceAll("\\D", "").contains(digitos)) {
            return true;
        }
        return Stream.concat(p.asistentes().stream().map(ContactoLector.AsistenteFila::nombre),
                        p.interes().stream().map(ContactoLector.InteresadoFila::nombre))
                .filter(Objects::nonNull)
                .anyMatch(n -> n.toLowerCase(Locale.ROOT).contains(aguja));
    }

    private static ContactoResumen resumen(IndiceContactos.Persona p, UUID eventoId) {
        EtapaOportunidad etapa = p.etapa(eventoId);
        Temperatura temperatura = p.temperatura(eventoId);
        return new ContactoResumen(p.id(), Telefonos.enmascarar(p.telefono()), p.nombre(),
                etapa == null ? null : etapa.name(), temperatura == null ? null : temperatura.name(),
                p.oportunidades().stream()
                        .map(o -> new ContactoResumen.EventoEtapa(o.eventoId(), o.evento(), o.etapa().etapa().name(),
                                o.etapa().motivo() == null ? null : o.etapa().motivo().name(), o.origen()))
                        .toList(),
                p.etiquetas(), p.ultimaActividad(),
                p.conversacion() == null ? null : p.conversacion().id(), p.baja(), p.origen(eventoId));
    }

    // ------------------------------------------------------------------ ficha

    /** El teléfono de cualquier id que la consola tenga a mano; 404 si no es de nadie. */
    @Transactional(readOnly = true)
    public String telefonoDe(UUID clave) {
        return indices.resolver(indices.construir(), clave)
                .orElseThrow(() -> new RecursoNoEncontradoException("No encontramos a esa persona"));
    }

    @Transactional(readOnly = true)
    public ContactoFicha ficha(UUID clave) {
        IndiceContactos.Indice indice = indices.construir();
        String telefono = indices.resolver(indice, clave)
                .orElseThrow(() -> new RecursoNoEncontradoException("No encontramos a esa persona"));
        IndiceContactos.Persona p = indice.de(telefono).orElseThrow();
        Map<UUID, String> eventos = indice.eventos();

        List<UUID> ids = p.asistentes().stream().map(ContactoLector.AsistenteFila::id).toList();
        Map<UUID, ContactoLector.AsistenteFila> porId = p.asistentes().stream()
                .collect(Collectors.toMap(ContactoLector.AsistenteFila::id, Function.identity()));
        List<ContactoLector.ConsentimientoFila> consentimientos = lector.consentimientos(ids);
        List<ContactoLector.TicketFila> tickets = lector.tickets(ids);
        List<ContactoLector.EscaneoFila> escaneos = lector.escaneos(ids);
        List<ContactoLector.TransicionFila> transiciones = lector.transiciones(ids);
        Map<UUID, List<LocalDate>> dias = lector.dias(ids).stream().collect(Collectors.groupingBy(
                ContactoLector.DiaInscrito::asistenteId,
                Collectors.mapping(ContactoLector.DiaInscrito::fecha, Collectors.toList())));
        List<WhatsAppLector.Fila> hilo = p.conversacion() == null ? List.of()
                : whatsapp.deConversacion(p.conversacion().id());
        List<EtiquetasYNotas.Nota> notas = anotaciones.notas(telefono);
        Instant ahora = reloj.instant();

        Function<UUID, String> eventoDeAsistente = id -> {
            ContactoLector.AsistenteFila a = porId.get(id);
            return a == null ? null : eventos.get(a.eventoId());
        };

        List<ContactoFicha.Consentimiento> cons = consentimientos.stream()
                .map(c -> new ContactoFicha.Consentimiento(eventoDeAsistente.apply(c.asistenteId()), c.aceptado(),
                        c.textoVersion(), c.canalOrigen(), c.otorgadoEn(), c.revocadoEn()))
                .toList();

        List<ContactoFicha.Inscripcion> inscripciones = p.asistentes().stream()
                .sorted(Comparator.comparing(ContactoLector.AsistenteFila::creadoEn,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .map(a -> {
                    IndiceContactos.Oportunidad o = p.en(a.eventoId()).orElse(null);
                    return new ContactoFicha.Inscripcion(a.id(), a.eventoId(), eventos.get(a.eventoId()), a.estado(),
                            o == null ? null : o.etapa().etapa().name(),
                            o == null || o.etapa().motivo() == null ? null : o.etapa().motivo().name(),
                            o != null && o.manual() != null, a.creadoEn(), dias.getOrDefault(a.id(), List.of()),
                            tickets.stream().filter(t -> a.id().equals(t.asistenteId()))
                                    .map(t -> new ContactoFicha.Ticket(t.id(), t.fecha(), estadoTicket(t, ahora),
                                            t.emitidoEn(), t.escaneadoEn()))
                                    .toList());
                })
                .toList();

        List<ContactoFicha.Interes> interes = p.interes().stream()
                .sorted(Comparator.comparing(ContactoLector.InteresadoFila::ultimoContacto,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .map(i -> {
                    IndiceContactos.Oportunidad o = i.eventoId() == null ? null : p.en(i.eventoId()).orElse(null);
                    return new ContactoFicha.Interes(i.eventoId(), i.eventoId() == null ? null : eventos.get(i.eventoId()),
                            i.temperatura(), i.origen(), o == null ? null : o.etapa().etapa().name(),
                            o == null || o.etapa().motivo() == null ? null : o.etapa().motivo().name(),
                            o != null && o.manual() != null, i.primerContacto(), i.ultimoContacto(),
                            i.convertidoEn());
                })
                .toList();

        ContactoFicha.Conversacion conversacion = p.conversacion() == null ? null
                : new ContactoFicha.Conversacion(p.conversacion().id(),
                        p.conversacion().ultimoEntranteEn() != null
                                && p.conversacion().ultimoEntranteEn().plus(VENTANA).isAfter(ahora),
                        p.conversacion().ultimoEntranteEn(), p.ultimaActividad());

        List<ContactoFicha.MensajeCorto> ultimos = hilo.subList(Math.max(0, hilo.size() - MENSAJES_EN_FICHA),
                        hilo.size()).stream()
                .map(m -> new ContactoFicha.MensajeCorto(m.id(), m.direccion(), textoDe(m), m.estado(), m.creadoEn()))
                .toList()
                .reversed();

        Instant bajaDesde = p.suprimidoEn() != null ? p.suprimidoEn()
                : p.asistentes().stream().filter(a -> "BAJA".equals(a.estado()))
                        .map(ContactoLector.AsistenteFila::actualizadoEn).filter(Objects::nonNull)
                        .min(Comparator.naturalOrder()).orElse(null);

        Set<String> nombres = new LinkedHashSet<>();
        p.asistentes().stream().map(ContactoLector.AsistenteFila::nombre).filter(n -> n != null && !n.isBlank())
                .forEach(nombres::add);
        p.interes().stream().map(ContactoLector.InteresadoFila::nombre).filter(n -> n != null && !n.isBlank())
                .forEach(nombres::add);

        String email = p.asistentes().stream()
                .filter(a -> a.email() != null && !a.email().isBlank())
                .max(Comparator.comparing(ContactoLector.AsistenteFila::creadoEn,
                        Comparator.nullsFirst(Comparator.naturalOrder())))
                .map(ContactoLector.AsistenteFila::email).orElse(null);

        List<ContactoFicha.Evento> linea = linea(p, eventos, porId, transiciones, escaneos, hilo, notas, bajaDesde);

        return new ContactoFicha(p.id(), telefono, Telefonos.enmascarar(telefono), p.nombre(), List.copyOf(nombres),
                email, consentimientos.isEmpty() ? null : consentimientos.getFirst().canalOrigen(), p.baja(),
                bajaDesde, cons, inscripciones, interes, conversacion, ultimos, p.etiquetas(),
                notas.stream().map(n -> new ContactoFicha.Nota(n.id(), n.texto(), n.autor(), n.creadoEn())).toList(),
                linea, atribuciones(ids, porId, eventos), contactosRed(telefono), calificaciones(telefono), vip(ids));
    }

    /** Spec 042, A-01: quien tiene una orden de pago pagada. Leído por SQL: {@code pagos} no se importa desde aquí. */
    private boolean vip(List<UUID> asistentes) {
        return !asistentes.isEmpty() && jdbc.sql("select count(*) from crm.orden_pago where estado = 'PAGADA' and asistente_id in (:ids)")
                .param("ids", asistentes).query(Long.class).single() > 0;
    }

    /** Spec 041: lo que el agente calificó de esta persona, una fila por marca. Leído por SQL: {@code agente} no se importa desde aquí. */
    private List<ContactoFicha.Calificacion> calificaciones(String telefono) {
        return jdbc.sql("""
                select l.marca_id, m.nombre, l.temperatura, l.dolor_principal, l.negocio, l.notas, l.origen, l.actualizada_en
                from crm.lead_calificacion l join crm.marca m on m.id = l.marca_id where l.telefono_normalizado = ? order by m.nombre
                """).param(telefono).query((rs, n) -> new ContactoFicha.Calificacion(rs.getObject(1, UUID.class), rs.getString(2),
                rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7),
                com.renaser.crm.renaser_crm.shared.JdbcFechas.instante(rs, 8))).list();
    }

    /** Las fichas de red vinculadas a este teléfono (y no revocadas): de dónde vino por las redes. */
    private List<ContactoFicha.ContactoRed> contactosRed(String telefono) {
        return jdbc.sql("""
                select c.id, c.red, c.usuario, r.usuario as cuenta, k.nombre as campana, c.publicacion_externa,
                c.vinculado_en, c.unida_a, c.unida_en
                from crm.contacto_red c join crm.red_cuenta r on r.id = c.cuenta_id
                left join crm.campana k on k.id = c.campana_id
                where c.telefono_normalizado = ? and c.revocado_en is null
                order by (case when c.unida_a is null then 0 else 1 end), c.vinculado_en, c.id""")
                .param(telefono)
                .query((rs, i) -> new ContactoFicha.ContactoRed(rs.getObject("id", UUID.class), rs.getString("red"),
                        rs.getString("usuario"), rs.getString("cuenta"), rs.getString("campana"),
                        rs.getString("publicacion_externa"), com.renaser.crm.renaser_crm.shared.JdbcFechas.instante(rs, "vinculado_en"),
                        rs.getObject("unida_a", UUID.class), com.renaser.crm.renaser_crm.shared.JdbcFechas.instante(rs, "unida_en")))
                .list();
    }

    /**
     * Campaña, variante, versión y UTM de cada inscripción, de la más antigua a la más reciente.
     *
     * <p>Con SQL, como el resto de la ficha ({@link ContactoLector}): {@code api} no puede depender
     * de las entidades de {@code campanas}. Las columnas son las de V17.
     */
    private List<ContactoFicha.Atribucion> atribuciones(List<UUID> asistentes, Map<UUID, ContactoLector.AsistenteFila> porId,
                                                Map<UUID, String> eventos) {
        if (asistentes.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        select a.asistente_id, a.campana_id, c.nombre as campana, a.variante_id, v.nombre as variante,
                               a.version_numero, a.canal, a.utm, a.primera, a.desde_archivada, a.creado_en,
                               mo.nombre as marca_organizadora, rc.usuario as cuenta, mc.nombre as marca_cuenta
                        from crm.campana_atribucion a
                        join crm.campana c on c.id = a.campana_id
                        join crm.evento e on e.id = c.evento_id
                        left join crm.marca mo on mo.id = e.marca_id
                        left join crm.campana_variante v on v.id = a.variante_id
                        left join crm.red_cuenta rc on rc.id = v.red_cuenta_id
                        left join crm.marca mc on mc.id = rc.marca_id
                        where a.asistente_id in (:ids)
                        order by a.creado_en""")
                .param("ids", asistentes)
                .query((rs, n) -> {
                    UUID asistenteId = rs.getObject("asistente_id", UUID.class);
                    ContactoLector.AsistenteFila a = porId.get(asistenteId);
                    UUID eventoId = a == null ? null : a.eventoId();
                    java.sql.Timestamp creado = rs.getTimestamp("creado_en");
                    Number version = (Number) rs.getObject("version_numero");
                    return new ContactoFicha.Atribucion(asistenteId, eventoId, eventoId == null ? null : eventos.get(eventoId),
                            rs.getObject("campana_id", UUID.class), rs.getString("campana"),
                            rs.getObject("variante_id", UUID.class), rs.getString("variante"),
                            version == null ? null : version.intValue(), rs.getString("canal"), utm(rs.getString("utm")),
                            rs.getBoolean("primera"), rs.getBoolean("desde_archivada"),
                            creado == null ? null : creado.toInstant(), rs.getString("marca_organizadora"),
                            rs.getString("cuenta"), rs.getString("marca_cuenta"));
                })
                .list();
    }

    private Map<String, String> utm(String texto) {
        if (texto == null || texto.isBlank()) {
            return Map.of();
        }
        try {
            return json.readValue(texto, new TypeReference<Map<String, String>>() { });
        } catch (RuntimeException e) {
            return Map.of();
        }
    }

    private List<ContactoFicha.Evento> linea(IndiceContactos.Persona p, Map<UUID, String> eventos,
                                             Map<UUID, ContactoLector.AsistenteFila> porId,
                                             List<ContactoLector.TransicionFila> transiciones,
                                             List<ContactoLector.EscaneoFila> escaneos,
                                             List<WhatsAppLector.Fila> hilo, List<EtiquetasYNotas.Nota> notas,
                                             Instant bajaDesde) {
        List<ContactoFicha.Evento> linea = new ArrayList<>();
        Function<UUID, String> evento = id -> {
            String nombre = id == null ? null : eventos.get(id);
            return nombre == null ? "un evento" : nombre;
        };

        for (ContactoLector.AsistenteFila a : p.asistentes()) {
            linea.add(new ContactoFicha.Evento("INSCRIPCION", a.creadoEn(), "Se inscribió en " + evento.apply(a.eventoId()),
                    a.nombre()));
        }
        for (ContactoLector.InteresadoFila i : p.interes()) {
            linea.add(new ContactoFicha.Evento("INTERES", i.primerContacto(),
                    i.eventoId() == null ? "Nos escribió" : "Mostró interés en " + evento.apply(i.eventoId()),
                    origenLegible(i.origen()) + " · " + temperaturaLegible(i.temperatura())));
        }
        for (ContactoLector.TransicionFila t : transiciones) {
            ContactoLector.AsistenteFila a = porId.get(t.asistenteId());
            String destino = destino(t.detalle());
            linea.add(new ContactoFicha.Evento("CAMBIO_ESTADO", t.ocurridoEn(),
                    estadoLegible(destino), a == null ? null : evento.apply(a.eventoId())));
        }
        for (ContactoLector.EscaneoFila e : escaneos) {
            ContactoLector.AsistenteFila a = porId.get(e.asistenteId());
            linea.add(new ContactoFicha.Evento("ESCANEO", e.escaneadoEn(),
                    "Entró a " + (a == null ? "un evento" : evento.apply(a.eventoId())),
                    ("MANUAL".equals(e.modo()) ? "Registro manual en la puerta" : "Escaneó su QR")
                            + (e.fecha() == null ? "" : " · día " + e.fecha())));
        }
        for (WhatsAppLector.Fila m : hilo.subList(Math.max(0, hilo.size() - MENSAJES_EN_LINEA), hilo.size())) {
            boolean entrante = "ENTRANTE".equals(m.direccion());
            linea.add(new ContactoFicha.Evento(entrante ? "MENSAJE_ENTRANTE" : "MENSAJE_SALIENTE", m.creadoEn(),
                    entrante ? "Nos escribió" : "Le escribimos", recortar(textoDe(m))));
        }
        for (EtiquetasYNotas.Nota n : notas) {
            linea.add(new ContactoFicha.Evento("NOTA", n.creadoEn(), "Nota de " + n.autor(), recortar(n.texto())));
        }
        if (bajaDesde != null) {
            linea.add(new ContactoFicha.Evento("BAJA", bajaDesde, "Pidió no recibir más mensajes", null));
        }
        return linea.stream()
                .filter(e -> e.cuando() != null)
                .sorted(Comparator.comparing(ContactoFicha.Evento::cuando).reversed())
                .limit(LINEA_MAXIMO)
                .toList();
    }

    // ------------------------------------------------------------------ etiquetas y notas

    public List<String> etiquetar(UUID clave, String etiqueta) {
        return anotaciones.etiquetar(telefonoDe(clave), etiqueta);
    }

    public List<String> desetiquetar(UUID clave, String etiqueta) {
        return anotaciones.desetiquetar(telefonoDe(clave), etiqueta);
    }

    public ContactoFicha.Nota anotar(UUID clave, String texto, String autor) {
        EtiquetasYNotas.Nota n = anotaciones.anotar(telefonoDe(clave), texto, autor);
        return new ContactoFicha.Nota(n.id(), n.texto(), n.autor(), n.creadoEn());
    }

    public void borrarNota(UUID clave, UUID notaId) {
        anotaciones.borrarNota(telefonoDe(clave), notaId);
    }

    public List<EtiquetasYNotas.EtiquetaUso> etiquetasEnUso() {
        return anotaciones.enUso();
    }

    // ------------------------------------------------------------------ pipeline

    @Transactional(readOnly = true)
    public TableroOportunidades tablero(UUID eventoId) {
        return tablero(eventoId, null, null);
    }

    /**
     * El pipeline del evento, con filtros opcionales: {@code campanaId} deja solo a quienes llegaron
     * de esa campaña y {@code etapa} solo esa columna (las demás salen vacías, con total 0).
     */
    @Transactional(readOnly = true)
    public TableroOportunidades tablero(UUID eventoId, UUID campanaId, EtapaOportunidad etapa) {
        IndiceContactos.Indice indice = indices.construir();
        String nombre = indice.eventos().get(eventoId);
        if (nombre == null) {
            throw new RecursoNoEncontradoException("No existe el evento " + eventoId);
        }
        Map<EtapaOportunidad, List<TableroOportunidades.Tarjeta>> porEtapa = new LinkedHashMap<>();
        Arrays.stream(EtapaOportunidad.values()).forEach(e -> porEtapa.put(e, new ArrayList<>()));

        for (IndiceContactos.Persona p : indice.personas()) {
            p.en(eventoId)
                    .filter(o -> campanaId == null || (o.origen() != null && campanaId.equals(o.origen().campanaId())))
                    .filter(o -> etapa == null || o.etapa().etapa() == etapa)
                    .ifPresent(o -> porEtapa.get(o.etapa().etapa()).add(tarjeta(p, o)));
        }
        List<TableroOportunidades.Columna> columnas = porEtapa.entrySet().stream()
                .map(e -> new TableroOportunidades.Columna(e.getKey().name(), e.getKey().etiqueta(), e.getValue().size(),
                        e.getValue().stream().sorted(Comparator.comparing(TableroOportunidades.Tarjeta::desde,
                                Comparator.nullsLast(Comparator.reverseOrder()))).toList()))
                .toList();
        long total = columnas.stream().mapToLong(TableroOportunidades.Columna::total).sum();
        return new TableroOportunidades(eventoId, nombre, total, columnas);
    }

    private static TableroOportunidades.Tarjeta tarjeta(IndiceContactos.Persona p, IndiceContactos.Oportunidad o) {
        String nombre = o.asistente() != null ? o.asistente().nombre()
                : o.interes() != null && o.interes().nombre() != null ? o.interes().nombre() : p.nombre();
        Instant desde = Stream.of(o.asistente() == null ? null : o.asistente().actualizadoEn(),
                        o.interes() == null ? null : o.interes().ultimoContacto(),
                        o.manual() == null ? null : o.manual().creadoEn())
                .filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
        String motivoTexto = EtapaOportunidad.motivoLegible(o.etapa().motivo());
        if (o.manual() != null && o.manual().motivo() != null) {
            motivoTexto = motivoTexto == null ? o.manual().motivo() : motivoTexto + ": " + o.manual().motivo();
        }
        return new TableroOportunidades.Tarjeta(p.id(), nombre, Telefonos.enmascarar(p.telefono()),
                o.interes() == null ? null : o.interes().temperatura(),
                o.asistente() == null ? null : o.asistente().estado(),
                o.etapa().motivo() == null ? null : o.etapa().motivo().name(), motivoTexto, o.manual() != null,
                desde, p.conversacion() == null ? null : p.conversacion().id(), p.etiquetas(), o.origen());
    }

    /** «Perdido» a mano. La persona tiene que estar en ese evento: no se inventan oportunidades. */
    @Transactional
    public void marcarPerdida(UUID clave, UUID eventoId, String motivo, String autor) {
        String telefono = telefonoEnEvento(clave, eventoId);
        manuales.marcarPerdida(telefono, eventoId, motivo, autor);
    }

    /**
     * «Cita» o «Cliente» a mano. Idempotente; marcar una reemplaza a la otra y a «Perdido». La persona
     * tiene que estar en ese evento. {@code volver} la deshace.
     */
    @Transactional
    public void marcarEtapa(UUID clave, UUID eventoId, EtapaOportunidad etapa, String nota, String autor) {
        if (etapa != EtapaOportunidad.CITA && etapa != EtapaOportunidad.CLIENTE) {
            throw new IllegalArgumentException("A mano solo se marca CITA o CLIENTE (Perdido tiene su propia ruta)");
        }
        manuales.marcar(telefonoEnEvento(clave, eventoId), eventoId, etapa.name(), nota, autor);
    }

    @Transactional
    public void volver(UUID clave, UUID eventoId) {
        manuales.volver(telefonoEnEvento(clave, eventoId), eventoId);
    }

    private String telefonoEnEvento(UUID clave, UUID eventoId) {
        IndiceContactos.Indice indice = indices.construir();
        String telefono = indices.resolver(indice, clave)
                .orElseThrow(() -> new RecursoNoEncontradoException("No encontramos a esa persona"));
        if (!indice.de(telefono).map(p -> p.estaEnEvento(eventoId)).orElse(false)) {
            throw new RecursoNoEncontradoException("Esta persona no está en ese evento");
        }
        return telefono;
    }

    // ------------------------------------------------------------------ textos

    static String estadoTicket(ContactoLector.TicketFila t, Instant ahora) {
        if (t.escaneadoEn() != null) {
            return "USADO";
        }
        if (t.invalidadoEn() != null) {
            return "INVALIDADO";
        }
        if (t.expiraEn() != null && t.expiraEn().isBefore(ahora)) {
            return "VENCIDO";
        }
        return "VIGENTE";
    }

    static String destino(String detalle) {
        if (detalle == null) {
            return null;
        }
        Matcher m = DESTINO.matcher(detalle);
        return m.find() ? m.group(1) : null;
    }

    static String estadoLegible(String estado) {
        if (estado == null) {
            return "Cambió de estado";
        }
        return switch (estado) {
            case "REGISTRADO" -> "Quedó inscrito";
            case "CONFIRMADO" -> "Confirmó su asistencia";
            case "ASISTIO" -> "Asistió";
            case "RESPONDIO" -> "Respondió la encuesta";
            case "CANCELADO" -> "Canceló";
            case "NO_SHOW" -> "No vino";
            case "BAJA" -> "Se dio de baja";
            default -> "Pasó a " + estado;
        };
    }

    static String origenLegible(String origen) {
        if (origen == null) {
            return "Escribió";
        }
        return switch (origen) {
            case "MENU" -> "Tocó el evento en el menú";
            case "INSCRIPCION_A_MEDIAS" -> "Empezó a inscribirse";
            case "CONSULTA" -> "Escribió";
            case "REDES" -> "Llegó desde redes";
            default -> origen;
        };
    }

    static String temperaturaLegible(String t) {
        if (t == null) {
            return "sin temperatura";
        }
        return switch (t) {
            case "CALIENTE" -> "caliente";
            case "TIBIO" -> "tibio";
            case "FRIO" -> "frío";
            default -> t.toLowerCase(Locale.ROOT);
        };
    }

    private static String textoDe(WhatsAppLector.Fila m) {
        if (m.texto() != null && !m.texto().isBlank()) {
            return m.texto();
        }
        if (m.botonId() != null && !m.botonId().isBlank()) {
            return m.botonId();
        }
        if (m.plantilla() != null && !m.plantilla().isBlank()) {
            return EtiquetaMensaje.dePlantilla(m.plantilla());
        }
        return m.tipo();
    }

    private static String recortar(String texto) {
        if (texto == null) {
            return null;
        }
        return texto.length() <= 140 ? texto : texto.substring(0, 139) + "…";
    }

    /** Para que el controlador valide sin duplicar la regla. */
    static String etiquetaParaFiltro(String cruda) {
        return Etiquetas.paraFiltro(cruda);
    }
}
