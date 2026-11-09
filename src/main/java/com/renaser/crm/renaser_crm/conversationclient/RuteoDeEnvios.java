package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;
import com.renaser.crm.renaser_crm.whatsapp.RutaDeSalida;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Fase de migración por número y entrega al servicio de conversación (T045). Solo existe con
 * {@code renaser.conversacion.envios.habilitado=true}; aun así, todo número no listado en
 * {@code renaser.conversacion.envios.numeros} queda en LEGADO.
 *
 * <pre>
 * renaser.conversacion.envios.numeros=[{"phone_number_id":"111","account_id":"&lt;uuidv7&gt;","fase":"SOMBRA"}]
 * </pre>
 *
 * <p>El número que sale por defecto es el configurado para Meta ({@code renaser.meta.phone-number-id}): el principal.
 * Desde la spec 025 cada petición puede traer su cuenta ({@link PeticionEnvio#cuenta()}) y la fase se elige por ella:
 * una cuenta de la lista sale con su fase; una cuenta que no está en la lista es un número que solo existe en el bot
 * (se conecta desde la consola) y sale como {@code NUEVO} (R12), porque así hay un único despachador por número;
 * sin cuenta, el principal de siempre.
 */
@Component
@ConditionalOnProperty(name = "renaser.conversacion.envios.habilitado", havingValue = "true")
public class RuteoDeEnvios implements RutaDeSalida {
    private static final Logger log = LoggerFactory.getLogger(RuteoDeEnvios.class);

    private record Numero(UUID cuenta, Fase fase) { }

    private final SolicitudesEnvio traductor;
    private final ConversationClient cliente;
    /** El principal: el de {@code renaser.meta.phone-number-id}, o LEGADO si no está en la lista. */
    private final Numero numero;
    /** Los números de la lista, por su cuenta del bot. */
    private final Map<UUID, Numero> porCuenta = new HashMap<>();

    public RuteoDeEnvios(SolicitudesEnvio traductor, JsonContrato c, ObjectMapper json, Clock reloj,
            @Value("${renaser.meta.phone-number-id:}") String phoneNumberId,
            @Value("${renaser.conversacion.envios.numeros:[]}") String numeros,
            @Value("${renaser.conversacion.envios.base-url:}") String baseUrl,
            @Value("${renaser.conversacion.envios.token:}") String token,
            @Value("${renaser.conversacion.envios.timeout-ms:2000}") long timeoutMs,
            @Value("${renaser.conversacion.envios.permitir-http-local:false}") boolean permitirHttpLocal) {
        this.traductor = traductor;
        Map<String, Numero> porNumero = new HashMap<>();
        try {
            JsonNode lista = c.json.readTree(numeros);
            if (!lista.isArray()) throw new IllegalArgumentException();
            for (JsonNode n : lista) {
                c.campos(n, Set.of("phone_number_id", "account_id", "fase"), Set.of());
                Numero listado = new Numero(c.id(n, "account_id", true), Fase.valueOf(c.texto(n, "fase", 16)));
                porNumero.put(c.texto(n, "phone_number_id", 64), listado);
                porCuenta.put(listado.cuenta(), listado);
            }
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("renaser.conversacion.envios.numeros inválido: phone_number_id, account_id (UUIDv7) y fase");
        }
        this.numero = porNumero.getOrDefault(phoneNumberId == null ? "" : phoneNumberId, new Numero(null, Fase.LEGADO));
        // El principal fuera de LEGADO/RETORNO exige la conexión con el bot: si está mal configurada, el CRM no arranca.
        boolean exigeCliente = numero.fase() != Fase.LEGADO && numero.fase() != Fase.RETORNO;
        ConversationClient conexion = null;
        if (exigeCliente) {
            conexion = new ConversationClient(baseUrl, token, Duration.ofMillis(timeoutMs), permitirHttpLocal, json, reloj);
        } else if (baseUrl != null && !baseUrl.isBlank() && token != null && !token.isBlank()) {
            // Los números nuevos (spec 025) salen siempre por el bot, aunque el principal siga en LEGADO. Si esa conexión
            // está mal escrita no se impide el arranque (el principal no la usa): sus envíos quedan pendientes.
            try {
                conexion = new ConversationClient(baseUrl, token, Duration.ofMillis(timeoutMs), permitirHttpLocal, json, reloj);
            } catch (RuntimeException e) {
                log.warn("conversacion.envios sin conexion para numeros nuevos: {}", e.getMessage());
            }
        }
        this.cliente = conexion;
        log.info("conversacion.envios fase={} numero=***{}", numero.fase(),
                phoneNumberId == null || phoneNumberId.length() < 4 ? "" : phoneNumberId.substring(phoneNumberId.length() - 4));
    }

    @Override
    public Fase fase() { return numero.fase(); }

    @Override
    public Fase fase(UUID cuenta) { return de(cuenta).fase(); }

    /** El número de una petición: el principal sin cuenta; el listado; o, si no está listado, uno nuevo (NUEVO). */
    private Numero de(UUID cuenta) {
        if (cuenta == null) return numero;
        Numero listado = porCuenta.get(cuenta);
        return listado != null ? listado : new Numero(cuenta, Fase.NUEVO);
    }

    @Override
    public boolean listo() { return cliente != null && cliente.listo(); }

    @Override
    public Delegado delegar(PeticionEnvio peticion) {
        List<SolicitudesEnvio.Solicitud> solicitudes;
        try {
            solicitudes = traductor.traducir(peticion, de(peticion.cuenta()).cuenta());
        } catch (SolicitudesEnvio.NoTraducible e) {
            return new Delegado(ResultadoEnvio.Estado.FALLIDO, null, "no_traducible:" + e.motivo);
        }
        Delegado principal = null;
        for (SolicitudesEnvio.Solicitud s : solicitudes) {
            Delegado d = entregar(s, false);
            if (principal == null) {
                principal = d;
                // El pin solo sigue a un mensaje que el servicio registró (aceptado o pendiente).
                if (d.estado() != ResultadoEnvio.Estado.ENVIADO
                        && !(d.estado() == ResultadoEnvio.Estado.DIFERIDO && d.motivo().startsWith("delegado_"))) {
                    break;
                }
            } else if (d.estado() != ResultadoEnvio.Estado.ENVIADO) {
                log.warn("conversacion.envio.adjunto clave={} estado={} motivo={}", s.clave(), d.estado(), d.motivo());
            }
        }
        return principal;
    }

    @Override
    public void reflejar(PeticionEnvio peticion) {
        try {
            for (SolicitudesEnvio.Solicitud s : traductor.traducir(peticion, de(peticion.cuenta()).cuenta())) {
                Delegado d = entregar(s, true);
                log.info("conversacion.sombra clave={} estado={} motivo={}", s.clave(), d.estado(), d.motivo());
            }
        } catch (RuntimeException e) {
            // La sombra nunca afecta al envío real.
            log.info("conversacion.sombra_no_reflejada to={} motivo={}", Telefonos.enmascarar(peticion.telefono()),
                    e instanceof SolicitudesEnvio.NoTraducible n ? n.motivo : e.getClass().getSimpleName());
        }
    }

    private Delegado entregar(SolicitudesEnvio.Solicitud s, boolean sombra) {
        if (cliente == null) {
            // Un número nuevo y sin conexión con el bot configurada: nunca sale por otro número, queda pendiente.
            return new Delegado(ResultadoEnvio.Estado.DIFERIDO, null, "conversacion_no_configurada");
        }
        ConversationClient.Respuesta r;
        try {
            r = cliente.enviar(s.cuerpo(), s.requestId(), sombra);
        } catch (IOException e) {
            // Resultado desconocido: repetir la misma solicitud es seguro (misma clave).
            return new Delegado(ResultadoEnvio.Estado.DIFERIDO, null, "conversacion_no_disponible");
        }
        int st = r.status();
        if (st == 429 || st >= 500) return new Delegado(ResultadoEnvio.Estado.DIFERIDO, null, "conversacion_no_disponible");
        if (st == 409) return new Delegado(ResultadoEnvio.Estado.FALLIDO, null, "idempotencia_conflicto");
        if (st == 404) return new Delegado(ResultadoEnvio.Estado.FALLIDO, null, "conversacion_endpoint_ausente");
        if (st != 200 && st != 201 && st != 202) return new Delegado(ResultadoEnvio.Estado.FALLIDO, null, "conversacion_rechazo_" + st);
        JsonNode b = r.cuerpo();
        if (b == null || !b.isObject() || !b.path("execution").isString() || !b.path("envio_id").isString()) {
            return new Delegado(ResultadoEnvio.Estado.FALLIDO, null, "conversacion_protocolo_invalido");
        }
        String envio = b.path("envio_id").asString(), ejecucion = b.path("execution").asString();
        String proveedor = b.hasNonNull("provider_id") ? b.path("provider_id").asString() : null;
        return switch (ejecucion) {
            case "ACEPTADO" -> proveedor != null
                    ? new Delegado(ResultadoEnvio.Estado.ENVIADO, proveedor, null)
                    : new Delegado(ResultadoEnvio.Estado.DIFERIDO, null, "delegado_aceptado_sin_proveedor:" + envio);
            // 202 nunca confirma entrega: queda pendiente y la agenda vuelve a preguntar con la misma clave.
            case "PENDIENTE", "DESPACHANDO", "INCIERTO" ->
                    new Delegado(ResultadoEnvio.Estado.DIFERIDO, null, "delegado_" + ejecucion.toLowerCase() + ":" + envio);
            case "RECHAZADO" -> new Delegado(ResultadoEnvio.Estado.RECHAZADO, null,
                    "conversacion_rechazo:" + (b.hasNonNull("reason") ? b.path("reason").asString() : "sin_motivo"));
            default -> new Delegado(ResultadoEnvio.Estado.FALLIDO, null, "conversacion_protocolo_invalido");
        };
    }
}
