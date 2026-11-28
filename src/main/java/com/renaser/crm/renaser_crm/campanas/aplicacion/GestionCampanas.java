package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.CodigosCampana;
import com.renaser.crm.renaser_crm.campanas.dominio.CondicionesCampana;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Crear, editar y archivar campañas (FR-001). Una campaña es de un solo evento y, si se ata a un
 * día, ese día tiene que ser de ese evento: la revisión y el HTML final dependen de ello.
 *
 * <p>Archivar no borra nada: las variantes se archivan con ella y su HTML ya desplegado sigue
 * registrando (US4 esc. 4). Solo deja de poder editarse y aprobarse.
 */
@Service
public class GestionCampanas {

    static final String ACTOR = "consola";
    static final int NOMBRE_MAX = 120;
    static final int SALUDO_MAX = 200;

    private final CampanaRepository campanas;
    private final VarianteRepository variantes;
    private final CodigosCampana codigos;
    private final EventosDeCampanas eventos;
    private final AuditoriaService auditoria;
    private final Clock reloj;
    private final DiasDeCampana diasDeCampana;

    public GestionCampanas(CampanaRepository campanas, VarianteRepository variantes, CodigosCampana codigos,
                           EventosDeCampanas eventos, AuditoriaService auditoria, Clock reloj,
                           DiasDeCampana diasDeCampana) {
        this.diasDeCampana = diasDeCampana;
        this.campanas = campanas;
        this.variantes = variantes;
        this.codigos = codigos;
        this.eventos = eventos;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    /** Sin días: la forma de antes (un día del evento o ninguno). */
    @Transactional
    public Campana crear(UUID eventoId, String nombre, UUID diaEventoId, String saludoWa) {
        return crear(eventoId, nombre, diaEventoId, saludoWa, null);
    }

    /**
     * @param dias si vienen, la campaña trae sus propias fechas (y su sede): se crean como días del
     *             evento y son suyos; {@code diaEventoId} pasa a ser el primero. Sin ellos, como antes.
     */
    @Transactional
    public Campana crear(UUID eventoId, String nombre, UUID diaEventoId, String saludoWa,
                         List<DiasDeCampana.DiaPedido> dias) {
        eventos.evento(eventoId);
        String limpio = nombre(nombre, NOMBRE_MAX);
        FraseDeEntrada.exigirLargo(saludoWa);
        if (dias == null) {
            exigirDiaDelEvento(eventoId, diaEventoId);
        } else {
            exigirDiasNuevos(dias);
            exigirEnlaces(dias, null);
            diaEventoId = null;
        }
        if (campanas.existsByEventoIdAndNombreIgnoreCase(eventoId, limpio)) {
            throw new OperacionNoPermitidaException("Ya hay una campaña llamada «" + limpio + "» en este evento");
        }
        Campana campana = campanas.save(new Campana(Uuid7.nuevo(reloj), eventoId, diaEventoId, limpio,
                codigos.nuevo(), saludo(saludoWa), ACTOR, reloj.instant()));
        if (dias == null) {
            diasDeCampana.alinearConDiaPrincipal(campana.getId(), diaEventoId);
        } else {
            diaEventoId = diasDeCampana.reemplazar(eventoId, campana.getId(), dias);
            campana.editar(limpio, diaEventoId, campana.getSaludoWa(), reloj.instant());
        }
        auditoria.registrar(ACTOR, Acciones.CAMPANA_CREADA, "CAMPANA", campana.getId(), null,
                "{\"evento\":\"" + eventoId + "\",\"dia\":" + comillas(diaEventoId) + "}");
        return campana;
    }

    @Transactional
    public Campana editar(UUID campanaId, String nombre, UUID diaEventoId, String saludoWa) {
        return editar(campanaId, nombre, diaEventoId, saludoWa, null);
    }

    /**
     * @param dias si vienen, son todos los días de la campaña: los que traen {@code id} se
     *             actualizan, los nuevos se crean y los que faltan se quitan (409 si tienen
     *             inscritos). {@code diaEventoId} se ignora y pasa a ser el primero. Sin ellos, la
     *             consola de antes: solo {@code diaEventoId}.
     */
    @Transactional
    public Campana editar(UUID campanaId, String nombre, UUID diaEventoId, String saludoWa,
                          List<DiasDeCampana.DiaPedido> dias) {
        exigirEnlaces(dias, campana(campanaId).getModalidad());
        return editarDias(campanaId, nombre, diaEventoId, saludoWa, dias);
    }

    private Campana editarDias(UUID campanaId, String nombre, UUID diaEventoId, String saludoWa,
                               List<DiasDeCampana.DiaPedido> dias) {
        Campana campana = campana(campanaId);
        campana.exigirActiva();
        String limpio = nombre(nombre, NOMBRE_MAX);
        // Solo si la frase cambia: no se rechaza una campaña por la frase corta que el equipo ya tenía (A-02).
        if (!FraseDeEntrada.normalizar(saludoWa).equals(FraseDeEntrada.normalizar(campana.getSaludoWa()))) {
            FraseDeEntrada.exigirLargo(saludoWa);
        }
        if (dias == null) {
            exigirDiaDelEvento(campana.getEventoId(), diaEventoId);
        }
        boolean repetido = campanas.findByEventoIdOrderByCreadoEnAsc(campana.getEventoId()).stream()
                .anyMatch(c -> !c.getId().equals(campanaId) && c.getNombre().equalsIgnoreCase(limpio));
        if (repetido) {
            throw new OperacionNoPermitidaException("Ya hay una campaña llamada «" + limpio + "» en este evento");
        }
        var enlacesAntes = diasDeCampana.enlaces(campanaId);
        if (dias == null) {
            diasDeCampana.alinearConDiaPrincipal(campanaId, diaEventoId);
        } else {
            diaEventoId = diasDeCampana.reemplazar(campana.getEventoId(), campanaId, dias);
        }
        campana.editar(limpio, diaEventoId, saludo(saludoWa), reloj.instant());
        // FR-06: cambiar el enlace con inscritos es válido y queda en la auditoría (el enlace no se copia: puede traer clave).
        boolean enlaceCambio = dias != null && !enlacesAntes.equals(diasDeCampana.enlaces(campanaId));
        auditoria.registrar(ACTOR, Acciones.CAMPANA_EDITADA, "CAMPANA", campanaId, null,
                "{\"dia\":" + comillas(diaEventoId) + (enlaceCambio ? ",\"cambio\":\"enlaceVirtual\"" : "") + "}");
        return campana;
    }

    /**
     * Guardar desde la consola de la spec 011: lo de siempre más cuándo, dónde y cuánto, sin pisar a otra persona.
     *
     * @param versionEsperada la que se leyó; si otra persona guardó antes, 409 {@code version_obsoleta} y no
     *                        cambia nada
     * @param condiciones     {@code null} = quien guarda no las conoce y se quedan como estaban
     */
    @Transactional
    public Campana editar(UUID campanaId, String nombre, UUID diaEventoId, String saludoWa,
                          List<DiasDeCampana.DiaPedido> dias, long versionEsperada, CondicionesCampana condiciones) {
        Campana campana = campana(campanaId);
        if (campana.getVersion() != versionEsperada) {
            throw new ConflictoException("version_obsoleta",
                    "Otra persona cambió esta campaña. Recarga para ver sus cambios.");
        }
        CondicionesCampana nuevas = condiciones == null ? null : condiciones.normalizada();
        if (nuevas != null && !nuevas.errores().isEmpty()) {
            throw new CamposInvalidosException(nuevas.errores());
        }
        var modalidad = nuevas != null && nuevas.modalidad() != null ? nuevas.modalidad() : campana.getModalidad();
        exigirEnlaces(dias, modalidad);
        editarDias(campanaId, nombre, diaEventoId, saludoWa, dias);
        if (nuevas != null) {
            campana.fijarCondiciones(nuevas, reloj.instant());
        }
        return campana;
    }

    /** En cascada: sus variantes también. Idempotente: archivar dos veces no deja dos filas de auditoría. */
    @Transactional
    public Campana archivar(UUID campanaId) {
        Campana campana = campana(campanaId);
        if (campana.archivada()) {
            return campana;
        }
        Instant ahora = reloj.instant();
        campana.archivar(ahora);
        int archivadas = 0;
        for (Variante v : variantes.findByCampanaIdOrderByCreadoEnAsc(campanaId)) {
            if (!v.archivada()) {
                v.archivar(ahora);
                archivadas++;
            }
        }
        auditoria.registrar(ACTOR, Acciones.CAMPANA_ARCHIVADA, "CAMPANA", campanaId, null,
                "{\"variantes\":" + archivadas + "}");
        return campana;
    }

    @Transactional(readOnly = true)
    public Campana campana(UUID campanaId) {
        return campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
    }

    /** 422: un día de otro evento haría que el HTML final inscribiera en un evento que no promociona. */
    private void exigirDiaDelEvento(UUID eventoId, UUID diaEventoId) {
        if (diaEventoId != null && eventos.datos(eventoId).dia(diaEventoId).isEmpty()) {
            throw new DatoInvalidoException("El día " + diaEventoId + " no es de este evento");
        }
    }

    /**
     * 422 por campo: el enlace de la sesión de cada día (https, hasta 500, sin espacios) y solo en campañas virtuales o
     * mixtas. {@code modalidad == null}: no se conoce todavía (campaña recién creada); solo se revisa el formato.
     */
    static void exigirEnlaces(List<DiasDeCampana.DiaPedido> dias, CondicionesCampana.Modalidad modalidad) {
        if (dias == null) {
            return;
        }
        java.util.Map<String, String> errores = new java.util.LinkedHashMap<>();
        for (int i = 0; i < dias.size(); i++) {
            if (dias.get(i) != null) {
                EnlaceDeSesion.validar(dias.get(i).enlaceVirtual(), modalidad, "dias." + i + ".enlaceVirtual", errores);
            }
        }
        if (!errores.isEmpty()) {
            throw new CamposInvalidosException(errores);
        }
    }

    /** 400 antes de tocar nada: cada día nuevo trae fecha y horario válidos. */
    private static void exigirDiasNuevos(List<DiasDeCampana.DiaPedido> dias) {
        for (DiasDeCampana.DiaPedido d : dias) {
            if (d == null || d.fecha() == null || d.inicio() == null || d.fin() == null) {
                throw new IllegalArgumentException("Cada día necesita fecha, hora de inicio y hora de fin");
            }
            if (!d.fin().isAfter(d.inicio())) {
                throw new IllegalArgumentException("La hora de fin tiene que ser posterior a la de inicio");
            }
            if (d.id() != null) {
                throw new IllegalArgumentException("Una campaña nueva no tiene días todavía: quita el id de " + d.id());
            }
        }
    }

    static String nombre(String nombre, int maximo) {
        String limpio = nombre == null ? "" : nombre.strip().replaceAll("\\s+", " ");
        if (limpio.isEmpty() || limpio.length() > maximo) {
            throw new IllegalArgumentException("El nombre tiene que tener entre 1 y " + maximo + " caracteres");
        }
        return limpio;
    }

    static String saludo(String saludo) {
        if (saludo == null || saludo.isBlank()) {
            return null;
        }
        String limpio = saludo.strip();
        if (limpio.length() > SALUDO_MAX) {
            throw new IllegalArgumentException("El saludo de WhatsApp admite hasta " + SALUDO_MAX + " caracteres");
        }
        return limpio;
    }

    static String comillas(UUID id) {
        return id == null ? "null" : "\"" + id + "\"";
    }
}
