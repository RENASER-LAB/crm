package com.renaser.crm.renaser_crm.scheduling.application;

import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;
import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import org.springframework.beans.factory.ObjectProvider;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.scheduling.config.SchedulingProperties;
import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource;
import com.renaser.crm.renaser_crm.shared.ports.Lugar;
import com.renaser.crm.renaser_crm.shared.ports.MensajeLibre;
import com.renaser.crm.renaser_crm.shared.ports.MediaAdjunto;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasEvento;
import com.renaser.crm.renaser_crm.shared.ports.TicketAssetSource;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.RutaDeSalida;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;

/**
 * Convierte una fila de agenda vencida en un envío.
 *
 * <p>Todo lo que sale de aquí pasa por {@code MensajeriaSaliente} y, dentro, por
 * {@code PolicyGate}. <b>El scheduler nunca toca {@code WhatsAppGateway}.</b>
 *
 * <p>No abre ni mantiene transacción: las llamadas al proveedor y a los puertos de P2 ocurren
 * con la fila ya reclamada y el bloqueo liberado.
 */
@Service
public class EnvioEjecutor {

    private static final Logger log = LoggerFactory.getLogger(EnvioEjecutor.class);

    private final MessagingContextSource contextos;
    private final EventConfigSource eventos;
    private final TicketAssetSource tickets;
    private final ReglasSupresion reglas;
    private final MensajeriaSaliente mensajeria;
    private final SchedulingProperties propiedades;
    private final ObjectProvider<ChannelPolicy> canal;
    private final ObjectProvider<EventoInfoSource> infoEventos;
    /** {@code null}: sin texto libre, todo sale como plantilla (la forma de antes). */
    private final MensajesLibres libres;
    /** {@code null}: sin bienvenidas (specs/019); una fila {@code bienvenida:<n>} queda suprimida. */
    private final EnvioBienvenida bienvenida;
    /** Las lecciones (spec 044): se inyecta aparte para no cambiar el constructor; sin ella, una fila {@code leccion:<n>} queda suprimida. */
    private EnvioLeccion leccion;

    @Autowired(required = false)
    void conLecciones(EnvioLeccion leccion) {
        this.leccion = leccion;
    }

    /** Quién envía el número: los botones con payload de {@code entrada_dia} solo los sabe poner el bot (NUEVO). */
    private final ObjectProvider<RutaDeSalida> rutas;

    /**
     * La confirmación con otro tono (emojis, qué viene después). Sale en lugar de
     * {@code confirmacion_registro} en cuanto Meta la aprueba, sin desplegar nada: mismos tres
     * parámetros y mismos botones. Mientras no esté aprobada sigue saliendo la de siempre.
     */
    static final String CONFIRMACION_AMABLE = "confirmacion_inscripcion";

    /**
     * La entrada de un día con la pregunta «¿vienes?» (specs/021): lleva el QR en la cabecera y los botones
     * «Confirmo» y «No podré» de ese día. Sale en lugar de la entrada de siempre en cuanto Meta la aprueba, y
     * solo la que sale sola la víspera; mientras no esté aprobada sigue saliendo la de siempre, sin botones.
     */
    static final String ENTRADA_CON_PREGUNTA = "entrada_dia";
    /** Prefijos del payload de sus botones; detrás va el id del día: {@code CONFIRMO_DIA:<uuid>}. */
    static final String BOTON_CONFIRMO_DIA = "CONFIRMO_DIA:";
    static final String BOTON_NO_PODRE_DIA = "NO_PODRE_DIA:";

    public EnvioEjecutor(MessagingContextSource contextos,
                         EventConfigSource eventos,
                         TicketAssetSource tickets,
                         ReglasSupresion reglas,
                         MensajeriaSaliente mensajeria,
                         SchedulingProperties propiedades,
                         ObjectProvider<ChannelPolicy> canal,
                         ObjectProvider<EventoInfoSource> infoEventos) {
        this(contextos, eventos, tickets, reglas, mensajeria, propiedades, canal, infoEventos, null);
    }

