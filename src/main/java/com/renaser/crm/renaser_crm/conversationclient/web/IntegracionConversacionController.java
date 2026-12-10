package com.renaser.crm.renaser_crm.conversationclient.web;

import com.renaser.crm.renaser_crm.conversationclient.*;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/integraciones/conversacion/v1")
public class IntegracionConversacionController {
    private final IntegracionCredenciales credenciales;
    private final JsonContrato json;
    private final OperacionesConversacion operaciones;
    private final ConsultasConversacion consultas;
    private final ObservacionesConversacion observaciones;
    private final PublicacionesConversacion publicaciones;
    private final ProyeccionesConversacion proyecciones;
    private final EntradasConversacion entradas;
    private final AtribucionesConversacion atribuciones;
    private final FlujosConversacion flujos;
    private final RecorridosConversacion recorridos;
    private final CobrosConversacion cobros;
    private final InteresRespuestasConversacion interes;
    private final ExperimentosConversacion experimentos;
    public IntegracionConversacionController(IntegracionCredenciales credenciales, JsonContrato json,
            OperacionesConversacion operaciones, ConsultasConversacion consultas, ObservacionesConversacion observaciones,
            PublicacionesConversacion publicaciones, ProyeccionesConversacion proyecciones, EntradasConversacion entradas,
            AtribucionesConversacion atribuciones, FlujosConversacion flujos, RecorridosConversacion recorridos,
            CobrosConversacion cobros, InteresRespuestasConversacion interes, ExperimentosConversacion experimentos) {
        this.credenciales = credenciales; this.json = json; this.operaciones = operaciones; this.consultas = consultas;
        this.observaciones = observaciones; this.publicaciones = publicaciones; this.proyecciones = proyecciones;
        this.entradas = entradas; this.atribuciones = atribuciones; this.flujos = flujos; this.recorridos = recorridos;
        this.cobros = cobros; this.interes = interes; this.experimentos = experimentos;
    }
    /** Entradas QR (PNG en base64) de una operación aplicada; nunca se cachean. */
    @GetMapping("/operaciones/{operation_id}/entradas")
    public org.springframework.http.ResponseEntity<JsonNode> entradas(@RequestHeader(value = "Authorization", required = false) String token,
            @PathVariable UUID operation_id, @RequestParam UUID account_id) {
        var cuerpo = entradas.entradas(credenciales.autenticar(token, "crm:tickets:read"), operation_id, account_id);
        return org.springframework.http.ResponseEntity.ok()
                .cacheControl(org.springframework.http.CacheControl.noStore()).body(cuerpo);
    }
    /** La instrucción de pago de un registro, para el botón de pago (specs/018). Crea la orden si hace falta. */
    @PostMapping("/cobros")
    public JsonNode cobro(@RequestHeader(value = "Authorization", required = false) String token,
            @RequestBody byte[] cuerpo) {
        return cobros.instruccion(credenciales.autenticar(token, "crm:operations"), json.leer(cuerpo));
    }
    /** Cómo paga la persona (specs/022): tarjeta, CIP o Yape. El cuerpo de Yape lleva un código sensible: no se registra. */
    @PostMapping("/cobros/metodo")
    public JsonNode cobroMetodo(@RequestHeader(value = "Authorization", required = false) String token,
            @RequestBody byte[] cuerpo) {
        return cobros.metodo(credenciales.autenticar(token, "crm:operations"), json.leer(cuerpo));
    }
    @PostMapping("/operaciones")
    public JsonNode aplicar(@RequestHeader(value = "Authorization", required = false) String token,
            @RequestHeader("Idempotency-Key") String clave, @RequestBody byte[] cuerpo) {
        var p = credenciales.autenticar(token, "crm:operations");
        return operaciones.aplicar(p, json.leer(cuerpo), clave);
    }
    @GetMapping("/operaciones/{operation_id}")
    public JsonNode operacion(@RequestHeader(value = "Authorization", required = false) String token,
            @PathVariable UUID operation_id, @RequestParam UUID account_id) {
        return operaciones.consultar(credenciales.autenticar(token, "crm:operations:read"), operation_id, account_id);
    }
    @PostMapping("/identidades/resolver")
    public JsonNode identidad(@RequestHeader(value = "Authorization", required = false) String token,
            @RequestHeader("Idempotency-Key") String clave, @RequestBody byte[] cuerpo) {
        return consultas.resolver(credenciales.autenticar(token, "crm:identity"), json.leer(cuerpo), clave);
    }
    @GetMapping("/registros")
    public JsonNode registros(@RequestHeader(value = "Authorization", required = false) String token,
            @RequestParam UUID account_id, @RequestParam UUID vinculo_id, @RequestParam UUID conversation_id,
            @RequestParam(required = false) UUID evento_id, @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String cursor) {
        return consultas.listar(credenciales.autenticar(token, "crm:records:read"), account_id, conversation_id, vinculo_id, evento_id, limit, cursor, false);
    }
    @GetMapping("/asistencias")
    public JsonNode asistencias(@RequestHeader(value = "Authorization", required = false) String token,
            @RequestParam UUID account_id, @RequestParam UUID vinculo_id, @RequestParam UUID conversation_id,
            @RequestParam(required = false) UUID evento_id, @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String cursor) {
        return consultas.listar(credenciales.autenticar(token, "crm:attendance:read"), account_id, conversation_id, vinculo_id, evento_id, limit, cursor, true);
    }
    @PostMapping("/observaciones")
    public JsonNode observacion(@RequestHeader(value = "Authorization", required = false) String token,
            @RequestHeader("Idempotency-Key") String clave, @RequestBody byte[] cuerpo) {
        var p = credenciales.autenticar(token, "crm:capture");
        return observaciones.registrar(p, json.leer(cuerpo), clave);
    }
    @GetMapping("/observaciones/{event_id}")
    public JsonNode observacion(@RequestHeader(value = "Authorization", required = false) String token,
            @PathVariable UUID event_id, @RequestParam UUID account_id) {
        return observaciones.consultar(credenciales.autenticar(token, "crm:capture:read"), event_id, account_id);
    }
    /** Enlace (c:…) de campaña con el que escribió la persona (PAR-06); mismos scopes que las capturas. */
    @PostMapping("/atribuciones")
    public JsonNode atribucion(@RequestHeader(value = "Authorization", required = false) String token,
            @RequestHeader("Idempotency-Key") String clave, @RequestBody byte[] cuerpo) {
        var p = credenciales.autenticar(token, "crm:capture");
        return atribuciones.registrar(p, json.leer(cuerpo), clave);
    }
    @GetMapping("/atribuciones/{event_id}")
    public JsonNode atribucion(@RequestHeader(value = "Authorization", required = false) String token,
            @PathVariable UUID event_id, @RequestParam UUID account_id) {
        return atribuciones.consultar(credenciales.autenticar(token, "crm:capture:read"), event_id, account_id);
    }
    /** La persona contestó «Sí» o «Ahora no» al mensaje de interés de la landing (specs/026); mismos scopes que las capturas. */
    @PostMapping("/interes-respuestas")
    public JsonNode interesRespuesta(@RequestHeader(value = "Authorization", required = false) String token,
            @RequestHeader("Idempotency-Key") String clave, @RequestBody byte[] cuerpo) {
        var p = credenciales.autenticar(token, "crm:capture");
        return interes.registrar(p, json.leer(cuerpo), clave);
    }
    @GetMapping("/interes-respuestas/{event_id}")
    public JsonNode interesRespuesta(@RequestHeader(value = "Authorization", required = false) String token,
            @PathVariable UUID event_id, @RequestParam UUID account_id) {
        return interes.consultar(credenciales.autenticar(token, "crm:capture:read"), event_id, account_id);
    }
    /** A esta persona le salió la variante X de un paso A/B (spec 043): el CRM guarda su etapa de ese momento y mide a las 48 h. */
    @PostMapping("/experimentos/envios")
    public JsonNode experimentoEnvio(@RequestHeader(value = "Authorization", required = false) String token,
            @RequestHeader("Idempotency-Key") String clave, @RequestBody byte[] cuerpo) {
        return experimentos.registrar(credenciales.autenticar(token, "crm:capture"), json.leer(cuerpo));
    }
    /** Respuesta de un WhatsApp Flow (encuesta, días) recibida por el servicio (PAR-04). */
    @PostMapping("/flujos")
    public JsonNode flujo(@RequestHeader(value = "Authorization", required = false) String token,
            @RequestHeader("Idempotency-Key") String clave, @RequestBody byte[] cuerpo) {
        var p = credenciales.autenticar(token, "crm:capture");
        return flujos.registrar(p, json.leer(cuerpo), clave);
    }
    @GetMapping("/flujos/{event_id}")
    public JsonNode flujo(@RequestHeader(value = "Authorization", required = false) String token,
            @PathVariable UUID event_id, @RequestParam UUID account_id) {
        return flujos.consultar(credenciales.autenticar(token, "crm:capture:read"), event_id, account_id);
    }
    /** Cambio de paso o estado de la conversación de una persona en una campaña (spec 012): proyección sin autoridad. */
    @PostMapping("/recorridos")
    public JsonNode recorrido(@RequestHeader(value = "Authorization", required = false) String token,
            @RequestHeader("Idempotency-Key") String clave, @RequestBody byte[] cuerpo) {
        var p = credenciales.autenticar(token, "crm:capture");
        return recorridos.registrar(p, json.leer(cuerpo), clave);
    }
    @GetMapping("/recorridos/{event_id}")
    public JsonNode recorrido(@RequestHeader(value = "Authorization", required = false) String token,
            @PathVariable UUID event_id, @RequestParam UUID account_id) {
        return recorridos.consultar(credenciales.autenticar(token, "crm:capture:read"), event_id, account_id);
    }
    @GetMapping("/publicaciones")
    public JsonNode publicaciones(@RequestHeader(value = "Authorization", required = false) String token,
            @RequestParam UUID account_id, @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String cursor) {
        return publicaciones.listar(credenciales.autenticar(token, "crm:knowledge:read"), account_id, limit, cursor);
    }
    @PostMapping("/proyecciones")
    public JsonNode proyeccion(@RequestHeader(value = "Authorization", required = false) String token,
            @RequestHeader("Idempotency-Key") String clave, @RequestBody byte[] cuerpo) {
        var p = credenciales.autenticar(token, "crm:projection");
        return proyecciones.proyectar(p, json.leer(cuerpo), clave);
    }
}
