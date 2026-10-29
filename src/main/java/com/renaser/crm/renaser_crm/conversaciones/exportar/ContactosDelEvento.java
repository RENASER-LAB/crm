package com.renaser.crm.renaser_crm.conversaciones.exportar;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Qué teléfonos tiene el CRM relacionados con un evento (spec 024, research R5). Solo lectura, con SQL simple que
 * corre igual en H2 (el CI) y en PostgreSQL.
 *
 * <p>La relación es la unión de tres cosas que el CRM ya guarda: la inscripción ({@code asistente}), la atribución
 * de una campaña del evento aplicada a la conversación y el recorrido que el bot abrió para una campaña del evento.
 * «Nombró el evento en el chat» no se guarda, así que no se usa para filtrar.
 */
@Component
public class ContactosDelEvento {

    /** Los teléfonos del evento y, de los que se inscribieron, el nombre con que lo hicieron (en ese evento). */
    public record Relacion(Set<String> telefonos, Map<String, String> nombres) { }

    private final JdbcClient jdbc;

    public ContactosDelEvento(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** El nombre del evento, o vacío si no existe. */
    public Optional<String> nombreDelEvento(UUID eventoId) {
        return jdbc.sql("select nombre from crm.evento where id = :e").param("e", eventoId).query(String.class)
                .optional();
    }

    public Relacion deEvento(UUID eventoId) {
        Set<String> telefonos = new LinkedHashSet<>();
        Map<String, String> nombres = new HashMap<>();
        jdbc.sql("select telefono_normalizado, nombre from crm.asistente where evento_id = :e order by creado_en")
                .param("e", eventoId)
                .query((rs, n) -> new String[] {rs.getString(1), rs.getString(2)}).list().forEach(f -> {
                    String tel = normalizar(f[0]);
                    if (tel == null) return;
                    telefonos.add(tel);
                    if (f[1] != null && !f[1].isBlank()) nombres.put(tel, f[1].strip());
                });
        agregar(telefonos, """
                select distinct telefono_normalizado from crm.conversacion_atribucion
                where evento_id = :e and estado = 'APLICADO'""", eventoId);
        agregar(telefonos, """
                select distinct r.telefono_normalizado from crm.recorrido_persona r
                join crm.campana c on c.id = r.campana_id
                where c.evento_id = :e and r.telefono_normalizado is not null""", eventoId);
        return new Relacion(telefonos, nombres);
    }

    /** Para el export global: el nombre de la inscripción más reciente de cada teléfono, en cualquier evento. */
    public Map<String, String> nombresRecientes() {
        Map<String, String> nombres = new HashMap<>();
        // De la más antigua a la más reciente: la última que se escribe en el mapa es la que queda.
        jdbc.sql("select telefono_normalizado, nombre from crm.asistente order by creado_en")
                .query((rs, n) -> new String[] {rs.getString(1), rs.getString(2)}).list().forEach(f -> {
                    String tel = normalizar(f[0]);
                    if (tel != null && f[1] != null && !f[1].isBlank()) nombres.put(tel, f[1].strip());
                });
        return nombres;
    }

    private void agregar(Set<String> destino, String sql, UUID eventoId) {
        jdbc.sql(sql).param("e", eventoId).query(String.class).list().forEach(t -> {
            String tel = normalizar(t);
            if (tel != null) destino.add(tel);
        });
    }

    /** E.164 canónico: {@code +} y solo dígitos; null si no queda ninguno. */
    static String normalizar(String crudo) {
        if (crudo == null) return null;
        String digitos = crudo.replaceAll("[^0-9]", "");
        return digitos.isEmpty() ? null : "+" + digitos;
    }
}