    public EnvioEjecutor(MessagingContextSource contextos,
                         EventConfigSource eventos,
                         TicketAssetSource tickets,
                         ReglasSupresion reglas,
                         MensajeriaSaliente mensajeria,
                         SchedulingProperties propiedades,
                         ObjectProvider<ChannelPolicy> canal,
                         ObjectProvider<EventoInfoSource> infoEventos,
                         MensajesLibres libres) {
        this(contextos, eventos, tickets, reglas, mensajeria, propiedades, canal, infoEventos, libres, null, null);
    }

    public EnvioEjecutor(MessagingContextSource contextos,
                         EventConfigSource eventos,
                         TicketAssetSource tickets,
                         ReglasSupresion reglas,
                         MensajeriaSaliente mensajeria,
                         SchedulingProperties propiedades,
                         ObjectProvider<ChannelPolicy> canal,
                         ObjectProvider<EventoInfoSource> infoEventos,
                         MensajesLibres libres,
                         EnvioBienvenida bienvenida) {
        this(contextos, eventos, tickets, reglas, mensajeria, propiedades, canal, infoEventos, libres, bienvenida,
                null);
    }

    @Autowired
    public EnvioEjecutor(MessagingContextSource contextos,
                         EventConfigSource eventos,
                         TicketAssetSource tickets,
                         ReglasSupresion reglas,
                         MensajeriaSaliente mensajeria,
                         SchedulingProperties propiedades,
                         ObjectProvider<ChannelPolicy> canal,
                         ObjectProvider<EventoInfoSource> infoEventos,
                         MensajesLibres libres,
                         EnvioBienvenida bienvenida,
                         ObjectProvider<RutaDeSalida> rutas) {
        this.libres = libres;
        this.bienvenida = bienvenida;
        this.rutas = rutas;
        this.contextos = contextos;
        this.eventos = eventos;
        this.tickets = tickets;
        this.reglas = reglas;
        this.mensajeria = mensajeria;
        this.propiedades = propiedades;
        this.canal = canal;
        this.infoEventos = infoEventos;
    }

