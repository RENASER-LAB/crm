package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.renaser.crm.renaser_crm.attendee.ConfiguracionDeEventos;
import com.renaser.crm.renaser_crm.attendee.CoordenadasDeMaps;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.GestionEventos;
import com.renaser.crm.renaser_crm.attendee.MarcaDelEvento;
import com.renaser.crm.renaser_crm.attendee.NumerosDeEvento;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.CondicionesCampana;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.revision.HuellaEvento;
import com.renaser.crm.renaser_crm.recorridos.RecorridosCampana;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * El alta en una pantalla (specs/011, historia 2, FR-010): el evento (o uno que ya existe), su campaña y su
 * primera landing en un solo paso y en una sola transacción. Cada dato se escribe una vez, en su nivel; lo
 * demás queda con su valor de siempre (mensajes automáticos, tope diario, cierre del registro, dirección del
 * registro, nombre de la campaña y de la landing).
 *
 * <p><b>Idempotente</b> ({@code Idempotency-Key}, {@code crm.alta_idempotencia}): un reintento con la misma
 * clave y el mismo cuerpo devuelve lo ya creado, así que cerrar la pestaña a mitad o pulsar dos veces nunca
 * duplica. La misma clave con otro cuerpo es un 409 {@code clave_reutilizada}.
 *
 * <p>Lo que no vale se dice por campo y en llano (422 {@code campos}) antes de crear nada.
 */
@Service
public class AltaCampana {

    static final String ACTOR = GestionCampanas.ACTOR;
    public static final String ALTA_COMBINADA = "ALTA_COMBINADA";
    public static final String PRIMERA_LANDING = "Landing 1";
    static final int NOMBRE_EVENTO_MIN = 3;
    static final int NOMBRE_EVENTO_MAX = 120;
    static final int PROGRAMA_MAX = 4000;
    static final int SEDE_MAX = 160;
    static final int DIRECCION_MAX = 240;
    private static final Locale PERU = Locale.forLanguageTag("es-PE");

    // ------------------------------------------------------------------ el cuerpo (Alta del contrato)

    public record Alta(UUID eventoId, EventoAlta evento, DatosCampana campana, UUID copiarDe, Boolean prepararConIA) {

        public boolean conIa() {
            return prepararConIA == null || prepararConIA;
        }
    }

    /**
     * @param numeros los números de WhatsApp que atienden el evento, el primero es el de los enlaces (spec 025);
     *                ausente deja los que había (o, en un evento nuevo, los de su marca y, si no tiene, el principal)
     * @param marcaId la marca organizadora de un evento nuevo (spec 029, fase 2); ausente = Paraíso Renaser. En un
     *                evento que ya existe se ignora
     */
    public record EventoAlta(String nombre, String programa, String quienDirige, String quienDirigeRol, String slug,
                             @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                             List<UUID> numeros,
                             @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                             UUID marcaId) {

        /** Sin marca: la forma de antes de la fase 2 de la spec 029. */
        public EventoAlta(String nombre, String programa, String quienDirige, String quienDirigeRol, String slug,
                          List<UUID> numeros) {
            this(nombre, programa, quienDirige, quienDirigeRol, slug, numeros, null);
        }

        /** Sin números: la forma de antes de la spec 025. */
        public EventoAlta(String nombre, String programa, String quienDirige, String quienDirigeRol, String slug) {
            this(nombre, programa, quienDirige, quienDirigeRol, slug, null, null);
        }
    }

    public record DiaAlta(LocalDate fecha, @JsonFormat(pattern = "HH:mm") LocalTime inicio,
                          @JsonFormat(pattern = "HH:mm") LocalTime fin) {
    }

