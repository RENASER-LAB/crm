package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.events.HorarioDeDiaCambiado;
import com.renaser.crm.renaser_crm.shared.events.PlantillasDeEventoCambiadas;
import com.renaser.crm.renaser_crm.shared.ports.CatalogoPlantillas;
import com.renaser.crm.renaser_crm.shared.ports.PasoPlantilla;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasEvento;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.text.Normalizer;
import java.util.Locale;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Crear y editar eventos desde el CRM, con las reglas que antes solo existían en la cabeza de
 * quien los cargaba por SQL.
 *
 * <p><b>Un día con inscritos no cambia de fecha ni se borra.</b> Su hora sí: al cambiarla se
 * reprograma lo pendiente de ese día y las entradas valen hasta el nuevo fin. A los inscritos no
 * se les avisa solo (la plantilla {@code cambio_evento} está en revisión en Meta).
 *
 * <p>Los cambios de la secuencia de mensajes aplican a quien se inscriba después: lo ya
 * programado no se recalcula.
 */
@Service
public class GestionEventos {

    private static final String ACTOR = "consola";
    public static final String ARCHIVADO_NO_SE_EDITA = "Está archivado: restáuralo para editarlo";
    static final String SIN_DIAS_NO_SE_PUBLICA = "Un evento sin días no se puede publicar: aparecería en el "
            + "registro sin ninguna fecha. Agrega un día (o una campaña con fechas) y publícalo después.";
    private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");
    private static final int SEMANA_EN_MIN = 7 * 24 * 60;
    private static final int SLUG_MAX = 80;
    /** Los valores por defecto de V1 ({@code evento.tope_mensajes_dia}, {@code cierre_registro_min}). */
    private static final int TOPE_POR_DEFECTO = 4;
    private static final int CIERRE_POR_DEFECTO = 15;

    private final EventoRepository eventos;
    private final DiaEventoRepository dias;
    private final InscripcionDiaRepository inscripciones;
    private final EventoInfoRepository infos;
    private final AuditoriaService auditoria;
    private final ZoneId zonaEvento;
    private final Clock reloj;
    private final CoordenadasDeMaps coordenadas;
    private final ApplicationEventPublisher publicador;
    private final ConfiguracionDeEventos configuracion;
    private final ObjectProvider<CatalogoPlantillas> catalogo;

    public GestionEventos(EventoRepository eventos, DiaEventoRepository dias,
                          InscripcionDiaRepository inscripciones, EventoInfoRepository infos,
                          AuditoriaService auditoria, ZoneId zonaEvento, Clock reloj,
                          CoordenadasDeMaps coordenadas, ApplicationEventPublisher publicador,
                          ConfiguracionDeEventos configuracion, ObjectProvider<CatalogoPlantillas> catalogo) {
        this.eventos = eventos;
        this.dias = dias;
        this.inscripciones = inscripciones;
        this.infos = infos;
        this.auditoria = auditoria;
        this.zonaEvento = zonaEvento;
        this.reloj = reloj;
        this.coordenadas = coordenadas;
        this.publicador = publicador;
        this.configuracion = configuracion;
        this.catalogo = catalogo;
    }

    // ------------------------------------------------------------------ comandos

    public record Lugar(String sede, String direccion, String mapsUrl, Double lat, Double lng) {
    }

    /** @param recordarSinConfirmar {@code null} = se queda como está (quien guarda no conoce la opción) */
    public record Mensajeria(List<Integer> recordatoriosMin, int qrMin, int encuestaPostMin,
                             int topeMensajesDia, int cierreRegistroMin, Boolean recordarSinConfirmar) {

        public Mensajeria(List<Integer> recordatoriosMin, int qrMin, int encuestaPostMin,
                          int topeMensajesDia, int cierreRegistroMin) {
            this(recordatoriosMin, qrMin, encuestaPostMin, topeMensajesDia, cierreRegistroMin, null);
        }
    }

    public record Info(EventoInfo.Tipo tipo, String texto) {
    }