    public Resultado ejecutar(EnvioProgramadoEntity fila) {
        Optional<MessagingContext> contexto = contextos.loadForMessaging(fila.getAsistenteId());
        if (contexto.isEmpty()) {
            return faltaDatoDeP2(fila, "sin contexto de mensajeria para el asistente");
        }
        EventConfig config;
        try {
            config = eventos.load(contexto.get().evento().slug());
        } catch (RuntimeException e) {
            config = null;
        }
        if (config == null) {
            return faltaDatoDeP2(fila, "sin configuracion del evento " + contexto.get().evento().slug());
        }

        Optional<String> supresion = reglas.motivo(fila, config, contexto.get());
        if (supresion.isPresent()) {
            log.info("schedule.suppressed asistenteId={} plantilla={} motivo={}",
                    fila.getAsistenteId(), fila.getPlantilla(), supresion.get());
            return new Resultado(EstadoEnvio.SUPRIMIDO, supresion.get(), null);
        }

        if (AgendaBienvenida.posicion(fila.getPlantilla()).isPresent()) {
            // Un paso de la bienvenida (specs/019): libre con la ventana abierta, plantilla de respaldo si no.
            return bienvenida == null
                    ? new Resultado(EstadoEnvio.SUPRIMIDO, EnvioBienvenida.SIN_PASO, null)
                    : bienvenida.enviar(fila, contexto.get(), config);
        }

        if (AgendaLecciones.orden(fila.getPlantilla()).isPresent()) {
            // Una lección (spec 044): libre con la ventana abierta, plantilla de respaldo si no; el audio, aparte.
            return leccion == null
                    ? new Resultado(EstadoEnvio.SUPRIMIDO, EnvioLeccion.SIN_LECCION, null)
                    : leccion.enviar(fila, contexto.get(), config);
        }

        PeticionEnvio peticion;
        try {
            // Clave lógica estable: misma fila, misma solicitud aunque se reintente o se reinicie.
            peticion = construir(fila, contexto.get(), config).conClave(clave(fila, ""), fila.getMomentoLogico())
                    .conCuenta(contexto.get().cuentaWhatsapp());
        } catch (DatosInsuficientes e) {
            return faltaDatoDeP2(fila, e.getMessage());
        }

        String via = null;
        Optional<MensajesLibres.Redaccion> libre = libres == null ? Optional.empty()
                : libres.redactar(fila, contexto.get(), config, tipoLibre(fila.getPlantilla(), config));
        if (libre.isPresent()) {
            ResultadoEnvio deTexto = mensajeria.enviar(PeticionEnvio.texto(contexto.get().asistenteId(),
                    contexto.get().telefonoE164(), libre.get().texto(), OrigenEnvio.AGENDA)
                    .conClave(clave(fila, ":libre"), fila.getMomentoLogico()).conCuenta(contexto.get().cuentaWhatsapp()));
            log.info("schedule.libre asistenteId={} plantilla={} ia={} estado={} motivo={}",
                    fila.getAsistenteId(), fila.getPlantilla(), libre.get().deIa(), deTexto.estado(),
                    deTexto.motivo());
            if (deTexto.salio()) {
                // Cuenta para el mismo paso: la fila conserva su plantilla y su offset.
                return new Resultado(EstadoEnvio.ENVIADO, libre.get().via(), deTexto.outboxId(),
                        deTexto.providerMessageId());
            }
            // El calendario de contacto aplica igual a la plantilla: no tiene sentido probarla ahora.
            Optional<Resultado> deCalendario = porCalendario(fila, deTexto);
            if (deCalendario.isPresent()) {
                return deCalendario.get();
            }
            if (!MensajesLibres.reintentarConPlantilla(deTexto)) {
                return new Resultado(aEstadoEnvio(deTexto.estado()), deTexto.motivo(), deTexto.outboxId(),
                        deTexto.providerMessageId());
            }
            via = MensajesLibres.VIA_PLANTILLA_TRAS_LIBRE + " (" + deTexto.motivo() + ")";
        }

        ResultadoEnvio resultado = mensajeria.enviar(peticion);
        if (fila.isAPedido() && fila.getPlantilla().equals(config.plantillas().qr())
                && resultado.estado() == ResultadoEnvio.Estado.ENVIADO) {
            enviarUbicacionTrasQr(contexto.get(), config, fila.getDiaEventoId(), fila);
        }
        Optional<Resultado> deCalendario = porCalendario(fila, resultado);
        if (deCalendario.isPresent()) {
            return deCalendario.get();
        }
        String motivo = via != null && resultado.salio() ? via : resultado.motivo();
        return new Resultado(aEstadoEnvio(resultado.estado()), motivo, resultado.outboxId(),
                resultado.providerMessageId());
    }

    /**
     * Cuánto puede esperar un envío que el calendario de contacto del bot retiene (fuera de horario o tope por
     * persona) antes de darse por vencido: pasado esto el mensaje ya no tiene sentido y no se manda.
     */
    static final java.time.Duration VENCE_TRAS = java.time.Duration.ofHours(24);

    private static final java.util.regex.Pattern CALENDARIO = java.util.regex.Pattern.compile("calendario_[a-z_]+");