    public record DatosCampana(String nombre, List<DiaAlta> dias, String ciudad, String sede, String direccion,
                               String mapsUrl, String comoLlegar, Integer cupos, CondicionesCampana.Modalidad modalidad,
                               CondicionesCampana.Acceso acceso, BigDecimal precio, String moneda, String enlacePago,
                               String quienDirige, @JsonFormat(pattern = "HH:mm") LocalTime horaRegistro,
                               String saludoWa, CondicionesCampana.ModoCobro modoCobro,
                               @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                               String enlaceVirtual) {

        /** Sin enlace de la sesión: la forma de antes de la spec 039. */
        public DatosCampana(String nombre, List<DiaAlta> dias, String ciudad, String sede, String direccion,
                            String mapsUrl, String comoLlegar, Integer cupos, CondicionesCampana.Modalidad modalidad,
                            CondicionesCampana.Acceso acceso, BigDecimal precio, String moneda, String enlacePago,
                            String quienDirige, LocalTime horaRegistro, String saludoWa,
                            CondicionesCampana.ModoCobro modoCobro) {
            this(nombre, dias, ciudad, sede, direccion, mapsUrl, comoLlegar, cupos, modalidad, acceso, precio, moneda,
                    enlacePago, quienDirige, horaRegistro, saludoWa, modoCobro, null);
        }
    }

    /** @param repetida un reintento con la misma clave: el controlador responde 200 en vez de 201 */
    public record AltaCreada(UUID eventoId, UUID campanaId, UUID varianteId, List<BorradorVista> borradores,
                             @com.fasterxml.jackson.annotation.JsonIgnore boolean repetida) {
    }

    /** Lo que sí se va a crear, ya validado y con los valores por defecto puestos. */
    private record Plan(Evento existente, String nombreCampana, boolean nombreDado, List<DiasDeCampana.DiaPedido> dias,
                        CondicionesCampana condiciones, String saludo, Campana playbook) {
    }

    private final GestionEventos gestionEventos;
    private final NumerosDeEvento numerosDeEvento;
    private final MarcaDelEvento marcaDelEvento;
    private final GestionCampanas gestionCampanas;
    private final GestionVariantes gestionVariantes;
    private final EventosDeCampanas eventos;
    private final CampanaRepository campanas;
    private final BorradoresIA borradores;
    private final AuditoriaService auditoria;
    private final CatalogoDePlaybooks playbooks;
    private final RecorridosCampana recorridos;
    private final org.springframework.beans.factory.ObjectProvider<com.renaser.crm.renaser_crm.shared.ports.CalendarioDePlaybook> calendarios;
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final Clock reloj;
    private final ZoneId zona;

    public AltaCampana(GestionEventos gestionEventos, NumerosDeEvento numerosDeEvento, MarcaDelEvento marcaDelEvento, GestionCampanas gestionCampanas, GestionVariantes gestionVariantes,
                       EventosDeCampanas eventos, CampanaRepository campanas, BorradoresIA borradores,
                       AuditoriaService auditoria, CatalogoDePlaybooks playbooks, RecorridosCampana recorridos,
                       JdbcClient jdbc, ObjectMapper json, PlatformTransactionManager transacciones, Clock reloj,
                       ZoneId zona, org.springframework.beans.factory.ObjectProvider<com.renaser.crm.renaser_crm.shared.ports.CalendarioDePlaybook> calendarios) {
        this.calendarios = calendarios;
        this.playbooks = playbooks;
        this.recorridos = recorridos;
        this.gestionEventos = gestionEventos;
        this.numerosDeEvento = numerosDeEvento;
        this.marcaDelEvento = marcaDelEvento;
        this.gestionCampanas = gestionCampanas;
        this.gestionVariantes = gestionVariantes;
        this.eventos = eventos;
        this.campanas = campanas;
        this.borradores = borradores;
        this.auditoria = auditoria;
        this.jdbc = jdbc;
        this.json = json;
        this.tx = new TransactionTemplate(transacciones);
        this.reloj = reloj;
        this.zona = zona;
    }

    /** Los mensajes automáticos de siempre para un evento nuevo: los mismos que propone la consola. */
    public static GestionEventos.Mensajeria mensajeriaDeSiempre() {
        return new GestionEventos.Mensajeria(ConfiguracionDeEventos.RECORDATORIOS_POR_DEFECTO,
                ConfiguracionDeEventos.QR_POR_DEFECTO, ConfiguracionDeEventos.ENCUESTA_POR_DEFECTO, 8, -180);
    }

