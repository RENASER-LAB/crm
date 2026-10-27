package com.renaser.crm.renaser_crm.pagos.web;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.RecibirAvisoPago;

/**
 * {@code POST /webhooks/pagos/{proveedor}/{cuentaId}}: los avisos de cualquier pasarela. Cada cuenta de cobro tiene su
 * propia URL, así cada aviso se verifica con las credenciales de la cuenta que creó el cobro.
 *
 * <ul>
 *   <li>{@code 200} procesado, repetido o sin orden (la pasarela no tiene que reintentar).</li>
 *   <li>{@code 401} firma inválida: no se guarda nada.</li>
 *   <li>{@code 404} proveedor o cuenta que este CRM no tiene.</li>
 *   <li>{@code 400} sin cuerpo; {@code 413} más de 64 KB.</li>
 *   <li>{@code 500} si falla al aplicarlo: todo va en una transacción y el reintento lo aplica de cero.</li>
 * </ul>
 */
@RestController
@RequestMapping("/webhooks/pagos")
public class WebhookPagosController {

    static final int MAX_BYTES = 64 * 1024;

    private final RecibirAvisoPago recibir;

    public WebhookPagosController(RecibirAvisoPago recibir) {
        this.recibir = recibir;
    }

    @PostMapping("/{proveedor}/{cuentaId}")
    public ResponseEntity<String> aviso(@PathVariable String proveedor, @PathVariable UUID cuentaId,
                                        @RequestHeader Map<String, String> cabeceras,
                                        @RequestBody(required = false) byte[] cuerpo) {
        if (cuerpo == null || cuerpo.length == 0) {
            return ResponseEntity.badRequest().build();
        }
        if (cuerpo.length > MAX_BYTES) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
        }
        RecibirAvisoPago.Resultado resultado = recibir.recibir(proveedor.toUpperCase(Locale.ROOT), cuentaId,
                new ProveedorPago.AvisoCrudo(enMinusculas(cabeceras), cuerpo));
        return switch (resultado) {
            case FIRMA_INVALIDA -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
            case DESCONOCIDO -> ResponseEntity.notFound().build();
            default -> ResponseEntity.ok(resultado.name());
        };
    }

    /**
     * El aviso de una pasarela que no firma sus avisos (PagoEfectivo por Niubiz): la ruta lleva un token secreto que el
     * adaptador compara con el configurado. Mismas respuestas que el webhook con firma; el token nunca se loguea.
     */
    @PostMapping("/{proveedor}/{cuentaId}/{token}")
    public ResponseEntity<String> avisoConToken(@PathVariable String proveedor, @PathVariable UUID cuentaId,
                                                @PathVariable String token, @RequestHeader Map<String, String> cabeceras,
                                                @RequestBody(required = false) byte[] cuerpo) {
        Map<String, String> con = new HashMap<>(cabeceras);
        con.put("x-token-ruta", token);
        ResponseEntity<String> respuesta = aviso(proveedor, cuentaId, con, cuerpo);
        // Una cuenta o un proveedor que no existen se contestan igual que un token malo (401): el 404 le diría a quien
        // adivina rutas cuáles cuentas existen.
        return respuesta.getStatusCode() == HttpStatus.NOT_FOUND ? ResponseEntity.status(HttpStatus.UNAUTHORIZED).build()
                : respuesta;
    }

    private static Map<String, String> enMinusculas(Map<String, String> cabeceras) {
        Map<String, String> m = new HashMap<>();
        cabeceras.forEach((k, v) -> m.put(k.toLowerCase(Locale.ROOT), v));
        return Collections.unmodifiableMap(m);
    }
}