    /**
     * El calendario de contacto del bot (spec 012) rechaza un envío proactivo con {@code calendario_fuera_de_horario},
     * {@code calendario_tope_persona} o {@code calendario_tope_transaccional} y una hora en que puede reintentarse.
     * Eso no es un fallo del mensaje: la fila se reprograma ({@code DIFERIDO}, la agenda la vuelve a intentar). Si ya
     * pasó más de {@link #VENCE_TRAS} desde su hora planificada, se da por vencida y queda {@code SUPRIMIDO} con ese
     * mismo motivo, para poder explicar meses después por qué la persona no lo recibió. Solo lee el resultado del
     * bot; la decisión es suya.
     */
    static Optional<Resultado> porCalendario(EnvioProgramadoEntity fila, ResultadoEnvio resultado) {
        if (resultado.estado() != ResultadoEnvio.Estado.RECHAZADO || resultado.motivo() == null) {
            return Optional.empty();
        }
        java.util.regex.Matcher m = CALENDARIO.matcher(resultado.motivo());
        if (!m.find()) {
            return Optional.empty();
        }
        String motivo = m.group();
        boolean vencida = fila.getMomentoLogico().plus(VENCE_TRAS).isBefore(java.time.Instant.now());
        log.info("schedule.calendario id={} plantilla={} motivo={} vencida={}", fila.getId(), fila.getPlantilla(), motivo, vencida);
        return Optional.of(new Resultado(vencida ? EstadoEnvio.SUPRIMIDO : EstadoEnvio.DIFERIDO, motivo,
                resultado.outboxId(), resultado.providerMessageId()));
    }

    /**
     * Clave lógica del envío: la fila y su hora planificada. Un reintento (diferido) conserva la
     * clave; mover el día crea otro envío lógico con otra clave.
     */
    static String clave(EnvioProgramadoEntity fila, String parte) {
        return "agenda:" + fila.getId() + ":" + fila.getMomentoLogico().toEpochMilli() + parte;
    }

    /** Los pasos que pueden salir como texto libre: el recordatorio y la encuesta. Lo demás, {@code null}. */
    static MensajeLibre.Tipo tipoLibre(String plantilla, EventConfig config) {
        PlantillasEvento nombres = config.plantillas();
        if (plantilla.equals(nombres.recordatorio())) {
            return MensajeLibre.Tipo.RECORDATORIO;
        }
        if (plantilla.equals(nombres.encuesta())) {
            return MensajeLibre.Tipo.ENCUESTA;
        }
        return null;
    }

    /**
     * Cada plantilla sabe qué necesita. El QR pide el PNG a P2 <b>en este momento</b> y no lo
     * guarda en la agenda: una imagen por fila pendiente sería peso muerto en la base.
     */
    private PeticionEnvio construir(EnvioProgramadoEntity fila, MessagingContext contexto, EventConfig config) {
        String plantilla = fila.getPlantilla();
        UUID asistenteId = contexto.asistenteId();
        String telefono = contexto.telefonoE164();
        PlantillasEvento nombres = config.plantillas();

        if (plantilla.equals(nombres.confirmacion())) {
            return PeticionEnvio.plantilla(asistenteId, telefono, confirmacionAUsar(plantilla),
                    ParametrosPlantilla.confirmacion(contexto, config), OrigenEnvio.AGENDA);
        }
        if (plantilla.equals(nombres.recordatorio())) {
            return PeticionEnvio.plantilla(asistenteId, telefono, plantilla,
                    ParametrosPlantilla.recordatorio(contexto, config, fila.getOffsetMin(),
                            fila.getDiaEventoId()),
                    OrigenEnvio.AGENDA);
        }
        if (plantilla.equals(nombres.ubicacion())) {
            return conUbicacion(fila, contexto, config, plantilla);
        }
        if (plantilla.equals(nombres.qr())) {
            return conQr(fila, contexto, config, plantilla);
        }
        if (plantilla.equals(nombres.encuesta())) {
            return PeticionEnvio.plantilla(asistenteId, telefono, plantilla,
                    ParametrosPlantilla.nombreYEvento(contexto, config), OrigenEnvio.AGENDA);
        }
        throw new DatosInsuficientes("plantilla no reconocida en la configuracion: " + plantilla);
    }