    public AltaCreada crear(UUID clave, Alta alta) {
        if (clave == null) {
            throw new IllegalArgumentException("Falta la cabecera Idempotency-Key");
        }
        if (alta == null) {
            throw new CamposInvalidosException(Map.of("campana.dias", "Elige la fecha de la campaña."));
        }
        String huella = huella(alta);
        Optional<AltaCreada> previa = previa(clave, huella);
        if (previa.isPresent()) {
            return previa.get();
        }
        try {
            AltaCreada creada = tx.execute(estado -> crearEnTransaccion(clave, huella, alta));
            if (alta.conIa()) {
                borradores.lanzarPendientes(creada.campanaId());
            }
            return creada;
        } catch (DataIntegrityViolationException e) {
            // Otra petición con la misma clave ganó la carrera: la suya es la buena.
            return previa(clave, huella).orElseThrow(() -> e);
        }
    }

    // ------------------------------------------------------------------ interno

    private AltaCreada crearEnTransaccion(UUID clave, String huella, Alta alta) {
        Plan plan = validar(alta);
        // Los números se comprueban antes de crear nada: un id equivocado no deja un evento a medias.
        UUID marca = plan.existente() != null ? null
                : marcaDelEvento.resolver(alta.evento() == null ? null : alta.evento().marcaId());
        List<NumerosDeEvento.Elegido> numeros = alta.evento() == null || alta.evento().numeros() == null
                ? (marca == null ? null : propuestosOPrincipal(marca))
                : numerosDeEvento.resolver(alta.evento().numeros());
        Evento evento = plan.existente() != null ? plan.existente() : eventoNuevo(alta.evento(), marca);
        if (numeros != null) {
            numerosDeEvento.guardar(evento.getId(), numeros);
        }
        if (plan.existente() != null && evento.getQuienDirige() == null && alta.evento() != null
                && vacioANulo(alta.evento().quienDirige()) != null) {
            // Un evento de antes sin quién dirige: se escribe una vez y queda para todas sus campañas.
            gestionEventos.definirQuienDirige(evento.getId(), alta.evento().quienDirige(), alta.evento().quienDirigeRol());
        }

        String nombre = plan.nombreCampana();
        if (campanas.existsByEventoIdAndNombreIgnoreCase(evento.getId(), nombre)) {
            if (plan.nombreDado()) {
                throw new ConflictoException("nombre_repetido", "Ya hay una campaña llamada «" + nombre
                        + "» en este evento. Ponle otro nombre o déjalo vacío.");
            }
            nombre = nombreLibre(evento.getId(), nombre);
        }
        Campana campana;
        try {
            campana = gestionCampanas.crear(evento.getId(), nombre, null, plan.saludo(), plan.dias());
        } catch (OperacionNoPermitidaException e) {
            throw new ConflictoException("dia_ocupado", "Ese día ya tiene una campaña de este evento con otro "
                    + "horario o en otra sede. Elige otra fecha, o usa el mismo horario y sede.");
        }
        CondicionesCampana condiciones = plan.condiciones();
        if (condiciones.quienDirige() != null
                && condiciones.quienDirige().equalsIgnoreCase(Optional.ofNullable(evento.getQuienDirige()).orElse(""))) {
            // Es el mismo del evento: se hereda, no se repite.
            condiciones = conQuienDirige(condiciones, null);
        }
        campana.fijarCondiciones(condiciones, reloj.instant());
        Variante variante = gestionVariantes.crear(campana.getId(), PRIMERA_LANDING, null);
        if (plan.playbook() != null) {
            // Spec 039: desde un playbook nace además con su conversación (borrador, sin publicar y sin programar nada).
            recorridos.copiarBorrador(plan.playbook().getId(), campana.getId(), clave.toString());
            // Spec 044: y con su calendario de grupos, con fechas reales y sin programar nada (el publicador nace apagado).
            calendarios.ifAvailable(c -> c.copiar(plan.playbook().getId(), campana.getId()));
        }

        List<BorradorVista> preparados = alta.conIa()
                ? borradores.encolar(campana.getId(), variante.getId(), true)
                : List.of();
        jdbc.sql("insert into crm.alta_idempotencia (clave, huella, evento_id, campana_id, variante_id, creado_en)"
                        + " values (:clave, :huella, :evento, :campana, :variante, :ahora)")
                .param("clave", clave).param("huella", huella).param("evento", evento.getId())
                .param("campana", campana.getId()).param("variante", variante.getId())
                .param("ahora", java.sql.Timestamp.from(reloj.instant())).update();
        auditoria.registrarConClave(ACTOR, ALTA_COMBINADA, "CAMPANA", campana.getId(), clave.toString(),
                plan.existente() == null ? "EVENTO_NUEVO" : "EVENTO_EXISTENTE",
                "{\"evento\":\"" + evento.getId() + "\",\"variante\":\"" + variante.getId() + "\",\"copiarDe\":"
                        + GestionCampanas.comillas(alta.copiarDe()) + ",\"ia\":" + alta.conIa()
                        + (plan.playbook() == null ? "" : ",\"playbook\":\"" + plan.playbook().getPlaybook() + "\"")
                        + "}");
        return new AltaCreada(evento.getId(), campana.getId(), variante.getId(), preparados, false);
    }

