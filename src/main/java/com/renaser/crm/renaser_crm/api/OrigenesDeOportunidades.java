package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.OrigenOportunidad;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * El origen de cada oportunidad (teléfono + evento), para la lista y el tablero (R1, spec 037).
 *
 * <p>Lo que ya hay: la atribución de la inscripción ({@code campana_atribucion}, la {@code primera})
 * y, para quien aún no se inscribió, la campaña con la que escribió ({@code interesado.campana_id},
 * V17). Gana la atribución. Con SQL, como el resto de {@link ContactoLector}: {@code api} no importa
 * las entidades de {@code campanas}. Se lee todo de una vez, igual que {@link IndiceContactos}.
 */
@Component
public class OrigenesDeOportunidades {

    private static final Logger log = LoggerFactory.getLogger(OrigenesDeOportunidades.class);

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public OrigenesDeOportunidades(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Clave: {@link #clave(String, UUID)}. */
    public Map<String, OrigenOportunidad> todos() {
        Map<String, OrigenOportunidad> origenes = new HashMap<>();
        jdbc.sql("""
                        select i.telefono_normalizado, i.evento_id, i.campana_id, c.nombre as campana, c.codigo as codigo_campana,
                               i.variante_id, v.nombre as variante, v.codigo as codigo_variante
                        from crm.interesado i
                        join crm.campana c on c.id = i.campana_id
                        left join crm.campana_variante v on v.id = i.variante_id
                        where i.evento_id is not null""")
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                    origenes.put(clave(rs.getString("telefono_normalizado"), rs.getObject("evento_id", UUID.class)),
                            new OrigenOportunidad("INTERESADO", rs.getObject("campana_id", UUID.class),
                                    rs.getString("campana"), rs.getObject("variante_id", UUID.class),
                                    rs.getString("variante"),
                                    rs.getString("codigo_variante") != null ? rs.getString("codigo_variante")
                                            : rs.getString("codigo_campana"),
                                    null));
                });
        // La atribución pisa al interés: es el origen con el que se inscribió.
        jdbc.sql("""
                        select a.telefono_normalizado, a.evento_id, t.campana_id, c.nombre as campana, c.codigo as codigo_campana,
                               t.variante_id, v.nombre as variante, v.codigo as codigo_variante, t.utm
                        from crm.campana_atribucion t
                        join crm.asistente a on a.id = t.asistente_id
                        join crm.campana c on c.id = t.campana_id
                        left join crm.campana_variante v on v.id = t.variante_id
                        where t.primera = true""")
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                    origenes.put(clave(rs.getString("telefono_normalizado"), rs.getObject("evento_id", UUID.class)),
                            new OrigenOportunidad("ATRIBUCION", rs.getObject("campana_id", UUID.class),
                                    rs.getString("campana"), rs.getObject("variante_id", UUID.class),
                                    rs.getString("variante"),
                                    rs.getString("codigo_variante") != null ? rs.getString("codigo_variante")
                                            : rs.getString("codigo_campana"),
                                    anuncio(rs.getString("utm"))));
                });
        return origenes;
    }

    static String clave(String telefono, UUID eventoId) {
        return telefono + "|" + eventoId;
    }

    private String anuncio(String utm) {
        if (utm == null || utm.isBlank()) {
            return null;
        }
        try {
            JsonNode nodo = json.readTree(utm);
            for (String campo : new String[] {"utm_content", "utm_campaign"}) {
                String valor = nodo.path(campo).asString("");
                if (!valor.isBlank()) {
                    return valor;
                }
            }
        } catch (RuntimeException e) {
            log.debug("oportunidades.origen.utm_ilegible");
        }
        return null;
    }
}
