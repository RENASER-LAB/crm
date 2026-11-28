package com.renaser.crm.renaser_crm.campanas.web;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.renaser.crm.renaser_crm.campanas.aplicacion.BorradorVista;
import com.renaser.crm.renaser_crm.campanas.aplicacion.BorradoresIA;
import com.renaser.crm.renaser_crm.campanas.aplicacion.ConsultasCampanas;
import com.renaser.crm.renaser_crm.campanas.aplicacion.DiasDeCampana;
import com.renaser.crm.renaser_crm.campanas.aplicacion.EmbudoCampanas;
import com.renaser.crm.renaser_crm.campanas.aplicacion.FraseDeEntrada;
import com.renaser.crm.renaser_crm.campanas.aplicacion.GestionCampanas;
import com.renaser.crm.renaser_crm.campanas.aplicacion.GestionVariantes;
import com.renaser.crm.renaser_crm.campanas.aplicacion.Preparacion;
import com.renaser.crm.renaser_crm.campanas.aplicacion.PublicarCampana;
import com.renaser.crm.renaser_crm.campanas.aplicacion.RecorridoLanding;
import com.renaser.crm.renaser_crm.campanas.dominio.CondicionesCampana;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Campañas de un evento ({@code contracts/campanas-api.yaml}). Detrás de la clave del panel, como
 * toda {@code /api/admin*}, y con el mismo interruptor que la gestión de eventos: si el Caddyfile
 * del servidor no protege {@code /api/admin*}, esto no existe.
 *
 * <p>La ruta del bot de la campaña ({@code /campanas/{id}/ruta}) no está aquí: es del módulo del bot.
 */
