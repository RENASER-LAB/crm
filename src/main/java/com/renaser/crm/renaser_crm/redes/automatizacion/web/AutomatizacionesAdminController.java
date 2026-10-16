package com.renaser.crm.renaser_crm.redes.automatizacion.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.ConexionCuentas;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.ConsultasRedes;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.GestionPropositos;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.GestionReglas;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.ImportacionConversaciones;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.PuenteWhatsApp;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RecepcionDelPortero;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.SelectorDePublicaciones;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * La API de la consola para las automatizaciones de redes ({@code /api/admin/redes/automatizaciones}, specs/014;
 * {@code contracts/openapi-crm.yaml}). Como el resto de {@code /api/admin*}: detrás de la clave del panel en
 * Caddy y apagada sin {@code RENASER_GESTION_EVENTOS}. Ninguna respuesta lleva una credencial; los errores van
 * en texto llano ({@link ManejadorAutomatizacion}).
 */
@RestController
@RequestMapping("/api/admin/redes/automatizaciones")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class AutomatizacionesAdminController {

    /** Paso 1 del contrato: la red y, solo si se quiere otra clave que la del servidor, el token pegado. */
    public record Descubrir(String red, String credencial) {
        /** Nunca el token. */
        @Override
        public String toString() {
            return "Descubrir[" + red + "]";
        }
    }

    /** {@code RedCuentaNueva} del contrato: la cuenta elegida y el mismo token. */
    public record CuentaNueva(String red, String idExterno, String credencial) {
        /** Nunca la credencial. */
        @Override
        public String toString() {
            return "CuentaNueva[" + red + ":" + idExterno + "]";
        }
    }

    public record Motivo(String motivo) {
    }

    private final ConexionCuentas conexion;
    private final ImportacionConversaciones importacion;
    private final GestionReglas reglas;
    private final GestionPropositos propositos;
    private final ConsultasRedes consultas;
    private final PuenteWhatsApp puente;
    private final SelectorDePublicaciones selector;
    private final RecepcionDelPortero recepcion;
    private final ObjectMapper json;

    public AutomatizacionesAdminController(ConexionCuentas conexion, ImportacionConversaciones importacion,
                                           GestionReglas reglas, GestionPropositos propositos, ConsultasRedes consultas,
                                           PuenteWhatsApp puente, SelectorDePublicaciones selector,
                                           RecepcionDelPortero recepcion,
                                           ObjectMapper json) {
        this.conexion = conexion;
        this.importacion = importacion;
        this.reglas = reglas;
        this.propositos = propositos;
        this.consultas = consultas;
        this.puente = puente;
        this.selector = selector;
        this.recepcion = recepcion;
        this.json = json;
    }

    // ------------------------------------------------------------------ cuentas

    @GetMapping("/cuentas")
    public List<ConexionCuentas.Vista> cuentas() {
        return conexion.cuentas();
    }

    /** Paso 1: las cuentas de esa red que ve el token del servidor, o el pegado. El token no se guarda ni se devuelve. */
    @PostMapping("/cuentas/opciones")
    public ConexionCuentas.Opciones opciones(@RequestBody Descubrir d) {
        return conexion.opciones(d.red(), d.credencial());
    }

    /** Paso 2: conecta la cuenta elegida (guarda el token de su Página y suscribe la app). */
    @PostMapping("/cuentas")
    @ResponseStatus(HttpStatus.CREATED)
    public ConexionCuentas.Vista conectar(@RequestHeader("Idempotency-Key") String clave, @RequestBody CuentaNueva c) {
        return conexion.conectar(clave, c.red(), c.idExterno(), c.credencial());
    }

    @PostMapping("/cuentas/{id}/pausar")
    public ConexionCuentas.Vista pausar(@PathVariable UUID id) {
        return conexion.pausar(id);
    }

    @PostMapping("/cuentas/{id}/reanudar")
    public ConexionCuentas.Vista reanudar(@PathVariable UUID id) {
        return conexion.reanudar(id);
    }

    /** Límites por hora de la cuenta; nunca por encima del techo de Meta. */
    @PutMapping("/cuentas/{id}/limites")
    public ConexionCuentas.Vista limites(@PathVariable UUID id, @RequestBody ConexionCuentas.Limites limites) {
        return conexion.cambiarLimites(id, limites);
    }

    /** «¿Qué hace esta cuenta?» (specs/016): ninguno, evento, solo enlace, persona o guía propia. Auditado. */
    @PutMapping("/cuentas/{id}/proposito")
    public ConexionCuentas.Vista cambiarProposito(@PathVariable UUID id, @RequestBody GestionPropositos.Entrada e) {
        propositos.cambiar(id, e);
        return conexion.cuenta(id);
    }

    @PostMapping("/cuentas/{id}/desconectar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void desconectar(@PathVariable UUID id) {
        conexion.desconectar(id);
    }

    /**
     * «Traer conversaciones recientes»: lee de Meta los mensajes directos recientes y los deja en la Bandeja como historia.
     * Solo lectura: sirve con la cuenta apagada y nunca dispara reglas, bot ni envíos. Siempre 200 con un {@code estado}
     * (OK, ERROR, ESPERA) y un aviso en lenguaje simple.
     */
    @PostMapping("/cuentas/{id}/importar-conversaciones")
    public ImportacionConversaciones.Resultado importarConversaciones(@PathVariable UUID id) {
        return importacion.importar(id);
    }

    @GetMapping("/cuentas/{id}/salud")
    public ConsultasRedes.Salud salud(@PathVariable UUID id) {
        return consultas.salud(id);
    }

    // ------------------------------------------------------------------ reglas

    @GetMapping("/reglas")
    public List<GestionReglas.Vista> reglas(@RequestParam(required = false) UUID cuenta,
                                            @RequestParam(required = false) String publicacion) {
        return reglas.reglas(cuenta, publicacion);
    }

    @PostMapping("/reglas")
    @ResponseStatus(HttpStatus.CREATED)
    public GestionReglas.Vista crearRegla(@RequestHeader("Idempotency-Key") String clave, @RequestBody GestionReglas.Entrada e) {
        return reglas.crear(clave, e);
    }

    @PutMapping("/reglas/{id}")
    public GestionReglas.Vista cambiarRegla(@PathVariable UUID id, @RequestBody GestionReglas.Entrada e) {
        return reglas.cambiar(id, e);
    }

    @DeleteMapping("/reglas/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void borrarRegla(@PathVariable UUID id) {
        reglas.borrar(id);
    }

    @PostMapping("/reglas/{id}/activar")
    public GestionReglas.Vista activar(@PathVariable UUID id) {
        return reglas.activar(id);
    }

    @PostMapping("/reglas/{id}/desactivar")
    public GestionReglas.Vista desactivar(@PathVariable UUID id) {
        return reglas.desactivar(id);
    }

    /** {@code {reglaId|regla, evento}} → {@code {decisiones}} sin enviar nada. */
    @PostMapping("/reglas/simular")
    public JsonNode simular(@RequestBody JsonNode cuerpo) {
        ObjectNode pedido = json.createObjectNode();
        if (cuerpo.path("reglaId").isString()) {
            pedido.set("regla", json.valueToTree(reglas.regla(UUID.fromString(cuerpo.path("reglaId").asString()))));
        } else if (cuerpo.path("regla").isObject()) {
            pedido.set("regla", cuerpo.path("regla"));
        } else {
            throw new RecursoNoEncontradoException("Falta la regla a simular.");
        }
        pedido.set("evento", cuerpo.path("evento"));
        pedido.put("simulacion", true);
        return consultas.simular(pedido);
    }

    // ------------------------------------------------------------------ lecturas

    @GetMapping("/interacciones")
    public List<ConsultasRedes.Interaccion> interacciones(@RequestParam(required = false) UUID cuenta,
                                                          @RequestParam(required = false) String publicacion,
                                                          @RequestParam(required = false) String q,
                                                          @RequestParam(required = false) String resultado,
                                                          @RequestParam(defaultValue = "50") int limit) {
        return consultas.interacciones(cuenta, publicacion, q, resultado, limit);
    }

    @GetMapping("/embudo")
    public ConsultasRedes.Embudo embudo(@RequestParam(required = false) String publicacion,
                                        @RequestParam(required = false) UUID cuenta,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return consultas.embudo(publicacion, cuenta, desde, hasta);
    }

    @GetMapping("/medicion")
    public ConsultasRedes.Medicion medicion(@RequestParam(required = false) String mes) {
        return consultas.medicion(mes);
    }

    @GetMapping("/puente")
    public ObjectNode puente(@RequestParam UUID campana, @RequestParam(required = false) String red) {
        var p = puente.de(campana);
        return json.createObjectNode().put("enlace", p.enlace()).put("qrPng", p.qrPng()).put("entradas", p.entradas());
    }

    @GetMapping("/publicaciones")
    public List<SelectorDePublicaciones.Opcion> publicaciones(@RequestParam UUID cuenta) {
        return selector.de(cuenta);
    }

    /** Deshace la unión de una ficha de red a otra (no se había borrado nada). */
    @PostMapping("/contactos/{contacto}/deshacer-union")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deshacerUnion(@PathVariable UUID contacto) {
        recepcion.deshacerUnion(contacto, "consola");
    }

    @PostMapping("/vinculos/{contacto}/revocar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revocar(@PathVariable UUID contacto, @RequestBody Motivo motivo) {
        recepcion.revocar(contacto, motivo.motivo());
    }
}