    /**
     * Todo lo editable de un evento salvo su slug (fijo: está en enlaces ya repartidos) y sus días.
     *
     * @param plantillas la plantilla elegida para cada paso; un paso en {@code null} (o todo el objeto)
     *                   se queda como estaba y uno en blanco vuelve a la de siempre
     */
    public record Datos(String nombre, String descripcion, boolean publicado, Lugar lugar,
                        Mensajeria mensajeria, List<Info> info, Boolean inscripcionWhatsapp,
                        PlantillasEvento plantillas) {

        public Datos(String nombre, String descripcion, boolean publicado, Lugar lugar,
                     Mensajeria mensajeria, List<Info> info, Boolean inscripcionWhatsapp) {
            this(nombre, descripcion, publicado, lugar, mensajeria, info, inscripcionWhatsapp, null);
        }
    }

    /**
     * Un día con su lugar opcional (V18). Sin sede ni dirección, el día es en el lugar del evento
     * ({@link LugarDeDia}).
     */
    public record Dia(LocalDate fecha, LocalTime inicio, LocalTime fin, String sede, String direccion,
                      String mapsUrl, Double lat, Double lng) {

        /** Sin lugar propio: la forma de antes de V18. */
        public Dia(LocalDate fecha, LocalTime inicio, LocalTime fin) {
            this(fecha, inicio, fin, null, null, null, null, null);
        }
    }

    /** La secuencia de mensajes de un evento creado solo con su nombre. */
    public static Mensajeria mensajeriaPorDefecto() {
        return new Mensajeria(ConfiguracionDeEventos.RECORDATORIOS_POR_DEFECTO,
                ConfiguracionDeEventos.QR_POR_DEFECTO, ConfiguracionDeEventos.ENCUESTA_POR_DEFECTO,
                TOPE_POR_DEFECTO, CIERRE_POR_DEFECTO);
    }

    // ------------------------------------------------------------------ operaciones

    /**
     * Un evento puede nacer solo con su nombre: sin días, sin lugar y sin secuencia de mensajes
     * (toma la de por defecto). Sus fechas y su sede pueden llegar después con las campañas. Sin
     * slug, sale del nombre y, si ya está tomado, con un número al final.
     *
     * <p>Lo que no puede es nacer publicado sin días: aparecería en el registro público sin
     * ninguna fecha a la que inscribirse.
     */
    @Transactional
    public Evento crear(String slug, Datos datos, List<Dia> diasNuevos) {
        return crear(slug, datos, diasNuevos, null);
    }

    /** @param marcaId la marca organizadora, ya comprobada ({@link MarcaDelEvento}); {@code null} = Paraíso Renaser */
    @Transactional
    public Evento crear(String slug, Datos datos, List<Dia> diasNuevos, UUID marcaId) {
        if (datos != null && datos.mensajeria() == null) {
            datos = new Datos(datos.nombre(), datos.descripcion(), datos.publicado(), datos.lugar(),
                    mensajeriaPorDefecto(), datos.info(), datos.inscripcionWhatsapp(), datos.plantillas());
        }
        validar(datos);
        if (slug == null || slug.isBlank()) {
            slug = slugLibre(datos.nombre());
        }
        if (!SLUG.matcher(slug).matches() || slug.length() > SLUG_MAX) {
            throw new IllegalArgumentException(
                    "El slug solo admite minúsculas, números y guiones (ej. renaser-dirige-18)");
        }
        if (eventos.findBySlug(slug).isPresent()) {
            throw new OperacionNoPermitidaException("Ya existe un evento con el slug " + slug);
        }
        if (datos.publicado() && (diasNuevos == null || diasNuevos.isEmpty())) {
            throw new OperacionNoPermitidaException(SIN_DIAS_NO_SE_PUBLICA);
        }
        Evento evento = eventos.save(new Evento(UUID.randomUUID(), slug, datos.nombre().trim(), null,
                null, null, datos.mensajeria().cierreRegistroMin(),
                datos.mensajeria().topeMensajesDia(), zonaEvento.getId(), reloj.instant()));
        // Un evento nuevo recuerda también a quien no confirmó, salvo que se pida lo contrario (V44).
        evento.recordarSinConfirmar(true);
        if (marcaId != null) {
            evento.asignarMarca(marcaId);
        }
        aplicar(evento, datos);
        (diasNuevos == null ? List.<Dia>of() : diasNuevos).forEach(d -> agregarDia(evento, d));
        auditoria.registrar(ACTOR, Acciones.EVENTO_CREADO, "EVENTO", evento.getId(), null,
                "{\"slug\":\"" + slug + "\"}");
        elegirPlantillas(evento, datos.plantillas());
        return evento;
    }

