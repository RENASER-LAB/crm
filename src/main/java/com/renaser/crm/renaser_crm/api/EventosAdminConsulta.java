package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.shared.EtiquetaMensaje;
import com.renaser.crm.renaser_crm.api.dto.EventoAdminResumen;
import com.renaser.crm.renaser_crm.api.dto.EventoDetalle;
import com.renaser.crm.renaser_crm.api.dto.TableroEvento;
import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.ConfiguracionDeEventos;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoInfoRepository;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.attendee.GestionEventos;
import com.renaser.crm.renaser_crm.attendee.NumerosDeEvento;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lo que la consola lee de un evento: la lista, su ficha y su tablero. */
@Service
public class EventosAdminConsulta {

    private static final Map<Estado, String> ETIQUETAS_ESTADO = new LinkedHashMap<>();

    static {
        ETIQUETAS_ESTADO.put(Estado.REGISTRADO, "Registrado");
        ETIQUETAS_ESTADO.put(Estado.CONFIRMADO, "Confirmado");
        ETIQUETAS_ESTADO.put(Estado.ASISTIO, "Asistió");
        ETIQUETAS_ESTADO.put(Estado.RESPONDIO, "Respondió la encuesta");
        ETIQUETAS_ESTADO.put(Estado.CANCELADO, "Canceló");
        ETIQUETAS_ESTADO.put(Estado.NO_SHOW, "No vino");
        ETIQUETAS_ESTADO.put(Estado.BAJA, "Baja");
    }

    private final EventoRepository eventos;
    private final DiaEventoRepository dias;
    private final AsistenteRepository asistentes;
    private final EventoInfoRepository infos;
    private final ConfiguracionDeEventos configuracion;
    private final GestionEventos gestion;
    private final TableroLector lector;
    private final NumerosDeEvento numeros;
    private final JdbcClient jdbc;

    public EventosAdminConsulta(EventoRepository eventos, DiaEventoRepository dias,
                                AsistenteRepository asistentes, EventoInfoRepository infos,
                                ConfiguracionDeEventos configuracion, GestionEventos gestion,
                                TableroLector lector, NumerosDeEvento numeros, JdbcClient jdbc) {
        this.numeros = numeros;
        this.jdbc = jdbc;
        this.eventos = eventos;
        this.dias = dias;
        this.asistentes = asistentes;
        this.infos = infos;
        this.configuracion = configuracion;
        this.gestion = gestion;
        this.lector = lector;
    }

    /** Los nombres de las marcas por id (spec 029): para mostrar la marca de cada evento sin otra consulta por fila. */
    private Map<UUID, String> nombresDeMarcas() {
        Map<UUID, String> nombres = new java.util.HashMap<>();
        jdbc.sql("select id, nombre from crm.marca").query((rs, n) -> {
            nombres.put(rs.getObject("id", UUID.class), rs.getString("nombre"));
            return null;
        }).list();
        return nombres;
    }

    /** La lista de eventos activos; con {@code archivados} (spec 030), solo los archivados. */
    @Transactional(readOnly = true)
    public List<EventoAdminResumen> listar(boolean archivados) {
        return listar(archivados, null);
    }

    /** @param marcaId solo los eventos de esa marca (spec 029); {@code null} = de todas */
    @Transactional(readOnly = true)
    public List<EventoAdminResumen> listar(boolean archivados, UUID marcaId) {
        Map<UUID, String> marcas = nombresDeMarcas();
        return eventos.findAllByOrderByCreadoEnDesc().stream()
                .filter(evento -> evento.isArchivado() == archivados)
                .filter(evento -> marcaId == null || marcaId.equals(evento.getMarcaId())).map(evento -> {
            List<DiaEvento> suyos = dias.findByEventoIdOrderByFechaAsc(evento.getId());
            List<Asistente> gente = asistentes.findByEventoId(evento.getId());
            return new EventoAdminResumen(evento.getId(), evento.getSlug(), evento.getNombre(),
                    evento.getSede(), evento.isPublicado(),
                    suyos.isEmpty() ? null : suyos.getFirst().getFecha(),
                    suyos.isEmpty() ? null : suyos.getLast().getFecha(), suyos.size(), gente.size(),
                    gente.stream().filter(a -> a.getEstado() == Estado.CONFIRMADO).count(),
                    evento.isArchivado(), evento.getMarcaId(), marcas.get(evento.getMarcaId()));
        }).toList();
    }

