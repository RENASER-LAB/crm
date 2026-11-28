package com.renaser.crm.renaser_crm.pagos.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.pagos.aplicacion.CapturasPorValidar;
import com.renaser.crm.renaser_crm.pagos.aplicacion.RechazarCapturaDePago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ValidarCapturaDePago;
import com.renaser.crm.renaser_crm.shared.NombreDeOperador;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.ports.CapturasDelBot;

/**
 * «Pagos por validar» para la consola (spec 042, R22, FR-26 a FR-29). Bajo {@code /api/admin}, detrás de la clave del panel: cualquier usuario
 * de la consola puede validar (aclaración A-08), con su nombre en la auditoría. El token del bot no llega aquí: no hay ruta del bot que valide.
 */
@RestController
@RequestMapping("/api/admin/pagos")
public class PagosPorValidarController {

    private static final String OPERADOR_POR_DEFECTO = "equipo";

    private final CapturasPorValidar lista;
    private final ValidarCapturaDePago validar;
    private final RechazarCapturaDePago rechazar;
    private final CapturasDelBot capturas;

    public PagosPorValidarController(CapturasPorValidar lista, ValidarCapturaDePago validar, RechazarCapturaDePago rechazar,
                                     CapturasDelBot capturas) {
        this.lista = lista;
        this.validar = validar;
        this.rechazar = rechazar;
        this.capturas = capturas;
    }

    /** @param persona primer nombre; @param recibidaEn cuándo llegó la captura; @param ordenId y @param ordenCodigo, la orden pendiente */
    public record CapturaJson(UUID id, UUID marcaId, UUID asistenteId, String persona, String evento, UUID campanaId, UUID ordenId,
                              String ordenCodigo, BigDecimal monto, String moneda, Instant recibidaEn, boolean conImagen) {
        static CapturaJson de(CapturasPorValidar.Item i) {
            return new CapturaJson(i.id(), i.marcaId(), i.asistenteId(), i.nombre(), i.eventoNombre(), i.campanaId(), i.ordenId(),
                    i.ordenCodigo(), i.monto(), i.moneda(), i.creadaEn(), i.conImagen());
        }
    }

    public record Lista(List<CapturaJson> items) {
    }

    public record Resultado(ValidarCapturaDePago.Resultado resultado, String ordenCodigo) {
        /**
         * Lo que la consola entiende: validar solo es éxito si la persona quedó pagada; lo demás son errores con su código
         * ({@code sin_cupo}, {@code pasarela_sin_pago}, {@code captura_resuelta}). El pago ya se aplicó y la captura ya se cerró en el bot.
         */
        static Resultado de(ValidarCapturaDePago.Validacion v) {
            return switch (v.resultado()) {
                case DEVUELTA_SIN_CUPO -> throw new RechazoConCodigoException(409, "sin_cupo",
                        "Ya no hay cupo: el pago se devuelve y la persona queda en la lista de espera.");
                case ORDEN_ANULADA -> throw new RechazoConCodigoException(409, "pasarela_sin_pago",
                        "La pasarela no confirmó el pago: la orden se anuló y el cupo quedó libre.");
                case YA_RESUELTA -> throw new RechazoConCodigoException(409, "captura_resuelta", "Otra persona ya resolvió esta captura.");
                default -> new Resultado(v.resultado(), v.ordenCodigo());
            };
        }
    }

    public record Rechazo(String motivo) {
    }

    @GetMapping("/por-validar")
    public Lista porValidar(@RequestParam(required = false) UUID marcaId) {
        return new Lista(lista.listar(marcaId).stream().map(CapturaJson::de).toList());
    }

    @GetMapping("/capturas/{capturaId}/archivo")
    public ResponseEntity<byte[]> archivo(@PathVariable UUID capturaId) {
        return capturas.archivo(capturaId)
                .map(a -> ResponseEntity.ok().contentType(MediaType.parseMediaType(a.tipo()))
                        .cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff").body(a.bytes()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/capturas/{capturaId}/validar")
    public Resultado validar(@PathVariable UUID capturaId, @RequestHeader("Idempotency-Key") String clave,
                             @RequestHeader(value = "X-Operador", required = false) String operador) {
        return Resultado.de(validar.validar(capturaId, NombreDeOperador.limpio(operador, OPERADOR_POR_DEFECTO), clave));
    }

    @PostMapping("/capturas/{capturaId}/rechazar")
    public Resultado rechazar(@PathVariable UUID capturaId, @RequestHeader("Idempotency-Key") String clave,
                              @RequestHeader(value = "X-Operador", required = false) String operador, @RequestBody Rechazo pedido) {
        return Resultado.de(rechazar.rechazar(capturaId, pedido.motivo(), NombreDeOperador.limpio(operador, OPERADOR_POR_DEFECTO), clave));
    }
}