    /**
     * Archivar (spec 030): el evento deja de ofrecerse y de admitir inscripciones, y conserva todo lo suyo. Siempre se
     * puede; sobre uno ya archivado no hace nada (ni deja otra auditoría).
     */
    @Transactional
    public Evento archivar(UUID eventoId) {
        Evento evento = eventoSinGuardia(eventoId);
        if (!evento.isArchivado()) {
            evento.archivar(reloj.instant());
            auditoria.registrar(ACTOR, Acciones.EVENTO_ARCHIVADO, "EVENTO", evento.getId(), null, null);
        }
        return evento;
    }

    /** Lo contrario: el evento vuelve como estaba, con su {@code publicado} de antes. */
    @Transactional
    public Evento restaurar(UUID eventoId) {
        Evento evento = eventoSinGuardia(eventoId);
        if (evento.isArchivado()) {
            evento.restaurar();
            auditoria.registrar(ACTOR, Acciones.EVENTO_RESTAURADO, "EVENTO", evento.getId(), null, null);
        }
        return evento;
    }

    /** Sin secuencia de mensajes ({@code mensajeria} ausente) se queda la que tenía. */
    @Transactional
    public Evento actualizar(UUID eventoId, Datos datos) {
        Evento evento = evento(eventoId);
        validar(datos);
        if (datos.publicado() && !evento.isPublicado() && dias.findByEventoIdOrderByFechaAsc(eventoId).isEmpty()) {
            throw new OperacionNoPermitidaException(SIN_DIAS_NO_SE_PUBLICA);
        }
        aplicar(evento, datos);
        auditoria.registrar(ACTOR, Acciones.EVENTO_ACTUALIZADO, "EVENTO", evento.getId(), null, null);
        elegirPlantillas(evento, datos.plantillas());
        return evento;
    }

    /**
     * Quién dirige el evento y su rol (V37, specs/011): se escriben una vez y los heredan sus campañas.
     *
     * @param nombre en blanco lo deja sin dato
     * @param rol    en blanco vuelve al de siempre («Facilitador»)
     */
    @Transactional
    public Evento definirQuienDirige(UUID eventoId, String nombre, String rol) {
        Evento evento = evento(eventoId);
        if (Objects.equals(limpio(nombre), evento.getQuienDirige()) && Objects.equals(limpio(rol), evento.getQuienDirigeRol())) {
            return evento;
        }
        evento.definirQuienDirige(nombre, rol);
        auditoria.registrar(ACTOR, Acciones.EVENTO_ACTUALIZADO, "EVENTO", evento.getId(), "QUIEN_DIRIGE", null);
        return evento;
    }

    /**
     * Publicar el evento y encender (o apagar) su inscripción por WhatsApp de una vez, como lo pide «Aprobar
     * y publicar» de una campaña (specs/011, FR-017). Idempotente: si ya está así, no deja auditoría.
     */
    @Transactional
    public Evento publicar(UUID eventoId, boolean inscripcionWhatsapp) {
        Evento evento = evento(eventoId);
        if (dias.findByEventoIdOrderByFechaAsc(eventoId).isEmpty()) {
            throw new OperacionNoPermitidaException(SIN_DIAS_NO_SE_PUBLICA);
        }
        if (evento.isPublicado() && evento.isInscripcionWhatsapp() == inscripcionWhatsapp) {
            return evento;
        }
        evento.actualizarGeneral(evento.getNombre(), evento.getDescripcion(), true);
        evento.permitirInscripcionPorWhatsApp(inscripcionWhatsapp);
        auditoria.registrar(ACTOR, Acciones.EVENTO_ACTUALIZADO, "EVENTO", evento.getId(), "PUBLICADO",
                "{\"inscripcionWhatsapp\":" + inscripcionWhatsapp + "}");
        return evento;
    }

