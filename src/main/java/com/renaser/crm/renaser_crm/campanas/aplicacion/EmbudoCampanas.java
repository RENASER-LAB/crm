package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * El embudo de una campaña y de cada variante (FR-020): registros → pidió la entrada → confirmados →
 * asistieron. Como el CRM no sirve la landing, no hay visitas: empieza en «registros».
 *
 * <p>Se cuenta con SQL sobre las tablas de siempre y no con las entidades de {@code attendee},
 * {@code ticketing} o {@code agentclient}: {@code EstructuraModulithTest} prohíbe esas dependencias
 * y el embudo solo necesita contar. El precio es quedar atado a los nombres de columna, así que
 * están todos aquí:
 * <ul>
 *   <li><b>registros</b>: asistentes distintos con atribución a la campaña (o a la variante);</li>
 *   <li><b>pidió la entrada</b>: de esos, los que tienen en la auditoría la transición
 *       {@code PIDIO_ENTRADA} (escribieron al bot pidiendo su QR, {@code EventosDeP1Listener});</li>
 *   <li><b>confirmados</b>: los que están en {@code CONFIRMADO} o más allá ({@code ASISTIO},
 *       {@code RESPONDIO});</li>
 *   <li><b>asistieron</b>: los que tienen un escaneo en la puerta (QR o manual);</li>
 *   <li><b>bot</b>: entradas por el enlace {@code (c:…)} ({@code bot_recorrido.paso =
 *       CAMPANA_ENTRADA}) e inscritos por chat (atribuciones con {@code canal = WHATSAPP}).</li>
 * </ul>
 * Una persona atribuida a dos variantes cuenta en las dos, y una vez en el total de la campaña.
 */
@Service
public class EmbudoCampanas {

    public record Embudo(long registros, long pidioEntrada, long confirmados, long asistieron) {
    }

    public record EmbudoVariante(UUID varianteId, String nombre, long registros, long pidioEntrada, long confirmados,
                                 long asistieron) {
    }

    public record Bot(long entradas, long inscritosPorChat) {
    }

    public record EmbudoCampana(Embudo total, List<EmbudoVariante> porVariante, Bot bot) {
    }

    private static final String ATRIBUIDOS =
            "select distinct asistente_id from crm.campana_atribucion where campana_id = :c";
    private static final String DE_VARIANTE = " and variante_id = :v";

    private final CampanaRepository campanas;
    private final VarianteRepository variantes;
    private final JdbcClient jdbc;

    public EmbudoCampanas(CampanaRepository campanas, VarianteRepository variantes, JdbcClient jdbc) {
        this.campanas = campanas;
        this.variantes = variantes;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public EmbudoCampana de(UUID campanaId) {
        if (!campanas.existsById(campanaId)) {
            throw new RecursoNoEncontradoException("No existe la campaña " + campanaId);
        }
        List<EmbudoVariante> porVariante = variantes.findByCampanaIdOrderByCreadoEnAsc(campanaId).stream()
                .map(v -> {
                    Embudo e = embudo(campanaId, v.getId());
                    return new EmbudoVariante(v.getId(), v.getNombre(), e.registros(), e.pidioEntrada(),
                            e.confirmados(), e.asistieron());
                })
                .toList();
        long entradas = contar("select count(*) from crm.bot_recorrido where campana_id = :c and paso = 'CAMPANA_ENTRADA'",
                campanaId, null);
        long porChat = contar("select count(distinct asistente_id) from crm.campana_atribucion "
                + "where campana_id = :c and canal = 'WHATSAPP'", campanaId, null);
        return new EmbudoCampana(embudo(campanaId, null), porVariante, new Bot(entradas, porChat));
    }

    private Embudo embudo(UUID campanaId, UUID varianteId) {
        String atribuidos = ATRIBUIDOS + (varianteId == null ? "" : DE_VARIANTE);
        return new Embudo(
                contar("select count(*) from (" + atribuidos + ") t", campanaId, varianteId),
                contar("select count(*) from (" + atribuidos + ") t where exists (select 1 from crm.auditoria au "
                        + "where au.entidad_id = t.asistente_id and au.accion = 'TRANSICION' "
                        + "and au.motivo = 'PIDIO_ENTRADA')", campanaId, varianteId),
                contar("select count(*) from (" + atribuidos + ") t join crm.asistente s on s.id = t.asistente_id "
                        + "where s.estado in ('CONFIRMADO', 'ASISTIO', 'RESPONDIO')", campanaId, varianteId),
                contar("select count(*) from (" + atribuidos + ") t where exists (select 1 from crm.escaneo e "
                        + "where e.asistente_id = t.asistente_id)", campanaId, varianteId));
    }

    private long contar(String sql, UUID campanaId, UUID varianteId) {
        JdbcClient.StatementSpec consulta = jdbc.sql(sql).param("c", campanaId);
        if (varianteId != null) {
            consulta = consulta.param("v", varianteId);
        }
        return consulta.query(Long.class).single();
    }
}