    /** Solo reemplaza a la de siempre, nunca a una que un evento haya elegido a propósito. */
    String confirmacionAUsar(String plantilla) {
        if (!PlantillasEvento.porDefecto().confirmacion().equals(plantilla)) {
            return plantilla;
        }
        ChannelPolicy politica = canal.getIfAvailable();
        return politica != null && politica.estadoDe(CONFIRMACION_AMABLE) == EstadoPlantilla.APROBADA
                ? CONFIRMACION_AMABLE : plantilla;
    }

    /**
     * Las coordenadas salen del lugar de ese día (el suyo o, si no tiene, el del evento), nunca del
     * código. Sin coordenadas del día, las de la configuración del evento.
     */
    private PeticionEnvio conUbicacion(EnvioProgramadoEntity fila, MessagingContext contexto,
                                       EventConfig config, String plantilla) {
        List<String> params = ParametrosPlantilla.nombreYEvento(contexto, config);
        Lugar delDia = lugarDelDia(contexto, fila.getDiaEventoId());
        Double lat = delDia != null && delDia.tieneCoordenadas() ? delDia.lat() : config.lat();
        Double lng = delDia != null && delDia.tieneCoordenadas() ? delDia.lng() : config.lng();
        String sede = delDia != null && presente(delDia.sede()) != null ? delDia.sede() : config.sede();
        if (lat == null || lng == null) {
            log.warn("schedule.sin_coordenadas slug={} - se envia la plantilla sin el pin", config.slug());
            return PeticionEnvio.plantilla(contexto.asistenteId(), contexto.telefonoE164(), plantilla,
                    params, OrigenEnvio.AGENDA);
        }
        return PeticionEnvio.plantillaConUbicacion(contexto.asistenteId(), contexto.telefonoE164(), plantilla,
                params, new PeticionEnvio.Ubicacion(lat, lng, sede), OrigenEnvio.AGENDA);
    }