    private static String limpio(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip().replaceAll("\\s+", " ");
    }

    @Transactional
    public Evento agregarDia(UUID eventoId, Dia dia) {
        Evento evento = evento(eventoId);
        agregarDia(evento, dia);
        return evento;
    }

    /** Lo mismo, pero devuelve el día creado: las campañas lo enlazan a sí mismas. */
    @Transactional
    public DiaEvento crearDia(UUID eventoId, Dia dia) {
        return agregarDia(evento(eventoId), dia);
    }

    /**
     * Un día sin inscritos se cambia entero. Con inscritos solo la hora: la fecha ya está en sus
     * entradas y en lo que se les dijo. Al cambiar la hora, lo pendiente de ese día se mueve con
     * ella y las entradas valen hasta el nuevo fin ({@link HorarioDeDiaCambiado}).
     */
    @Transactional
    public Evento modificarDia(UUID eventoId, UUID diaId, Dia cambio) {
        Evento evento = evento(eventoId);
        validar(cambio);
        DiaEvento dia = diaDe(evento, diaId);
        if (inscritos(diaId) > 0 && !dia.getFecha().equals(cambio.fecha())) {
            throw new OperacionNoPermitidaException("Ese día tiene " + inscritos(diaId)
                    + " inscrito(s): se puede cambiar la hora, pero no la fecha.");
        }
        ZoneId zona = evento.getZona();
        Instant inicioAntes = dia.inicioEn(zona);
        Instant finAntes = dia.finEn(zona);
        dia.reprogramar(cambio.fecha(), cambio.inicio(), cambio.fin());
        aplicarLugar(dia, cambio);
        auditarDia(evento, diaId, "MODIFICADO");
        if (!inicioAntes.equals(dia.inicioEn(zona)) || !finAntes.equals(dia.finEn(zona))) {
            publicador.publishEvent(new HorarioDeDiaCambiado(evento.getId(), evento.getSlug(), diaId,
                    inicioAntes, finAntes, dia.inicioEn(zona), dia.finEn(zona)));
        }
        return evento;
    }

    /** El enlace de la sesión en línea del día (spec 039); vacío lo borra. Lo valida quien lo pide. */
    @Transactional
    public void cambiarEnlaceVirtual(UUID eventoId, UUID diaId, String enlace) {
        diaDe(evento(eventoId), diaId).cambiarEnlaceVirtual(vacioANulo(enlace));
    }

    @Transactional
    public Evento quitarDia(UUID eventoId, UUID diaId) {
        Evento evento = evento(eventoId);
        dias.delete(diaSinInscritos(evento, diaId, "quitar"));
        auditarDia(evento, diaId, "QUITADO");
        return evento;
    }

    /** El día tal como está; {@code 404} si no es de ese evento. */
    @Transactional(readOnly = true)
    public DiaEvento dia(UUID eventoId, UUID diaId) {
        return diaDe(eventoSinGuardia(eventoId), diaId);
    }

    public long inscritos(UUID diaId) {
        return inscripciones.countByDiaEventoId(diaId);
    }

    // ------------------------------------------------------------------ interno

