package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.ConversacionDetalle;
import com.renaser.crm.renaser_crm.api.dto.ConversacionPage;
import com.renaser.crm.renaser_crm.api.dto.ConversacionResumen;
import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lo que hace falta para mirar las conversaciones de WhatsApp desde la consola.
 *
 * <p><b>Por qué existe.</b> El número de la empresa vive en la Cloud API de Meta, y un número en
 * Cloud API no tiene bandeja de entrada: no sale en WhatsApp Manager, no sale en Business Suite, y
 * la app de WhatsApp Business no puede instalarse sin sacar el número de la API. Los mensajes se
 * guardan bien en la base desde el primer día; lo que faltaba era poder leerlos.
 *
 * <p><b>Sólo lectura.</b> Nada de aquí envía: contestar lo hace {@link RespuestaConsola}, por el
 * camino de salida de siempre. Lo que aquí se nota es el efecto: una respuesta de la consola que
 * salió es un saliente más, así que apaga «Responder» y «Pasado al equipo» en {@link #atencion}.
 *
 * <p><b>Dónde vive.</b> En {@code api/}, que es la capa pública, leyendo los repositorios de
 * {@code whatsapp/} sin tocar ese paquete. Es de Persona 1 y no se escribe desde aquí.
 */
@Service
public class ConversacionConsultaService {

    /** La ventana de servicio de WhatsApp: 24 h desde el último mensaje de la persona. */
    private static final Duration VENTANA = Duration.ofHours(24);

    private static final int TAMANO_MAXIMO = 200;

    private static final Comparator<WhatsAppLector.Fila> POR_FECHA = Comparator.comparing(
            WhatsAppLector.Fila::creadoEn, Comparator.nullsFirst(Comparator.naturalOrder()));

    /** Salientes que no llegaron: no cuentan como respuesta. */
    private static final Set<String> NO_SALIERON = Set.of("FAILED", "RECHAZADO", "SUPRIMIDO", "DIFERIDO");

    static final String RESPONDER = "RESPONDER";
    static final String PASADO_AL_EQUIPO = "PASADO_AL_EQUIPO";

    private final WhatsAppLector whatsapp;
    private final AsistenteRepository asistentes;
    private final EventoRepository eventos;
    private final String textoFallback;

    public ConversacionConsultaService(WhatsAppLector whatsapp, AsistenteRepository asistentes,
                                       EventoRepository eventos,
                                       @Value("${renaser.agente.texto-fallback:}") String textoFallback) {
        this.whatsapp = whatsapp;
        this.asistentes = asistentes;
        this.eventos = eventos;
        this.textoFallback = textoFallback == null ? "" : textoFallback.strip();
    }

    /**
     * La lista del panel izquierdo, de más reciente a más antigua.
     *
     * <p>Se ordena y pagina en memoria a propósito. La actividad de una conversación es el máximo
     * de dos columnas que pueden ser nulas —{@code ultimo_entrante_en} y
     * {@code ultimo_saliente_en}— y expresar eso en JPQL con los nulos al final sale ilegible. Con
     * el volumen real —decenas de conversaciones, no miles— no compensa: si algún día son miles,
     * esto pide una consulta nativa con {@code greatest(coalesce(...))}.
     */
    @Transactional(readOnly = true)
    public ConversacionPage listar(String q, int page, int size) {
        return listar(q, false, page, size);
    }

    /** @param pendientes solo las que necesitan a una persona ({@code atencion} no nula) */
    @Transactional(readOnly = true)
    public ConversacionPage listar(String q, boolean pendientes, int page, int size) {
        int tamano = Math.clamp(size, 1, TAMANO_MAXIMO);
        List<WhatsAppLector.Conversacion> todas = whatsapp.conversaciones();

        Map<UUID, Asistente> porAsistente = asistentesDe(todas);
        Map<UUID, String> nombreEvento = nombresDeEvento(porAsistente.values());
        // Una sola lectura de mensajes para toda la lista, ya agrupada y ordenada.
        Map<UUID, List<WhatsAppLector.Fila>> hilos = whatsapp.porConversacion();

        List<ConversacionResumen> ordenadas = todas.stream()
                // El filtro va sobre la entidad, que tiene el teléfono sin enmascarar: buscar
                // contra el resumen no encontraría ningún número, porque ahí ya está tapado.
                .filter(c -> coincide(c, c.asistenteId() == null ? null : porAsistente.get(c.asistenteId()), q))
                .map(c -> resumen(c, porAsistente, nombreEvento,
                        hilos.getOrDefault(c.id(), List.of())))
                .filter(r -> !pendientes || r.atencion() != null)
                .sorted(Comparator.comparing(ConversacionResumen::ultimaActividad,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        int desde = Math.min(Math.max(page, 0) * tamano, ordenadas.size());
        int hasta = Math.min(desde + tamano, ordenadas.size());
        return new ConversacionPage(ordenadas.subList(desde, hasta), ordenadas.size());
    }

    /** El hilo completo, en orden cronológico ascendente. */
    @Transactional(readOnly = true)
    public ConversacionDetalle detalle(UUID id) {
        WhatsAppLector.Conversacion c = whatsapp.conversacion(id).orElseThrow(
                () -> new RecursoNoEncontradoException("No existe la conversación " + id));

        Asistente asistente = c.asistenteId() == null ? null
                : asistentes.findById(c.asistenteId()).orElse(null);
        String evento = asistente == null ? null
                : eventos.findById(asistente.getEventoId()).map(Evento::getNombre).orElse(null);

        List<ConversacionDetalle.Mensaje> hilo = whatsapp.deConversacion(id).stream()
                .map(m -> new ConversacionDetalle.Mensaje(m.id(), m.direccion(), m.tipo(),
                        m.texto(), m.plantilla(), m.botonId(), m.flowId(), m.flowDatos(),
                        m.estado(), EtiquetaMensaje.dePlantilla(m.plantilla()),
                        EtiquetaMensaje.deEstado(m.estado()), m.motivo(), m.params(),
                        m.creadoEn()))
                .toList();

        Instant expira = expiraEn(c);
        return new ConversacionDetalle(c.id(), c.telefonoNormalizado(),
                Telefonos.enmascarar(c.telefonoNormalizado()),
                asistente == null ? null : asistente.getNombre(), c.asistenteId(), evento,
                asistente == null ? null : asistente.getEstado(), ventanaAbierta(c), expira, hilo);
    }

    // ------------------------------------------------------------------ interno

    private ConversacionResumen resumen(WhatsAppLector.Conversacion c, Map<UUID, Asistente> porAsistente,
                                        Map<UUID, String> nombreEvento,
                                        List<WhatsAppLector.Fila> hilo) {
        Asistente asistente = c.asistenteId() == null ? null : porAsistente.get(c.asistenteId());
        WhatsAppLector.Fila ultimo = hilo.isEmpty() ? null : hilo.get(hilo.size() - 1);

        return new ConversacionResumen(c.id(),
                Telefonos.enmascarar(c.telefonoNormalizado()),
                asistente == null ? null : asistente.getNombre(), c.asistenteId(),
                asistente == null ? null : nombreEvento.get(asistente.getEventoId()),
                ultimo == null ? null : resumible(ultimo),
                ultimo == null ? null : ultimo.direccion(),
                actividad(c, ultimo), sinResponder(hilo), ventanaAbierta(c),
                ventanaAbierta(c) ? atencion(hilo) : null);
    }

    /**
     * ¿Le debemos algo a esta persona? Mira el último mensaje que de verdad salió: si ella escribió
     * después, hay que responderle; si ese mensaje fue el «le pasamos tu mensaje al equipo», el bot
     * ya prometió que alguien seguiría.
     */
    String atencion(List<WhatsAppLector.Fila> hilo) {
        if (sinResponder(hilo) > 0) {
            return RESPONDER;
        }
        for (int i = hilo.size() - 1; i >= 0; i--) {
            WhatsAppLector.Fila m = hilo.get(i);
            if (salio(m)) {
                return esFallback(m) ? PASADO_AL_EQUIPO : null;
            }
        }
        return null;
    }

    private boolean esFallback(WhatsAppLector.Fila m) {
        return !textoFallback.isEmpty() && m.texto() != null && m.texto().strip().equals(textoFallback);
    }

    private static boolean salio(WhatsAppLector.Fila m) {
        return "SALIENTE".equals(m.direccion())
                && (m.estado() == null || !NO_SALIERON.contains(m.estado().toUpperCase(Locale.ROOT)));
    }

    /**
     * Qué texto se enseña en la lista.
     *
     * <p>Un mensaje de botón trae el texto vacío y el significado en {@code boton_id}; una
     * plantilla, en su nombre. Sin esto, media lista aparecería en blanco.
     *
     * <p>De la plantilla se enseña su etiqueta legible. Caer a {@code m.tipo()} sigue siendo el
     * último recurso, pero ya no es lo normal: durante un tiempo <b>todas</b> las plantillas
     * llegaban aquí con la columna {@code plantilla} vacía —el nombre se guardaba por error en
     * {@code flow_id}— y la lista entera decía «PLANTILLA», sin distinguir una confirmación de
     * una entrada.
     */
    private String resumible(WhatsAppLector.Fila m) {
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

    /**
     * Cuántas veces escribió desde que se le respondió por última vez.
     *
     * <p>Un saliente frenado por el gate o que Meta no entregó no cuenta como respuesta: a esa
     * persona todavía no le llegó nada.
     *
     * <p>No es un «sin leer» de verdad: nadie marca nada como leído. Es la pregunta que de verdad
     * importa durante el evento —a quién le debemos respuesta— y se contesta con los datos que ya
     * hay.
     */
    private long sinResponder(List<WhatsAppLector.Fila> hilo) {
        int ultimoSaliente = -1;
        for (int i = hilo.size() - 1; i >= 0; i--) {
            if (salio(hilo.get(i))) {
                ultimoSaliente = i;
                break;
            }
        }
        return hilo.stream().skip(ultimoSaliente + 1L)
                .filter(m -> "ENTRANTE".equals(m.direccion()))
                .count();
    }

    private Instant actividad(WhatsAppLector.Conversacion c, WhatsAppLector.Fila ultimo) {
        Instant porMensaje = ultimo == null ? null : ultimo.creadoEn();
        return java.util.stream.Stream
                .of(c.ultimoEntranteEn(), c.ultimoSalienteEn(), porMensaje)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(c.creadoEn());
    }

    /**
     * Se deriva del último entrante, no de la columna {@code ventana_expira_en}.
     *
     * <p>Esa columna existe en la tabla pero {@code WhatsAppLector.Conversacion} no la mapea, así que nadie
     * la rellena: sale nula en todas las filas de producción. Derivarla del último entrante es
     * además la definición de Meta.
     */
    private Instant expiraEn(WhatsAppLector.Conversacion c) {
        return c.ultimoEntranteEn() == null ? null : c.ultimoEntranteEn().plus(VENTANA);
    }

    private boolean ventanaAbierta(WhatsAppLector.Conversacion c) {
        Instant expira = expiraEn(c);
        return expira != null && expira.isAfter(Instant.now());
    }


    private Map<UUID, Asistente> asistentesDe(List<WhatsAppLector.Conversacion> todas) {
        List<UUID> ids = todas.stream().map(WhatsAppLector.Conversacion::asistenteId)
                .filter(Objects::nonNull).distinct().toList();
        return ids.isEmpty() ? Map.of()
                : asistentes.findAllById(ids).stream()
                        .collect(Collectors.toMap(Asistente::getId, Function.identity()));
    }

    private Map<UUID, String> nombresDeEvento(java.util.Collection<Asistente> lista) {
        List<UUID> ids = lista.stream().map(Asistente::getEventoId)
                .filter(Objects::nonNull).distinct().toList();
        return ids.isEmpty() ? Map.of()
                : eventos.findAllById(ids).stream()
                        .collect(Collectors.toMap(Evento::getId, Evento::getNombre));
    }

    private boolean coincide(WhatsAppLector.Conversacion c, Asistente asistente, String q) {
        if (q == null || q.isBlank()) {
            return true;
        }
        String aguja = q.trim().toLowerCase(Locale.ROOT);
        String digitosAguja = aguja.replaceAll("\\D", "");
        String digitos = c.telefonoNormalizado() == null ? ""
                : c.telefonoNormalizado().replaceAll("\\D", "");
        boolean porNumero = !digitosAguja.isEmpty() && digitos.contains(digitosAguja);
        boolean porNombre = asistente != null && asistente.getNombre() != null
                && asistente.getNombre().toLowerCase(Locale.ROOT).contains(aguja);
        return porNumero || porNombre;
    }

}