    /** Los números de la marca para un evento nuevo; {@code null} si no tiene (queda el principal, como siempre). */
    private List<NumerosDeEvento.Elegido> propuestosOPrincipal(UUID marca) {
        List<NumerosDeEvento.Elegido> propuestos = numerosDeEvento.propuestosDeMarca(marca);
        return propuestos.isEmpty() ? null : propuestos;
    }

    private Evento eventoNuevo(EventoAlta e, UUID marca) {
        GestionEventos.Datos datos = new GestionEventos.Datos(e.nombre().strip(), vacioANulo(e.programa()), false,
                null, mensajeriaDeSiempre(), List.of(), false);
        Evento evento;
        try {
            evento = gestionEventos.crear(vacioANulo(e.slug()), datos, List.of(), marca);
        } catch (OperacionNoPermitidaException ocupado) {
            throw new CamposInvalidosException(Map.of("evento.slug",
                    "Ese enlace de registro ya lo usa otro evento: elige otro o déjalo como viene."));
        }
        gestionEventos.definirQuienDirige(evento.getId(), e.quienDirige(), e.quienDirigeRol());
        return evento;
    }

    /** Todo lo que no vale, por campo; si nada falla, lo que se va a crear. */
    private Plan validar(Alta alta) {
        Map<String, String> errores = new LinkedHashMap<>();
        Evento existente = null;
        if (alta.eventoId() != null) {
            existente = eventos.evento(alta.eventoId());
            boolean sinQuien = existente.getQuienDirige() == null
                    && (alta.evento() == null || vacioANulo(alta.evento().quienDirige()) == null)
                    && (alta.campana() == null || vacioANulo(alta.campana().quienDirige()) == null);
            if (sinQuien) {
                errores.put("evento.quienDirige", "Este evento todavía no dice quién lo dirige: escríbelo una vez y "
                        + "queda para todas sus campañas.");
            }
            if (alta.evento() != null) {
                validarQuienDirige(alta.evento(), errores, false);
            }
        } else {
            validarEventoNuevo(alta.evento(), errores);
        }

        Campana origen = alta.copiarDe() == null ? null : campanas.findById(alta.copiarDe())
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + alta.copiarDe()
                        + " para copiar"));
        if (origen != null && origen.esPlaybook()) {
            // 409 antes de crear nada: un tipo sin contenido no se ofrece ni se puede pedir.
            boolean disponible = playbooks.deLaCampana(origen.getId()).map(CatalogoDePlaybooks.Playbook::disponible)
                    .orElse(false);
            if (!disponible) {
                throw new ConflictoException("playbook_sin_contenido",
                        "Este playbook todavía no tiene contenido: elige otro o empieza sin playbook.");
            }
        }
        CondicionesCampana.Acceso accesoDelModelo = origen != null && origen.esPlaybook()
                ? playbooks.accesoDelModelo(origen.getId()) : null;
        DatosCampana c = alta.campana() == null
                ? new DatosCampana(null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                        null, null, null, null)
                : alta.campana();

        List<DiasDeCampana.DiaPedido> dias = validarDias(c, errores);
        if (vacioANulo(c.ciudad()) == null) {
            errores.put("campana.ciudad", "Escribe la ciudad donde es.");
        }
        String sede = vacioANulo(c.sede());
        if (sede == null) {
            errores.put("campana.sede", "Escribe el nombre del lugar, por ejemplo «Hotel Libertador».");
        } else if (sede.length() > SEDE_MAX) {
            errores.put("campana.sede", "El nombre del lugar va hasta " + SEDE_MAX + " caracteres.");
        }
        if (vacioANulo(c.direccion()) != null && c.direccion().strip().length() > DIRECCION_MAX) {
            errores.put("campana.direccion", "La dirección va hasta " + DIRECCION_MAX + " caracteres.");
        }
        String maps = vacioANulo(c.mapsUrl());
        if (maps != null && !CoordenadasDeMaps.esEnlaceDeMaps(maps)) {
            errores.put("campana.mapsUrl", "Ese enlace no es de Google Maps. Abre el lugar en Google Maps, pulsa "
                    + "«Compartir» y pega aquí el enlace.");
        }
        String nombre = vacioANulo(c.nombre());
        if (nombre != null && nombre.length() > GestionCampanas.NOMBRE_MAX) {
            errores.put("campana.nombre", "El nombre de la campaña va hasta " + GestionCampanas.NOMBRE_MAX
                    + " caracteres.");
        }
        String saludo = vacioANulo(c.saludoWa());
        if (saludo != null && FraseDeEntrada.normalizar(saludo).length() < FraseDeEntrada.MINIMO) {
            errores.put("campana.saludoWa", "La frase de entrada necesita al menos " + FraseDeEntrada.MINIMO
                    + " letras, o activaría la ruta con cualquier saludo.");
        }
        if (saludo == null && origen != null) {
            saludo = origen.getSaludoWa();
        }
        if (saludo != null && saludo.length() > GestionCampanas.SALUDO_MAX) {
            errores.put("campana.saludoWa", "El saludo de WhatsApp va hasta " + GestionCampanas.SALUDO_MAX
                    + " caracteres.");
        }

        CondicionesCampana condiciones = conOrigen(new CondicionesCampana(c.ciudad(), c.cupos(), c.modalidad(),
                c.acceso(), c.precio(), c.moneda(), c.enlacePago(), c.comoLlegar(), c.quienDirige(), c.horaRegistro(),
                c.modoCobro()),
                origen, accesoDelModelo).normalizada();
        condiciones.errores().forEach((campo, mensaje) -> errores.putIfAbsent("campana." + campo, mensaje));
        String enlace = EnlaceDeSesion.limpio(c.enlaceVirtual());
        EnlaceDeSesion.validar(enlace, condiciones.modalidad(), "campana.enlaceVirtual", errores);

        if (!errores.isEmpty()) {
            throw new CamposInvalidosException(errores);
        }
        String nombreCampana = nombre != null ? nombre : nombrePorDefecto(condiciones.ciudad(), dias);
        List<DiasDeCampana.DiaPedido> conLugar = dias.stream()
                .map(d -> new DiasDeCampana.DiaPedido(null, d.fecha(), d.inicio(), d.fin(), sede,
                        vacioANulo(c.direccion()), maps, enlace))
                .toList();
        return new Plan(existente, nombreCampana, nombre != null, conLugar, condiciones, saludo,
                origen != null && origen.esPlaybook() ? origen : null);
    }

    private static void validarEventoNuevo(EventoAlta e, Map<String, String> errores) {
        String nombre = e == null ? null : vacioANulo(e.nombre());
        if (nombre == null) {
            errores.put("evento.nombre", "Escribe el nombre del evento.");
        } else if (nombre.length() < NOMBRE_EVENTO_MIN || nombre.length() > NOMBRE_EVENTO_MAX) {
            errores.put("evento.nombre", "El nombre del evento va de " + NOMBRE_EVENTO_MIN + " a " + NOMBRE_EVENTO_MAX
                    + " caracteres.");
        }
        if (e == null || vacioANulo(e.quienDirige()) == null) {
            errores.put("evento.quienDirige", "Escribe quién dirige el evento: sale en la landing y en el flyer.");
        } else {
            validarQuienDirige(e, errores, true);
        }
        if (e != null && e.programa() != null && e.programa().strip().length() > PROGRAMA_MAX) {
            errores.put("evento.programa", "El programa va hasta " + PROGRAMA_MAX + " caracteres.");
        }
        String slug = e == null ? null : vacioANulo(e.slug());
        if (slug != null && !slug.matches("[a-z0-9]+(-[a-z0-9]+)*")) {
            errores.put("evento.slug", "El enlace de registro solo admite minúsculas, números y guiones.");
        }
    }

    private static void validarQuienDirige(EventoAlta e, Map<String, String> errores, boolean nuevo) {
        String quien = vacioANulo(e.quienDirige());
        if (quien != null && (quien.length() < Evento.QUIEN_DIRIGE_MIN || quien.length() > Evento.QUIEN_DIRIGE_MAX)) {
            errores.put("evento.quienDirige", "Quién dirige va de " + Evento.QUIEN_DIRIGE_MIN + " a "
                    + Evento.QUIEN_DIRIGE_MAX + " caracteres.");
        }
        String rol = vacioANulo(e.quienDirigeRol());
        if (rol != null && rol.length() > Evento.ROL_MAX) {
            errores.put("evento.quienDirigeRol", "El rol va hasta " + Evento.ROL_MAX + " caracteres.");
        }
    }

    /** Fecha de hoy en adelante, inicio antes que el fin y sin fechas repetidas; en orden de fecha y hora. */
    private List<DiasDeCampana.DiaPedido> validarDias(DatosCampana c, Map<String, String> errores) {
        List<DiaAlta> pedidos = c.dias() == null ? List.of() : c.dias();
        if (pedidos.isEmpty()) {
            errores.put("campana.dias", "Elige la fecha de la campaña.");
            return List.of();
        }
        LocalDate hoy = LocalDate.now(reloj.withZone(zona));
        Set<LocalDate> vistas = new HashSet<>();
        List<DiasDeCampana.DiaPedido> dias = new ArrayList<>();
        for (int i = 0; i < pedidos.size(); i++) {
            DiaAlta d = pedidos.get(i);
            String campo = "campana.dias." + i;
            if (d == null || d.fecha() == null) {
                errores.put(campo + ".fecha", "Elige la fecha.");
                continue;
            }
            if (d.fecha().isBefore(hoy)) {
                errores.put(campo + ".fecha", "Esa fecha ya pasó: elige una de hoy en adelante.");
            } else if (!vistas.add(d.fecha())) {
                errores.put(campo + ".fecha", "Esta fecha ya está en la lista.");
            }
            if (d.inicio() == null || d.fin() == null) {
                errores.put(campo + ".inicio", "Pon la hora de inicio y la de fin (por ejemplo, 18:00 a 21:00).");
            } else if (!d.fin().isAfter(d.inicio())) {
                errores.put(campo + ".fin", "La hora de fin tiene que ser después del inicio.");
            }
            dias.add(new DiasDeCampana.DiaPedido(null, d.fecha(), d.inicio(), d.fin(), null, null, null));
        }
        dias.sort(java.util.Comparator.comparing(DiasDeCampana.DiaPedido::fecha,
                java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
        return dias;
    }

    /** «Copiar de una campaña anterior»: lo que la petición no trae sale de esa campaña; los días nunca. */
    private static CondicionesCampana conOrigen(CondicionesCampana pedidas, Campana origen,
                                                CondicionesCampana.Acceso accesoDelModelo) {
        if (origen == null) {
            return pedidas;
        }
        CondicionesCampana o = origen.condiciones();
        return new CondicionesCampana(
                pedidas.ciudad() != null ? pedidas.ciudad() : o.ciudad(),
                pedidas.cupos() != null ? pedidas.cupos() : o.cupos(),
                pedidas.modalidad() != null ? pedidas.modalidad() : o.modalidad(),
                pedidas.acceso() != null ? pedidas.acceso() : accesoDelModelo != null ? accesoDelModelo : o.acceso(),
                pedidas.precio() != null ? pedidas.precio() : o.precio(),
                pedidas.moneda() != null ? pedidas.moneda() : o.moneda(),
                pedidas.enlacePago() != null ? pedidas.enlacePago() : o.enlacePago(),
                pedidas.comoLlegar() != null ? pedidas.comoLlegar() : o.comoLlegar(),
                pedidas.quienDirige() != null ? pedidas.quienDirige() : o.quienDirige(),
                pedidas.horaRegistro() != null ? pedidas.horaRegistro() : o.horaRegistro(),
                pedidas.modoCobro() != null ? pedidas.modoCobro() : o.modoCobro());
    }

    private static CondicionesCampana conQuienDirige(CondicionesCampana c, String quien) {
        return new CondicionesCampana(c.ciudad(), c.cupos(), c.modalidad(), c.acceso(), c.precio(), c.moneda(),
                c.enlacePago(), c.comoLlegar(), quien, c.horaRegistro(), c.modoCobro());
    }

    /** «Arequipa · octubre»: la ciudad y el mes de la primera fecha. */
    static String nombrePorDefecto(String ciudad, List<DiasDeCampana.DiaPedido> dias) {
        String mes = dias.isEmpty() || dias.getFirst().fecha() == null ? ""
                : dias.getFirst().fecha().getMonth().getDisplayName(TextStyle.FULL, PERU).toLowerCase(PERU);
        String nombre = ciudad == null ? "Campaña" : ciudad;
        nombre = mes.isEmpty() ? nombre : nombre + " · " + mes;
        return nombre.length() > GestionCampanas.NOMBRE_MAX ? nombre.substring(0, GestionCampanas.NOMBRE_MAX) : nombre;
    }

    private String nombreLibre(UUID eventoId, String base) {
        String recortado = base.length() > GestionCampanas.NOMBRE_MAX - 5
                ? base.substring(0, GestionCampanas.NOMBRE_MAX - 5) : base;
        for (int n = 2; ; n++) {
            String candidato = recortado + " (" + n + ")";
            if (!campanas.existsByEventoIdAndNombreIgnoreCase(eventoId, candidato)) {
                return candidato;
            }
        }
    }

    /** Lo ya creado con esta clave; 409 si la clave se usó con otro cuerpo. */
    private Optional<AltaCreada> previa(UUID clave, String huella) {
        List<Map<String, Object>> filas = jdbc.sql("select huella, evento_id, campana_id, variante_id"
                + " from crm.alta_idempotencia where clave = :clave").param("clave", clave).query().listOfRows();
        if (filas.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> f = filas.getFirst();
        if (!huella.equals(f.get("huella"))) {
            throw new ConflictoException("clave_reutilizada", "Esta alta ya se usó con otros datos. Recarga la "
                    + "página para empezar una nueva.");
        }
        UUID campanaId = uuid(f.get("campana_id"));
        return Optional.of(new AltaCreada(uuid(f.get("evento_id")), campanaId, uuid(f.get("variante_id")),
                borradores.de(campanaId), true));
    }

    private static UUID uuid(Object valor) {
        return valor instanceof UUID u ? u : UUID.fromString(valor.toString());
    }

    private String huella(Alta alta) {
        return HuellaEvento.sha256(json.writeValueAsBytes(alta));
    }

    static String vacioANulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }
}