    /**
     * La plantilla de cada paso del flujo. Solo vale una que Meta aprobó y que tenga exactamente las
     * variables que ese paso rellena: otra saldría rechazada (#132000) delante de un inscrito, o ni
     * saldría. Elegir la que ya tiene no se comprueba (puede ser una de antes de V19 que aún no se
     * sincronizó). Cada paso necesita la suya: el ejecutor reconoce el paso por el nombre.
     *
     * <p>Lo ya programado con la de antes pasa a la nueva ({@link PlantillasDeEventoCambiadas}).
     */
    private void elegirPlantillas(Evento evento, PlantillasEvento pedidas) {
        if (pedidas == null) {
            return;
        }
        PlantillasEvento antes = configuracion.load(evento.getSlug()).plantillas();
        Map<PasoPlantilla, String> elegidas = new EnumMap<>(PasoPlantilla.class);
        for (PasoPlantilla paso : PasoPlantilla.values()) {
            String pedida = paso.de(pedidas);
            if (pedida == null) {
                continue; // no viene: se queda la que tenía
            }
            String nombre = pedida.trim();
            if (!nombre.isEmpty() && !nombre.equals(paso.de(antes))) {
                comprobarPlantilla(paso, nombre);
            }
            elegidas.put(paso, nombre);
        }
        if (elegidas.isEmpty()) {
            return;
        }
        elegidas.forEach((paso, nombre) -> evento.elegirPlantilla(paso, nombre.isEmpty() ? null : nombre));
        // La misma entidad gestionada, ya con las elecciones: así sale lo que se enviará de verdad.
        PlantillasEvento despues = configuracion.load(evento.getSlug()).plantillas();
        Map<String, List<PasoPlantilla>> porNombre = java.util.Arrays.stream(PasoPlantilla.values())
                .collect(Collectors.groupingBy(p -> p.de(despues), LinkedHashMap::new, Collectors.toList()));
        porNombre.forEach((nombre, pasos) -> {
            if (pasos.size() > 1) {
                throw new DatoNoProcesableException("Cada paso necesita su propia plantilla: " + nombre
                        + " quedaría en " + pasos.stream().map(p -> p.name().toLowerCase(Locale.ROOT))
                        .collect(Collectors.joining(" y ")));
            }
        });
        Map<String, String> renombres = new LinkedHashMap<>();
        for (PasoPlantilla paso : PasoPlantilla.values()) {
            if (!Objects.equals(paso.de(antes), paso.de(despues))) {
                renombres.put(paso.de(antes), paso.de(despues));
            }
        }
        if (renombres.isEmpty()) {
            return;
        }
        String detalle = renombres.entrySet().stream()
                .map(e -> "\"" + e.getKey() + "\":\"" + e.getValue() + "\"")
                .collect(Collectors.joining(",", "{", "}"));
        auditoria.registrar(ACTOR, Acciones.EVENTO_PLANTILLAS_ELEGIDAS, "EVENTO", evento.getId(), null, detalle);
        publicador.publishEvent(new PlantillasDeEventoCambiadas(evento.getId(), evento.getSlug(), renombres));
    }

    private void comprobarPlantilla(PasoPlantilla paso, String nombre) {
        CatalogoPlantillas fuente = catalogo.getIfAvailable();
        if (fuente == null) {
            throw new DatoNoProcesableException("No se pueden elegir plantillas: el catálogo de WhatsApp no está "
                    + "disponible");
        }
        String que = "La plantilla " + nombre + " (paso " + paso.name().toLowerCase(Locale.ROOT) + ")";
        CatalogoPlantillas.Plantilla p = fuente.buscar(nombre).orElseThrow(() -> new DatoNoProcesableException(
                que + " no está en el CRM. Créala en Plantillas o sincroniza con Meta."));
        if (!p.aprobada()) {
            throw new DatoNoProcesableException(que + " está " + p.estado().replace('_', ' ').toLowerCase(Locale.ROOT)
                    + " en Meta: solo se puede elegir una aprobada");
        }
        if (p.variables() != paso.variables()) {
            throw new DatoNoProcesableException(que + " tiene " + p.variables() + " variable(s) y este paso rellena "
                    + paso.variables() + ": el mensaje saldría rechazado");
        }
        if (paso.imagen() && !p.conImagen()) {
            throw new DatoNoProcesableException(que + " no tiene cabecera de imagen y la entrada va con su QR en la "
                    + "imagen");
        }
    }