    @Transactional(readOnly = true)
    public EventoDetalle detalle(UUID eventoId) {
        Evento evento = evento(eventoId);
        EventConfig config = configuracion.load(evento.getSlug());
        return new EventoDetalle(evento.getId(), evento.getSlug(), evento.getNombre(),
                evento.getDescripcion(), evento.isPublicado(),
                new EventoDetalle.Lugar(evento.getSede(), evento.getDireccion(), evento.getMapsUrl(),
                        evento.getLat(), evento.getLng()),
                dias.findByEventoIdOrderByFechaAsc(eventoId).stream()
                        .map(d -> new EventoDetalle.Dia(d.getId(), d.getFecha(), d.getInicio(), d.getFin(),
                                gestion.inscritos(d.getId()), d.getSede(), d.getDireccion(), d.getMapsUrl(),
                                d.getLat(), d.getLng(), d.tieneLugarPropio()))
                        .toList(),
                new EventoDetalle.Mensajeria(config.recordatoriosMin(), config.qrMin(),
                        config.encuestaPostMin(), config.topeMensajesDia(), config.cierreRegistroMin(),
                        configuracion.origenDe(evento).name(), evento.isRecordarSinConfirmar()),
                infos.findByEventoIdOrderByOrdenAsc(eventoId).stream()
                        .map(i -> new EventoDetalle.Info(i.getTipo().name(), i.getTexto()))
                        .toList(),
                new EventoDetalle.Plantillas(config.plantillas().confirmacion(),
                        config.plantillas().recordatorio(), config.plantillas().ubicacion(),
                        config.plantillas().qr(), config.plantillas().encuesta()),
                "/pase?evento=" + evento.getSlug(), evento.isInscripcionWhatsapp(), evento.getQuienDirige(),
                evento.getQuienDirigeRol(),
                numeros.de(eventoId).stream()
                        .map(n -> new EventoDetalle.Numero(n.cuentaId(), n.nombre(), n.numeroVisible())).toList(),
                evento.isArchivado(), evento.getMarcaId(), nombresDeMarcas().get(evento.getMarcaId()));
    }

    @Transactional(readOnly = true)
    public TableroEvento tablero(UUID eventoId) {
        Evento evento = evento(eventoId);
        Map<UUID, TableroLector.Mensaje> ultimos = lector.mensajes(eventoId).stream()
                .collect(Collectors.toMap(TableroLector.Mensaje::asistenteId, Function.identity(),
                        (anterior, siguiente) -> siguiente));
        Map<UUID, TableroLector.Pendiente> proximos = lector.pendientes(eventoId).stream()
                .collect(Collectors.toMap(TableroLector.Pendiente::asistenteId, Function.identity(),
                        (primero, despues) -> primero));
        Map<Estado, List<TableroEvento.Persona>> porEstado = asistentes.findByEventoId(eventoId).stream()
                .sorted(Comparator.comparing(Asistente::getCreadoEn))
                .collect(Collectors.groupingBy(Asistente::getEstado, Collectors.mapping(
                        a -> persona(a, ultimos.get(a.getId()), proximos.get(a.getId())),
                        Collectors.toList())));

        List<TableroEvento.Columna> columnas = ETIQUETAS_ESTADO.entrySet().stream()
                .map(e -> new TableroEvento.Columna(e.getKey().name(), e.getValue(),
                        porEstado.getOrDefault(e.getKey(), List.of())))
                .toList();
        return new TableroEvento(columnas, secuencia(configuracion.load(evento.getSlug()),
                lector.conteos(eventoId)));
    }

    // ------------------------------------------------------------------ interno

