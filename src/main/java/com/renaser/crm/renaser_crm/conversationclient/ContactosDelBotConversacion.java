package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.shared.ports.ContactosDelBot;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** Los contactos del bot por la bandeja ({@code GET /v1/contactos?account_id=…&solo_cuenta=true}), todas las páginas. */
@Component
public class ContactosDelBotConversacion implements ContactosDelBot {

    /** Tope de páginas (1000 filas c/u): corta un cursor que no avanza. */
    private static final int MAX_PAGINAS = 500;

    private final BandejaConversacion bandeja;

    public ContactosDelBotConversacion(BandejaConversacion bandeja) {
        this.bandeja = bandeja;
    }

    @Override
    public List<Contacto> deLaCuenta(UUID cuentaId) {
        List<Contacto> contactos = new ArrayList<>();
        try {
            UUID cuenta = cuentaId != null ? cuentaId : bandeja.cuenta();
            String cursor = null;
            for (int pagina = 0; pagina < MAX_PAGINAS; pagina++) {
                BandejaConversacion.Respuesta r = bandeja.contactos(cursor, cuenta);
                if (!r.ok() || !r.cuerpo().path("items").isArray()) {
                    throw new NoDisponible("el bot no pudo listar los contactos (" + r.status() + ")");
                }
                for (JsonNode c : r.cuerpo().path("items")) {
                    String digitos = c.path("telefono").asString("").replaceAll("[^0-9]", "");
                    if (!digitos.isEmpty()) {
                        contactos.add(new Contacto("+" + digitos, nombre(c)));
                    }
                }
                JsonNode siguiente = r.cuerpo().path("next_cursor");
                if (!siguiente.isString() || siguiente.asString().isBlank()) {
                    return contactos;
                }
                cursor = siguiente.asString();
            }
        } catch (BandejaConversacion.NoDisponible | BandejaConversacion.CredencialRechazada e) {
            throw new NoDisponible("el bot no responde");
        }
        throw new NoDisponible("el bot devolvió demasiadas páginas de contactos");
    }

    private static String nombre(JsonNode c) {
        for (String campo : new String[] {"nombre_chat", "nombre_perfil"}) {
            if (c.path(campo).isString() && !c.path(campo).asString().isBlank()) {
                return c.path(campo).asString().strip();
            }
        }
        return "";
    }
}