    private void aplicar(Evento evento, Datos datos) {
        evento.actualizarGeneral(datos.nombre().trim(), vacioANulo(datos.descripcion()), datos.publicado());
        if (datos.inscripcionWhatsapp() != null) { // null: quien guarda no conoce la opción, se deja como está
            evento.permitirInscripcionPorWhatsApp(datos.inscripcionWhatsapp());
        }
        Lugar lugar = conCoordenadasDelEnlace(evento,
                datos.lugar() == null ? new Lugar(null, null, null, null, null) : datos.lugar());
        evento.actualizarLugar(vacioANulo(lugar.sede()), vacioANulo(lugar.direccion()),
                vacioANulo(lugar.mapsUrl()), lugar.lat(), lugar.lng());
        Mensajeria m = datos.mensajeria();
        if (m != null) {
            evento.configurarMensajeria(m.recordatoriosMin(), m.qrMin(), m.encuestaPostMin(),
                    m.topeMensajesDia(), m.cierreRegistroMin());
            if (m.recordarSinConfirmar() != null) {
                evento.recordarSinConfirmar(m.recordarSinConfirmar());
            }
        }
        reemplazarInfo(evento, datos.info());
    }

    /**
     * Nadie escribe latitudes a mano: si hay enlace de Maps, las coordenadas salen de él. Mandan
     * cuando el enlace es nuevo o cambió (las de antes serían del lugar viejo) y cuando no había
     * ninguna. Si el enlace no las da, quedan las que vinieron.
     */
    private Lugar conCoordenadasDelEnlace(Evento evento, Lugar lugar) {
        return conCoordenadasDelEnlace(evento.getMapsUrl(), lugar);
    }

    private Lugar conCoordenadasDelEnlace(String enlaceAnterior, Lugar lugar) {
        String enlace = vacioANulo(lugar.mapsUrl());
        boolean faltan = lugar.lat() == null || lugar.lng() == null;
        boolean cambio = enlace != null && !enlace.equals(enlaceAnterior);
        if (enlace == null || !(faltan || cambio)) {
            return lugar;
        }
        return coordenadas.de(enlace)
                .map(c -> new Lugar(lugar.sede(), lugar.direccion(), lugar.mapsUrl(), c.lat(), c.lng()))
                .orElse(lugar);
    }

    private void reemplazarInfo(Evento evento, List<Info> info) {
        infos.deleteByEventoId(evento.getId());
        infos.flush();
        List<Info> utiles = info == null ? List.of()
                : info.stream().filter(i -> i.tipo() != null && i.texto() != null && !i.texto().isBlank()).toList();
        IntStream.range(0, utiles.size()).forEach(i -> infos.save(new EventoInfo(UUID.randomUUID(),
                evento.getId(), utiles.get(i).tipo(), utiles.get(i).texto().trim(), i)));
    }

    /** El lugar propio del día, con las coordenadas sacadas de su enlace como en el del evento. */
    private void aplicarLugar(DiaEvento dia, Dia cambio) {
        Lugar lugar = conCoordenadasDelEnlace(dia.getMapsUrl(), new Lugar(cambio.sede(), cambio.direccion(),
                cambio.mapsUrl(), cambio.lat(), cambio.lng()));
        dia.cambiarLugar(vacioANulo(lugar.sede()), vacioANulo(lugar.direccion()), vacioANulo(lugar.mapsUrl()),
                lugar.lat(), lugar.lng());
    }

    private DiaEvento agregarDia(Evento evento, Dia dia) {
        validar(dia);
        boolean repetido = dias.findByEventoIdOrderByFechaAsc(evento.getId()).stream()
                .anyMatch(d -> d.getFecha().equals(dia.fecha()));
        if (repetido) {
            throw new OperacionNoPermitidaException("El evento ya tiene un día el " + dia.fecha());
        }
        DiaEvento nuevo = new DiaEvento(UUID.randomUUID(), evento.getId(), dia.fecha(), dia.inicio(), dia.fin());
        aplicarLugar(nuevo, dia);
        nuevo = dias.save(nuevo);
        auditarDia(evento, nuevo.getId(), "AGREGADO");
        return nuevo;
    }