    private TableroEvento.Persona persona(Asistente a, TableroLector.Mensaje ultimo,
                                          TableroLector.Pendiente proximo) {
        return new TableroEvento.Persona(a.getId(), a.getNombre(),
                Telefonos.enmascarar(a.getTelefonoNormalizado()),
                ultimo == null ? null : new TableroEvento.UltimoMensaje(resumen(ultimo), ultimo.direccion(),
                        EtiquetaMensaje.deEstado(ultimo.estado()), ultimo.cuando()),
                proximo == null ? null : new TableroEvento.ProximoEnvio(
                        EtiquetaMensaje.dePlantilla(proximo.plantilla()), proximo.cuando()));
    }

    private static String resumen(TableroLector.Mensaje m) {
        if (m.texto() != null && !m.texto().isBlank()) {
            return m.texto();
        }
        if (m.botonId() != null && !m.botonId().isBlank()) {
            return m.botonId();
        }
        return EtiquetaMensaje.dePlantilla(m.plantilla());
    }

    /**
     * La secuencia planeada por la configuración, con lo que de verdad pasó en cada paso. Un paso
     * que ya no está en la configuración pero tiene envíos se muestra igual: lo que salió, salió.
     */
    private static List<TableroEvento.Paso> secuencia(EventConfig config, List<TableroLector.Conteo> conteos) {
        Set<Clave> pasos = new LinkedHashSet<>();
        pasos.add(new Clave(config.plantillas().confirmacion(), 0));
        config.recordatoriosMin().forEach(r -> pasos.add(new Clave(config.plantillas().recordatorio(), -r)));
        if (!config.recordatoriosMin().isEmpty()) {
            // La ubicación va con el último recordatorio, como la programa la agenda.
            pasos.add(new Clave(config.plantillas().ubicacion(), -config.recordatoriosMin().getLast()));
        }
        pasos.add(new Clave(config.plantillas().qr(), -config.qrMin()));
        pasos.add(new Clave(config.plantillas().encuesta(), config.encuestaPostMin()));
        conteos.forEach(c -> pasos.add(new Clave(c.plantilla(), c.offsetMin())));

        return pasos.stream()
                .map(clave -> {
                    List<TableroLector.Conteo> suyos = conteos.stream().filter(clave::cuenta).toList();
                    return new TableroEvento.Paso(clave.plantilla(),
                            EtiquetaMensaje.dePlantilla(clave.plantilla()) + " · " + cuando(clave.offsetMin()),
                            clave.offsetMin(), suma(suyos, "PENDIENTE", "PROCESANDO", "DIFERIDO"),
                            suma(suyos, "ENVIADO"), suma(suyos, "FALLIDO", "RECHAZADO"),
                            suma(suyos, "SUPRIMIDO"), suma(suyos, "CANCELADO"));
                })
                // La confirmación primero; después, del más lejano al inicio a lo que va tras el evento.
                .sorted(Comparator.comparingInt(p -> p.offsetMin() == 0 ? Integer.MIN_VALUE : p.offsetMin()))
                .toList();
    }

    private record Clave(String plantilla, int offsetMin) {

        boolean cuenta(TableroLector.Conteo conteo) {
            return conteo.plantilla().equals(plantilla) && conteo.offsetMin() == offsetMin;
        }
    }

    private static long suma(List<TableroLector.Conteo> conteos, String... estados) {
        List<String> buscados = List.of(estados);
        return conteos.stream().filter(c -> buscados.contains(c.estado())).mapToLong(TableroLector.Conteo::cantidad).sum();
    }

    /** «al registrarse», «24 h antes», «2 h después», «1 h 30 min antes». */
    static String cuando(int offsetMin) {
        if (offsetMin == 0) {
            return "al registrarse";
        }
        int minutos = Math.abs(offsetMin);
        String duracion = minutos < 60 ? minutos + " min"
                : minutos % 60 == 0 ? (minutos / 60) + " h"
                : (minutos / 60) + " h " + (minutos % 60) + " min";
        return duracion + (offsetMin < 0 ? " antes" : " después");
    }

    private Evento evento(UUID eventoId) {
        return eventos.findById(eventoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el evento " + eventoId));
    }
}
