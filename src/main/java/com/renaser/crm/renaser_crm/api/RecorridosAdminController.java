package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.conversationclient.RecorridosConversacion;
import com.renaser.crm.renaser_crm.recorridos.PlantillasRecorrido;
import com.renaser.crm.renaser_crm.recorridos.RecorridosCampana;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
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
import tools.jackson.databind.JsonNode;

/**
 * «Conversación del bot» de una campaña en la consola (spec 012, contrato {@code contracts/openapi-crm.yaml},
 * {@code /api/admin/campanas/{id}/recorrido/…}).
 *
 * <p>Como el resto de {@code /api/admin*}: detrás de la clave del panel en Caddy y apagado sin
 * {@code RENASER_GESTION_EVENTOS}. Lo que se publica llega al bot por el feed de siempre en menos de un minuto; el CRM
 * no llama al bot. El {@code GET /recorrido} de la campaña ya es el embudo de las landings, por eso el flujo se lee en
 * {@code /recorrido/flujo}.
 */
@RestController
@RequestMapping("/api/admin")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class RecorridosAdminController {

    /** {@code POST /plantilla}. */
    public record PlantillaPedida(PlantillasRecorrido.Tipo tipo) {
    }

    /** {@code PUT /borrador}: la definición completa y la revisión que se estaba viendo. */
    public record BorradorGuardar(JsonNode definicion, Long borradorRevision) {
    }

    /** {@code POST /publicaciones}: el motivo es opcional. */
    public record PublicacionPedida(String motivo) {
    }

    /** {@code PUT /vigente}: a qué versión volver y por qué (obligatorio). */
    public record VueltaAtras(Integer version, String motivo) {
    }

    private final RecorridosCampana recorridos;
    private final RecorridosConversacion proyeccion;
    private final ContactosService contactos;

    public RecorridosAdminController(RecorridosCampana recorridos, RecorridosConversacion proyeccion, ContactosService contactos) {
        this.recorridos = recorridos;
        this.proyeccion = proyeccion;
        this.contactos = contactos;
    }

    /**
     * La ficha de la persona: sus conversaciones por campaña (paso, estado y si siguen abiertas). Es la proyección
     * que informa el bot, sin autoridad. Va bajo {@code /api/admin} para quedar detrás de la clave del panel.
     */
    @GetMapping("/contactos/{contactoId}/recorridos")
    public List<RecorridosConversacion.Fila> deLaPersona(@PathVariable UUID contactoId) {
        return proyeccion.deLaPersona(contactos.telefonoDe(contactoId));
    }

    @GetMapping("/campanas/{campanaId}/recorrido/flujo")
    public RecorridosCampana.Vista flujo(@PathVariable UUID campanaId) {
        return recorridos.ver(campanaId);
    }

    @PostMapping("/campanas/{campanaId}/recorrido/plantilla")
    @ResponseStatus(HttpStatus.CREATED)
    public RecorridosCampana.Vista plantilla(@PathVariable UUID campanaId, @RequestHeader("Idempotency-Key") UUID clave,
                                             @RequestBody PlantillaPedida cuerpo) {
        if (cuerpo == null || cuerpo.tipo() == null) {
            throw new IllegalArgumentException("Elige si el evento es gratuito o de pago.");
        }
        return recorridos.crearDesdePlantilla(campanaId, cuerpo.tipo(), clave.toString());
    }

    @PutMapping("/campanas/{campanaId}/recorrido/borrador")
    public RecorridosCampana.Vista borrador(@PathVariable UUID campanaId, @RequestHeader("Idempotency-Key") UUID clave,
                                            @RequestBody BorradorGuardar cuerpo) {
        return recorridos.guardarBorrador(campanaId, cuerpo.definicion(), cuerpo.borradorRevision(), clave.toString());
    }

    @GetMapping("/campanas/{campanaId}/recorrido/validacion")
    public RecorridosCampana.Validacion validacion(@PathVariable UUID campanaId) {
        return recorridos.validacion(campanaId);
    }

    @PostMapping("/campanas/{campanaId}/recorrido/publicaciones")
    @ResponseStatus(HttpStatus.CREATED)
    public RecorridosCampana.VersionVista publicar(@PathVariable UUID campanaId, @RequestHeader("Idempotency-Key") UUID clave,
                                                   @RequestBody(required = false) PublicacionPedida cuerpo) {
        return recorridos.publicar(campanaId, cuerpo == null ? null : cuerpo.motivo(), clave.toString());
    }

    @PutMapping("/campanas/{campanaId}/recorrido/vigente")
    public RecorridosCampana.Vista volver(@PathVariable UUID campanaId, @RequestHeader("Idempotency-Key") UUID clave,
                                          @RequestBody VueltaAtras cuerpo) {
        return recorridos.volverAVersion(campanaId, cuerpo.version(), cuerpo.motivo(), clave.toString());
    }

    @DeleteMapping("/campanas/{campanaId}/recorrido/vigente")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void quitar(@PathVariable UUID campanaId, @RequestHeader("Idempotency-Key") UUID clave, @RequestParam String motivo) {
        recorridos.quitarConversacion(campanaId, motivo, clave.toString());
    }

    // ------------------------------------------------------------------ errores con las palabras de la consola

    /** 422: la forma del borrador no vale (no se guardó nada) o falta un motivo; trae una falta por lugar. */
    @ExceptionHandler(RecorridosCampana.Invalida.class)
    public ProblemDetail invalida(RecorridosCampana.Invalida e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
        problema.setProperty("faltas", e.faltas());
        return problema;
    }

    /** 422 {@code no_listo}: el cuerpo es lo que falta, igual que {@code GET /validacion}. */
    @ExceptionHandler(RecorridosCampana.NoListo.class)
    public ResponseEntity<RecorridosCampana.Validacion> noListo(RecorridosCampana.NoListo e) {
        return ResponseEntity.unprocessableEntity().body(e.validacion());
    }

    /** 409 con su {@code code} ({@code ya_existe}, {@code revision_obsoleta}, {@code sin_cambios}…) y la vista como está. */
    @ExceptionHandler(RecorridosCampana.EnConflicto.class)
    public ProblemDetail conflicto(RecorridosCampana.EnConflicto e) {
        ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        problema.setProperty("code", e.codigo());
        if (e.actual() != null) problema.setProperty("actual", e.actual());
        return problema;
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ProblemDetail sinClave(MissingRequestHeaderException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "Falta la cabecera " + e.getHeaderName() + ": la consola la manda sola; recarga la página.");
    }
}
