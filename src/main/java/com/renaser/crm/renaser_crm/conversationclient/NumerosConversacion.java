package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.CredencialRechazada;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Los números de WhatsApp del bot (spec 025, {@code /v1/numeros*}) vistos desde el CRM. Usa la misma conexión y la
 * misma credencial de la consola que la Bandeja ({@link BandejaConversacion}): sin conexión en {@code dev} responde el
 * falso, con dos números («Renaser», el principal, y «Kelin Merma»); fuera de {@code dev} y apagada, "no disponible".
 *
 * <p>Los números y sus tokens son del bot; aquí no se guarda nada ni se ve ningún token. Lo que sí hace es dar a los
 * eventos la lista para elegir ({@link NumerosWhatsApp}) y a la Bandeja el nombre de cada número (cacheado un momento:
 * una lista de chats no debe preguntarle al bot por cada página).
 */
@Component
public class NumerosConversacion implements NumerosWhatsApp {

    private static final Duration VIGENCIA = Duration.ofSeconds(30);

    private final BandejaConversacion bot;
    private final Clock reloj;
    private final String numeroDelCrm;
    private volatile Cache cache;

    private record Cache(Map<UUID, Numero> numeros, Instant hasta) { }

    /**
     * @param numeroDelCrm el número de WhatsApp configurado en el CRM ({@code renaser.campanas.whatsapp.numero}). La
     *                     migración 028 del bot deja al número principal sin {@code numero_visible} hasta que alguien
     *                     lo complete en la consola; mientras tanto el principal usa este, igual que los enlaces de
     *                     las landings. Sin esto, guardar cualquier evento con el principal daba 422.
     */
    public NumerosConversacion(BandejaConversacion bot, Clock reloj,
                               @Value("${renaser.campanas.whatsapp.numero:}") String numeroDelCrm) {
        this.bot = bot;
        this.reloj = reloj;
        this.numeroDelCrm = numeroDelCrm == null ? "" : numeroDelCrm.replaceAll("\\D", "");
    }

    /** {@code GET /v1/numeros}, tal cual lo contesta el bot. */
    public Respuesta listar() {
        return bot.numeros();
    }

    /** {@code POST /v1/numeros/conectar}. */
    public Respuesta conectar(JsonNode cuerpo, String clave) {
        cache = null;
        return bot.conectarNumero(cuerpo, clave);
    }

    /** {@code PATCH /v1/numeros/{id}} con la revisión que se estaba viendo. */
    public Respuesta cambiar(UUID id, long revision, JsonNode cambio) {
        cache = null;
        return bot.cambiarNumero(id, revision, cambio);
    }

    /** {@code POST /v1/numeros/{id}/comprobar}. */
    public Respuesta comprobar(UUID id) {
        return bot.comprobarNumero(id);
    }

    @Override
    public List<Numero> disponibles() {
        return new ArrayList<>(todos(false).values());
    }

    @Override
    public boolean esPrincipal(UUID cuentaId) {
        Respuesta r;
        try {
            r = bot.numeros();
        } catch (BandejaConversacion.NoDisponible | CredencialRechazada e) {
            throw new NoDisponible("el bot no contestó la lista de números (" + e.getClass().getSimpleName() + ")");
        }
        if (!r.ok() || !r.cuerpo().path("items").isArray()) {
            throw new NoDisponible("el bot no pudo listar los números (" + r.status() + ")");
        }
        for (JsonNode n : r.cuerpo().path("items")) {
            if (n.path("id").isString() && n.path("id").asString().equals(cuentaId.toString())) {
                return n.path("principal").asBoolean(false);
            }
        }
        return false;
    }

    /**
     * Cada número por su cuenta, para etiquetar las conversaciones. Sin respuesta del bot, vacío: la etiqueta es un
     * adorno y la lista de chats no se cae por ella.
     */
    public Map<UUID, Numero> porCuentaSiHay() {
        try {
            return todos(true);
        } catch (NoDisponible e) {
            return Map.of();
        }
    }

    /** @param conCache {@code false} para validar (un evento nunca debe aceptar un número según una lista vieja) */
    private Map<UUID, Numero> todos(boolean conCache) {
        Cache vigente = cache;
        if (conCache && vigente != null && reloj.instant().isBefore(vigente.hasta())) return vigente.numeros();
        Respuesta r;
        try {
            r = bot.numeros();
        } catch (BandejaConversacion.NoDisponible | CredencialRechazada e) {
            throw new NoDisponible("el bot no contestó la lista de números (" + e.getClass().getSimpleName() + ")");
        }
        if (!r.ok() || !r.cuerpo().path("items").isArray()) {
            throw new NoDisponible("el bot no pudo listar los números (" + r.status() + ")");
        }
        Map<UUID, Numero> lista = new LinkedHashMap<>();
        for (JsonNode n : r.cuerpo().path("items")) {
            if (!n.path("id").isString()) continue;
            UUID id = UUID.fromString(n.path("id").asString());
            String visible = texto(n.path("numero_visible"));
            if (visible == null && n.path("principal").asBoolean(false) && !numeroDelCrm.isEmpty()) {
                visible = numeroDelCrm;
            }
            lista.put(id, new Numero(id, texto(n.path("nombre")), visible));
        }
        // Una lista vacía no se recuerda: sin números el bot aún no está listo y el primero que llegue se ve al instante.
        if (!lista.isEmpty()) cache = new Cache(lista, reloj.instant().plus(VIGENCIA));
        return lista;
    }

    private static String texto(JsonNode n) {
        return n.isString() && !n.asString().isBlank() ? n.asString() : null;
    }
}