    private DiaEvento diaDe(Evento evento, UUID diaId) {
        return dias.findById(diaId)
                .filter(d -> d.getEventoId().equals(evento.getId()))
                .orElseThrow(() -> new RecursoNoEncontradoException("El evento no tiene el día " + diaId));
    }

    private DiaEvento diaSinInscritos(Evento evento, UUID diaId, String verbo) {
        DiaEvento dia = diaDe(evento, diaId);
        long inscritos = inscritos(diaId);
        if (inscritos > 0) {
            throw new OperacionNoPermitidaException("No se puede " + verbo + " un día con " + inscritos
                    + " inscrito(s): sus recordatorios y entradas ya dependen de esa fecha y hora.");
        }
        return dia;
    }

    private void validar(Datos datos) {
        if (datos.nombre() == null || datos.nombre().isBlank()) {
            throw new IllegalArgumentException("El evento necesita un nombre");
        }
        Mensajeria m = datos.mensajeria();
        if (m == null) {
            return; // se queda la que tenía (al crear, ya llega la de por defecto)
        }
        List<Integer> recordatorios = m.recordatoriosMin() == null ? List.of() : m.recordatoriosMin();
        if (recordatorios.stream().anyMatch(r -> r == null || r <= 0 || r > SEMANA_EN_MIN)) {
            throw new IllegalArgumentException("Cada recordatorio va entre 1 minuto y 7 días antes del inicio");
        }
        if (m.qrMin() < 0 || m.qrMin() > SEMANA_EN_MIN || m.encuestaPostMin() < 0 || m.encuestaPostMin() > SEMANA_EN_MIN) {
            throw new IllegalArgumentException("La entrada y la encuesta van entre 0 minutos y 7 días");
        }
        if (m.topeMensajesDia() < 1 || m.topeMensajesDia() > 20) {
            throw new IllegalArgumentException("El tope diario va de 1 a 20 mensajes por persona");
        }
    }

    private void validar(Dia dia) {
        if (dia == null || dia.fecha() == null || dia.inicio() == null || dia.fin() == null) {
            throw new IllegalArgumentException("Cada día necesita fecha, hora de inicio y hora de fin");
        }
        if (!dia.fin().isAfter(dia.inicio())) {
            throw new IllegalArgumentException("La hora de fin tiene que ser posterior a la de inicio");
        }
    }

    /** El evento para editarlo: uno archivado no se toca hasta restaurarlo (spec 030). */
    private Evento evento(UUID eventoId) {
        Evento evento = eventoSinGuardia(eventoId);
        if (evento.isArchivado()) {
            throw new OperacionNoPermitidaException(ARCHIVADO_NO_SE_EDITA);
        }
        return evento;
    }

    private Evento eventoSinGuardia(UUID eventoId) {
        return eventos.findById(eventoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el evento " + eventoId));
    }

    private void auditarDia(Evento evento, UUID diaId, String que) {
        auditoria.registrar(ACTOR, Acciones.DIA_EVENTO_CAMBIADO, "EVENTO", evento.getId(), que,
                "{\"dia\":\"" + diaId + "\"}");
    }

    /** «Renaser Week · Arequipa» → {@code renaser-week-arequipa}; si está tomado, {@code -2}, {@code -3}… */
    private String slugLibre(String nombre) {
        String base = Normalizer.normalize(nombre, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+|-+$)", "");
        if (base.length() > SLUG_MAX - 4) {
            base = base.substring(0, SLUG_MAX - 4).replaceAll("-+$", "");
        }
        if (base.isEmpty()) {
            base = "evento";
        }
        String slug = base;
        for (int n = 2; eventos.findBySlug(slug).isPresent(); n++) {
            slug = base + "-" + n;
        }
        return slug;
    }

    private static String vacioANulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto.trim();
    }
}
