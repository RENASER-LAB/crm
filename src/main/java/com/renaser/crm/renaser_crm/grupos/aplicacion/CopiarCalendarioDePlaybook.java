package com.renaser.crm.renaser_crm.grupos.aplicacion;

import com.renaser.crm.renaser_crm.shared.ports.CalendarioDePlaybook;
import java.sql.Array;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Al crear una campaña desde un playbook, trae su calendario de grupos (spec 044, G1, FR-05, C-05): cada plantilla es «N días desde el
 * evento, a tal hora»; se convierte a la fecha real del primer día del evento, en la zona del CRM. Las filas nacen {@code PROGRAMADA} (o
 * {@code SIN_ADMIN}) pero <b>no se programa nada</b>: el publicador de la campaña nace apagado. Editar la copia no cambia el modelo.
 * Repetirlo no duplica: si la campaña ya tiene publicaciones, no se copia otra vez.
 */
@Service
public class CopiarCalendarioDePlaybook implements CalendarioDePlaybook {

    private final JdbcClient jdbc;
    private final ZoneId zona;

    public CopiarCalendarioDePlaybook(JdbcClient jdbc, ZoneId zona) {
        this.jdbc = jdbc;
        this.zona = zona;
    }

    private record Plantilla(UUID grupoId, int dias, LocalTime hora, String tipo, List<String> redacciones) {
    }

    @Override
    @Transactional
    public int copiar(UUID campanaModeloId, UUID campanaId) {
        if (jdbc.sql("select count(*) from crm.publicacion_grupo where campana_id = ?").param(campanaId).query(Long.class).single() > 0) {
            return 0;
        }
        LocalDate fechaDelEvento = jdbc.sql("select min(d.fecha) from crm.dia_evento d join crm.campana c on c.evento_id = d.evento_id where c.id = ?")
                .param(campanaId).query(LocalDate.class).optional().orElse(null);
        UUID grupoDeLaCampana = jdbc.sql("""
                select coalesce(c.grupo_whatsapp_id, e.grupo_whatsapp_id) from crm.campana c join crm.evento e on e.id = c.evento_id
                where c.id = ?""").param(campanaId).query(UUID.class).optional().orElse(null);
        if (fechaDelEvento == null) {
            return 0;
        }
        int copiadas = 0;
        for (Plantilla p : plantillas(campanaModeloId)) {
            UUID grupo = p.grupoId() != null ? p.grupoId() : grupoDeLaCampana;
            if (grupo == null) {
                continue;
            }
            Timestamp cuando = Timestamp.from(fechaDelEvento.plusDays(p.dias()).atTime(p.hora()).atZone(zona).toInstant());
            jdbc.sql("""
                    insert into crm.publicacion_grupo (id, campana_id, grupo_id, programada_para, tipo, redacciones, estado, creada_por, revision)
                    values (?, ?, ?, ?, ?, ?, case when exists (select 1 from crm.grupo_whatsapp_admin a where a.grupo_id = ?
                    and a.puesto = 1 and a.activo = true) then 'PROGRAMADA' else 'SIN_ADMIN' end, 'playbook', 1)""")
                    .params(UUID.randomUUID(), campanaId, grupo, cuando, p.tipo(), p.redacciones().toArray(String[]::new), grupo).update();
            copiadas++;
        }
        return copiadas;
    }

    private List<Plantilla> plantillas(UUID campanaModeloId) {
        return jdbc.sql("""
                select grupo_id, dias_desde_evento, hora, tipo, redacciones from crm.plantilla_publicacion_grupo
                where campana_modelo_id = ? order by dias_desde_evento, hora, id""").param(campanaModeloId)
                .query((rs, i) -> new Plantilla(rs.getObject(1, UUID.class), rs.getInt(2), rs.getTime(3).toLocalTime(), rs.getString(4),
                        lista(rs.getArray(5)))).list();
    }

    private static List<String> lista(Array arreglo) throws java.sql.SQLException {
        Object[] valores = (Object[]) arreglo.getArray();
        return java.util.Arrays.stream(valores).map(Object::toString).toList();
    }
}
