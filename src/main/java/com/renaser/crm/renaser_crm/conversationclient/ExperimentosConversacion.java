package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.ports.RegistroDeExperimentos;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * El bot dice que a una persona le salió la variante X de un paso A/B (spec 043, C-03, FR-12). El CRM guarda la etapa de ese momento y mide el
 * avance a las 48 horas: aquí solo se revisa el sobre, se resuelve la marca y se llama al puerto. Es idempotente por persona y experimento, así
 * que un reintento tras una caída devuelve {@code YA_REGISTRADO} sin duplicar. El teléfono entra por aquí y nunca sale a la consola.
 *
 * <p>La marca es la de la campaña, si el bot la manda, o la de la cuenta (número) de WhatsApp; sin ninguna, 422 {@code marca_desconocida}.
 */
@Service
public class ExperimentosConversacion {

    private final JsonContrato c;
    private final JdbcClient jdbc;
    private final TelefonoNormalizador telefonos;
    private final RegistroDeExperimentos registro;

    public ExperimentosConversacion(JsonContrato c, JdbcClient jdbc, TelefonoNormalizador telefonos, RegistroDeExperimentos registro) {
        this.c = c;
        this.jdbc = jdbc;
        this.telefonos = telefonos;
        this.registro = registro;
    }

    public JsonNode registrar(IntegracionCredenciales.Permiso p, JsonNode n) {
        c.campos(n, Set.of("account_id", "experimento", "telefono", "variante", "enviado_en", "flujo", "paso", "textos"), Set.of("campana_id"));
        UUID cuenta = c.id(n, "account_id", true);
        p.cuenta(cuenta);
        JsonNode v = n.path("variante");
        if (!v.isIntegralNumber() || v.asInt() < 0 || v.asInt() > 1) throw new ErrorIntegracion(422, "variante_invalida");
        JsonNode textos = n.path("textos");
        if (!textos.isArray() || textos.size() != 2 || !textos.get(0).isString() || !textos.get(1).isString()) throw new ErrorIntegracion(422, "textos_invalidos");
        UUID campana = n.has("campana_id") ? c.id(n, "campana_id", false) : null;
        UUID marca = campana != null ? marcaDeCampana(p, campana) : marcaDeCuenta(cuenta);
        String telefono;
        try {
            telefono = telefonos.normalizar(c.texto(n, "telefono", 32));
        } catch (TelefonoInvalidoException invalido) {
            throw new ErrorIntegracion(422, "telefono_invalido");
        }
        var resultado = registro.registrar(new RegistroDeExperimentos.Envio(marca, campana, c.texto(n, "experimento", 200), c.texto(n, "flujo", 64),
                c.texto(n, "paso", 64), variante(textos.get(0).asString()), variante(textos.get(1).asString()), telefono, v.asInt(),
                c.fecha(n, "enviado_en")));
        return c.json.createObjectNode().put("estado", resultado == RegistroDeExperimentos.Resultado.REGISTRADO ? "APLICADO" : "YA_REGISTRADO");
    }

    private static String variante(String texto) {
        if (texto.isBlank() || texto.codePointCount(0, texto.length()) > 4000) throw new ErrorIntegracion(422, "textos_invalidos");
        return texto;
    }

    private UUID marcaDeCampana(IntegracionCredenciales.Permiso p, UUID campana) {
        var fila = jdbc.sql("select e.id, e.marca_id from crm.campana c join crm.evento e on e.id = c.evento_id where c.id = ?").param(campana)
                .query((rs, i) -> new UUID[]{rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)}).optional()
                .orElseThrow(() -> new ErrorIntegracion(404, "campana_no_encontrada"));
        p.evento(fila[0]);
        return fila[1];
    }

    private UUID marcaDeCuenta(UUID cuenta) {
        return jdbc.sql("select marca_id from crm.cuenta_marca where cuenta_id = ?").param(cuenta).query(UUID.class).optional()
                .orElseThrow(() -> new ErrorIntegracion(422, "marca_desconocida"));
    }
}