    /** El lugar ya resuelto del día de la fila; {@code null} si la fila no tiene día o no se conoce. */
    static Lugar lugarDelDia(MessagingContext contexto, UUID diaEventoId) {
        if (diaEventoId == null || contexto.dias() == null) {
            return null;
        }
        return contexto.dias().stream()
                .filter(d -> diaEventoId.equals(d.id()))
                .map(MessagingContext.Dia::lugar)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    /**
     * Tras la entrada que la persona pidió, cómo llegar: el QR solo no dice dónde es. Va como texto
     * libre —nos acaba de escribir, la ventana está abierta— y si falla no toca al QR, que ya salió.
     * Si el día de esa entrada tiene su propio lugar, va ese; si no, el del evento.
     */
    private void enviarUbicacionTrasQr(MessagingContext contexto, EventConfig config, UUID diaEventoId,
                                       EnvioProgramadoEntity fila) {
        try {
            Lugar delDia = lugarDelDia(contexto, diaEventoId);
            String lugar;
            String mapa;
            Double lat;
            Double lng;
            if (delDia != null && delDia.conocido()) {
                lugar = delDia.texto();
                mapa = presente(delDia.mapsUrl());
                lat = delDia.lat();
                lng = delDia.lng();
            } else {
                EventoInfoSource fuente = infoEventos.getIfAvailable();
                EventoInfoSource.InfoEvento info = fuente == null ? null
                        : fuente.de(contexto.evento().id()).orElse(null);
                mapa = info == null ? null : presente(info.mapsUrl());
                lugar = Stream.of(config.sede(), info == null ? null : info.direccion())
                        .map(EnvioEjecutor::presente)
                        .filter(Objects::nonNull)
                        .distinct()
                        .collect(Collectors.joining(", "));
                lat = config.lat() != null ? config.lat() : info == null ? null : info.lat();
                lng = config.lng() != null ? config.lng() : info == null ? null : info.lng();
            }
            boolean pin = lat != null && lng != null;
            if (lugar.isEmpty() && mapa == null && !pin) {
                return;
            }
            StringBuilder texto = new StringBuilder("📍 *").append(config.nombre()).append('*');
            texto.append(lugar.isEmpty() ? ":" : " es en " + lugar + ".");
            if (mapa != null) {
                texto.append("\nCómo llegar: ").append(mapa);
            }
            PeticionEnvio peticion = pin
                    ? PeticionEnvio.textoConUbicacion(contexto.asistenteId(), contexto.telefonoE164(),
                            texto.toString(), new PeticionEnvio.Ubicacion(lat, lng, config.nombre()),
                            OrigenEnvio.A_PEDIDO)
                    : PeticionEnvio.texto(contexto.asistenteId(), contexto.telefonoE164(), texto.toString(),
                            OrigenEnvio.A_PEDIDO);
            ResultadoEnvio resultado = mensajeria.enviar(
                    peticion.conClave(clave(fila, ":ubicacion-qr"), fila.getMomentoLogico()).conCuenta(contexto.cuentaWhatsapp()));
            log.info("schedule.ubicacion_tras_qr asistenteId={} estado={} motivo={}",
                    contexto.asistenteId(), resultado.estado(), resultado.motivo());
        } catch (RuntimeException e) {
            log.warn("schedule.ubicacion_tras_qr_fallida asistenteId={} tipo={}",
                    contexto.asistenteId(), e.getClass().getSimpleName(), e);
        }
    }

    private static String presente(String valor) {
        return valor == null || valor.isBlank() ? null : valor.strip();
    }

    /**
     * P1 no genera ni firma el QR: lo transporta. Si P2 no devuelve el PNG, el envío falla con
     * motivo — <b>no</b> se manda una plantilla de acceso sin código.
     */
    private PeticionEnvio conQr(EnvioProgramadoEntity fila, MessagingContext contexto,
                                EventConfig config, String plantilla) {
        if (fila.getTicketId() == null) {
            throw new DatosInsuficientes("qr_acceso sin ticketId");
        }
        MediaAdjunto png = tickets.pngDeTicket(fila.getTicketId())
                .orElseThrow(() -> new DatosInsuficientes(
                        "sin PNG para el ticket " + fila.getTicketId() + " (TicketAssetSource de P2)"));
        if (!contexto.mensajesAceptados()) {
            // Sin recibir mensajes y ya pagó (specs/021, D4): solo su entrada, la de siempre, sin «¿vienes?» ni
            // ubicación. Es el único envío que el gate deja pasar a quien no dio consentimiento.
            return PeticionEnvio.plantillaConImagen(contexto.asistenteId(), contexto.telefonoE164(), plantilla,
                    ParametrosPlantilla.entrada(contexto, config, fila.getDiaEventoId()), png,
                    OrigenEnvio.ENTREGA_PAGADA);
        }
        if (conPregunta(fila, contexto)) {
            String dia = fila.getDiaEventoId().toString();
            return PeticionEnvio.plantillaConImagen(contexto.asistenteId(), contexto.telefonoE164(),
                            ENTRADA_CON_PREGUNTA, ParametrosPlantilla.entradaDia(contexto, config, fila.getDiaEventoId()),
                            png, OrigenEnvio.AGENDA)
                    .conBotones(List.of(BOTON_CONFIRMO_DIA + dia, BOTON_NO_PODRE_DIA + dia));
        }
        return PeticionEnvio.plantillaConImagen(contexto.asistenteId(), contexto.telefonoE164(), plantilla,
                ParametrosPlantilla.entrada(contexto, config, fila.getDiaEventoId()), png,
                fila.isAPedido() ? OrigenEnvio.A_PEDIDO : OrigenEnvio.AGENDA);
    }

    /** La entrada que sale sola, de un día conocido, y la plantilla con la pregunta ya aprobada por Meta. */
    private boolean conPregunta(EnvioProgramadoEntity fila, MessagingContext contexto) {
        boolean diaConocido = fila.getDiaEventoId() != null && contexto.dias() != null
                && contexto.dias().stream().anyMatch(d -> fila.getDiaEventoId().equals(d.id()));
        if (fila.isAPedido() || !diaConocido) {
            return false;
        }
        RutaDeSalida ruta = rutas == null ? null : rutas.getIfAvailable();
        if (ruta == null || ruta.fase() != RutaDeSalida.Fase.NUEVO) {
            // Enviando Java por su cuenta no puede poner el día en los botones: «No podré» cancelaría todo.
            return false;
        }
        ChannelPolicy politica = canal.getIfAvailable();
        return politica != null && politica.estadoDe(ENTRADA_CON_PREGUNTA) == EstadoPlantilla.APROBADA;
    }

    /**
     * Falta un dato que solo puede dar P2. Desde aqui no se distingue «esa persona no existe»
     * de «el servicio de P2 esta caido ahora mismo», y dar por perdido un {@code qr_acceso} por
     * lo segundo es alguien que se queda en la puerta. Se reintenta un numero acotado de veces
     * antes de declararlo fallido: acotado, nunca infinito, y el estado final siempre visible.
     */
    private Resultado faltaDatoDeP2(EnvioProgramadoEntity fila, String motivo) {
        if (fila.getIntentos() + 1 < propiedades.maxIntentosDatos()) {
            log.warn("schedule.dato_de_p2_ausente id={} plantilla={} intento={}/{} motivo={}",
                    fila.getId(), fila.getPlantilla(), fila.getIntentos() + 1,
                    propiedades.maxIntentosDatos(), motivo);
            return new Resultado(EstadoEnvio.DIFERIDO, motivo, null);
        }
        log.error("schedule.envio_abandonado id={} plantilla={} intentos={} motivo={}",
                fila.getId(), fila.getPlantilla(), fila.getIntentos() + 1, motivo);
        return new Resultado(EstadoEnvio.FALLIDO, motivo, null);
    }

    static EstadoEnvio aEstadoEnvio(ResultadoEnvio.Estado estado) {
        return switch (estado) {
            case ENVIADO -> EstadoEnvio.ENVIADO;
            case RECHAZADO -> EstadoEnvio.RECHAZADO;
            case SUPRIMIDO -> EstadoEnvio.SUPRIMIDO;
            case DIFERIDO -> EstadoEnvio.DIFERIDO;
            case FALLIDO -> EstadoEnvio.FALLIDO;
        };
    }

    /** Resultado de ejecutar una fila: estado final, motivo y la fila de outbox que lo respalda. */
    /**
     * {@code providerMessageId} se copia a la fila de agenda porque {@code ContactoLookup} de P2
     * resuelve el asistente por el. Sin eso, su consulta no encuentra nada.
     */
    /** @param reintentarEn solo en {@code DIFERIDO}: la hora exacta a la que vuelve a despertar (sin contar como intento); {@code null} = el diferimiento de siempre */
    public record Resultado(EstadoEnvio estado, String motivo, UUID outboxId, String providerMessageId, java.time.Instant reintentarEn) {

        public Resultado(EstadoEnvio estado, String motivo, UUID outboxId, String providerMessageId) {
            this(estado, motivo, outboxId, providerMessageId, null);
        }

        public Resultado(EstadoEnvio estado, String motivo, UUID outboxId) {
            this(estado, motivo, outboxId, null, null);
        }

        /** La fila duerme hasta ese momento: no es un fallo ni un intento, es esperar (p. ej. la respuesta a una lección). */
        public static Resultado esperarHasta(String motivo, java.time.Instant cuando) {
            return new Resultado(EstadoEnvio.DIFERIDO, motivo, null, null, cuando);
        }
    }

    /** Falta un dato que sólo puede aportar P2. No es un error del proveedor. */
    static class DatosInsuficientes extends RuntimeException {

        DatosInsuficientes(String mensaje) {
            super(mensaje);
        }
    }
}