@RestController
@RequestMapping("/api/admin")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class CampanasAdminController {

    /**
     * {@code CampanaGuardar} del contrato. Con {@code dias} la campaña trae sus fechas y su sede (V18)
     * y {@code diaEventoId} se ignora: pasa a ser el primero. Sin {@code dias}, como antes.
     */
    public record CampanaGuardar(String nombre, UUID diaEventoId, String saludoWa, List<DiaCampanaGuardar> dias) {
    }

    /** {@code id} ausente: día nuevo. Presente (solo al editar): uno que ya es de la campaña. */
    public record DiaCampanaGuardar(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin, String sede,
                                    String direccion, String mapsUrl, String enlaceVirtual) {

        /** Sin enlace de la sesión: la forma de antes de la spec 039. */
        public DiaCampanaGuardar(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin, String sede,
                                 String direccion, String mapsUrl) {
            this(id, fecha, inicio, fin, sede, direccion, mapsUrl, null);
        }
    }

    /**
     * {@code CampanaEditar} del contrato (specs/011): lo de siempre más cuándo, dónde y cuánto y la
     * {@code expectedVersion} que se leyó. Sin {@code modalidad} ni {@code acceso} (una consola de antes), esos
     * datos se quedan como estaban.
     */
    public record CampanaEditar(String nombre, UUID diaEventoId, String saludoWa, List<DiaCampanaGuardar> dias,
                                Long expectedVersion, String ciudad, String comoLlegar, Integer cupos,
                                CondicionesCampana.Modalidad modalidad, CondicionesCampana.Acceso acceso,
                                BigDecimal precio, String moneda, String enlacePago, String quienDirige,
                                @JsonFormat(pattern = "HH:mm") LocalTime horaRegistro,
                                CondicionesCampana.ModoCobro modoCobro, Boolean marcarClienteAlPagar) {

        /** Sin la opción de la spec 040: la forma de antes (no la cambia). */
        public CampanaEditar(String nombre, UUID diaEventoId, String saludoWa, List<DiaCampanaGuardar> dias, Long expectedVersion,
                             String ciudad, String comoLlegar, Integer cupos, CondicionesCampana.Modalidad modalidad,
                             CondicionesCampana.Acceso acceso, BigDecimal precio, String moneda, String enlacePago, String quienDirige,
                             LocalTime horaRegistro, CondicionesCampana.ModoCobro modoCobro) {
            this(nombre, diaEventoId, saludoWa, dias, expectedVersion, ciudad, comoLlegar, cupos, modalidad, acceso, precio, moneda, enlacePago,
                    quienDirige, horaRegistro, modoCobro, null);
        }

        CondicionesCampana condiciones() {
            if (modalidad == null && acceso == null) {
                return null;
            }
            return new CondicionesCampana(ciudad, cupos, modalidad, acceso, precio, moneda, enlacePago, comoLlegar,
                    quienDirige, horaRegistro, modoCobro);
        }
    }

    /**
     * «Otra landing para otro anuncio» (specs/011): nombre opcional («Landing N») y, por defecto, con su borrador
     * de la IA.
     *
     * <p>{@code redCuentaId} (spec 029, fase 2): la cuenta de Meta, de cualquier marca, desde la que se anuncia esta
     * landing («para la cuenta X»); ausente = sin cuenta.
     */
    public record VarianteNueva(String nombre, String saludoWa, Boolean prepararConIA, UUID redCuentaId) {

        public VarianteNueva(String nombre, String saludoWa, Boolean prepararConIA) {
            this(nombre, saludoWa, prepararConIA, null);
        }
    }

    public record Publicar(Boolean publicarAhora) {
    }

    /** La campaña con la opción de la spec 040 «Al confirmarse el pago, marcar como cliente de la marca» al lado de lo de siempre. */
    public record ConClienteAlPagar(@com.fasterxml.jackson.annotation.JsonUnwrapped ConsultasCampanas.CampanaVista campana,
                                    boolean marcarClienteAlPagar) {
    }

    private final GestionCampanas gestion;
    private final GestionVariantes variantes;
    private final ConsultasCampanas consultas;
    private final EmbudoCampanas embudo;
    private final RecorridoLanding recorrido;
    private final Preparacion preparacion;
    private final PublicarCampana publicar;
    private final BorradoresIA borradores;
    private final FraseDeEntrada frases;
    private final DiasDeCampana diasDeCampana;
    private final com.renaser.crm.renaser_crm.shared.ports.MarcaClienteAlPagar clienteAlPagar;

    public CampanasAdminController(com.renaser.crm.renaser_crm.shared.ports.MarcaClienteAlPagar clienteAlPagar, DiasDeCampana diasDeCampana, GestionCampanas gestion, GestionVariantes variantes, ConsultasCampanas consultas,
                                   EmbudoCampanas embudo, RecorridoLanding recorrido, Preparacion preparacion,
                                   PublicarCampana publicar, BorradoresIA borradores, FraseDeEntrada frases) {
        this.clienteAlPagar = clienteAlPagar;
        this.frases = frases;
        this.diasDeCampana = diasDeCampana;
        this.gestion = gestion;
        this.variantes = variantes;
        this.consultas = consultas;
        this.embudo = embudo;
        this.recorrido = recorrido;
        this.preparacion = preparacion;
        this.publicar = publicar;
        this.borradores = borradores;
    }

    @GetMapping("/eventos/{eventoId}/campanas")
    public List<ConsultasCampanas.CampanaVista> delEvento(@PathVariable UUID eventoId) {
        return consultas.delEvento(eventoId);
    }

    @PostMapping("/eventos/{eventoId}/campanas")
    @ResponseStatus(HttpStatus.CREATED)
    public ConsultasCampanas.CampanaVista crear(@PathVariable UUID eventoId, @RequestBody CampanaGuardar peticion) {
        UUID id = gestion.crear(eventoId, peticion.nombre(), peticion.diaEventoId(),
                peticion.saludoWa(), dias(peticion)).getId();
        return consultas.campana(id).conAvisos(frases.avisos(id, null, peticion.saludoWa()));
    }

    @GetMapping("/campanas/{campanaId}")
    public ConClienteAlPagar detalle(@PathVariable UUID campanaId) {
        return new ConClienteAlPagar(consultas.campana(campanaId), clienteAlPagar.activaEn(campanaId));
    }

    /** 409 {@code version_obsoleta} si otra persona guardó antes; 422 {@code campos} si un dato nuevo no vale. */
    @PutMapping("/campanas/{campanaId}")
    public ConClienteAlPagar editar(@PathVariable UUID campanaId, @RequestBody CampanaEditar peticion) {
        if (peticion.expectedVersion() == null) {
            throw new IllegalArgumentException("Falta expectedVersion: recarga la campaña y vuelve a guardar");
        }
        gestion.editar(campanaId, peticion.nombre(), peticion.diaEventoId(), peticion.saludoWa(),
                dias(new CampanaGuardar(peticion.nombre(), peticion.diaEventoId(), peticion.saludoWa(), peticion.dias())),
                peticion.expectedVersion(), peticion.condiciones());
        List<String> avisos = new java.util.ArrayList<>(frases.avisos(campanaId, null, peticion.saludoWa()));
        boolean traeEnlace = peticion.dias() != null && peticion.dias().stream()
                .anyMatch(d -> d != null && d.enlaceVirtual() != null && !d.enlaceVirtual().isBlank());
        List<String> otras = traeEnlace ? diasDeCampana.otrasCampanasDeSusDias(campanaId) : List.of();
        if (!otras.isEmpty()) { // FR-02: el enlace es del día y las otras campañas lo comparten
            avisos.add("Este día también lo usan: " + String.join(", ", otras));
        }
        if (peticion.marcarClienteAlPagar() != null) clienteAlPagar.fijar(campanaId, peticion.marcarClienteAlPagar());
        return new ConClienteAlPagar(consultas.campana(campanaId).conAvisos(avisos), clienteAlPagar.activaEn(campanaId));
    }

    @PostMapping("/campanas/{campanaId}/archivar")
    public ConsultasCampanas.CampanaVista archivar(@PathVariable UUID campanaId) {
        gestion.archivar(campanaId);
        return consultas.campana(campanaId);
    }

    /** Un reintento con la misma {@code Idempotency-Key} devuelve la misma landing. */
    @PostMapping("/campanas/{campanaId}/variantes")
    @ResponseStatus(HttpStatus.CREATED)
    public ConsultasCampanas.VarianteDetalle crearVariante(@PathVariable UUID campanaId,
                                                           @RequestHeader("Idempotency-Key") UUID clave,
                                                           @RequestBody(required = false) VarianteNueva peticion) {
        VarianteNueva p = peticion == null ? new VarianteNueva(null, null, null, null) : peticion;
        boolean conIa = p.prepararConIA() == null || p.prepararConIA();
        UUID id = variantes.crearOtra(campanaId, clave, p.nombre(), p.saludoWa(), conIa, borradores, p.redCuentaId()).getId();
        if (conIa) {
            borradores.lanzarPendientes(campanaId);
        }
        return consultas.variante(id).conAvisos(frases.avisos(campanaId, id, p.saludoWa()));
    }

    /** La «Lista para publicar»: cada pieza con su estado, su motivo en llano y su acción. */
    @GetMapping("/campanas/{campanaId}/preparacion")
    public Preparacion.Vista preparacion(@PathVariable UUID campanaId) {
        return preparacion.de(campanaId);
    }

    /** «Aprobar y publicar» ({@code publicarAhora=true}) o «No publicar todavía» ({@code false}). */
    @PostMapping("/campanas/{campanaId}/publicar")
    public Preparacion.Vista publicar(@PathVariable UUID campanaId, @RequestHeader("Idempotency-Key") UUID clave,
                                      @RequestBody Publicar peticion) {
        if (peticion == null || peticion.publicarAhora() == null) {
            throw new IllegalArgumentException("Falta publicarAhora");
        }
        return publicar.publicar(campanaId, clave, peticion.publicarAhora());
    }

    @PostMapping("/campanas/{campanaId}/borradores/{borradorId}/reintentar")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public BorradorVista reintentar(@PathVariable UUID campanaId, @PathVariable UUID borradorId) {
        return borradores.reintentar(campanaId, borradorId);
    }

    @GetMapping("/campanas/{campanaId}/embudo")
    public EmbudoCampanas.EmbudoCampana embudo(@PathVariable UUID campanaId) {
        return embudo.de(campanaId);
    }

    /** Hasta dónde llega la gente en las landings del generador de la campaña (antes de registrarse). */
    @GetMapping("/campanas/{campanaId}/recorrido")
    public RecorridoLanding.RecorridoCampana recorrido(@PathVariable UUID campanaId) {
        return recorrido.de(campanaId);
    }

    private static List<DiasDeCampana.DiaPedido> dias(CampanaGuardar peticion) {
        return peticion.dias() == null ? null : peticion.dias().stream()
                .map(d -> d == null ? null : new DiasDeCampana.DiaPedido(d.id(), d.fecha(), d.inicio(), d.fin(),
                        d.sede(), d.direccion(), d.mapsUrl(), d.enlaceVirtual()))
                .toList();
    }
}
