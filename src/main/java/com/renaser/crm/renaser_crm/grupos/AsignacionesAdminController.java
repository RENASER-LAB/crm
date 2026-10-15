package com.renaser.crm.renaser_crm.grupos;

import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

/**
 * El grupo por defecto de un evento y el propio de una campaña ({@code .../grupo-whatsapp}, specs/013).
 *
 * <p>Las columnas {@code grupo_whatsapp_id} se leen y escriben por SQL: no cambian los DTO de la campaña ni del
 * evento. El <b>grupo efectivo</b> de una campaña es el suyo si está activo; si no, el del evento si está activo;
 * si no, ninguno. Un grupo apagado nunca llega al bot.
 */
@RestController
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class AsignacionesAdminController {

    public record Asignacion(UUID grupoWhatsappId) {
    }

    /** {@code origen}: CAMPANA o EVENTO. */
    public record Efectivo(UUID grupoId, String nombre, String origen) {
    }

    public record AsignacionGrupo(UUID propioId, Efectivo efectivo) {
    }

    private final JdbcClient jdbc;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;

    public AsignacionesAdminController(JdbcClient jdbc, AuditoriaService auditoria, ObjectMapper json) {
        this.jdbc = jdbc;
        this.auditoria = auditoria;
        this.json = json;
    }

    @GetMapping("/api/admin/campanas/{id}/grupo-whatsapp")
    public AsignacionGrupo deCampana(@PathVariable UUID id) {
        return campana(id);
    }

    @PutMapping("/api/admin/campanas/{id}/grupo-whatsapp")
    @Transactional
    public AsignacionGrupo asignarCampana(@PathVariable UUID id, @RequestBody Asignacion cuerpo) {
        campana(id);
        UUID grupo = comprobar(cuerpo == null ? null : cuerpo.grupoWhatsappId());
        jdbc.sql("update crm.campana set grupo_whatsapp_id = ? where id = ?").params(grupo, id).update();
        auditar("CAMPANA", id, grupo);
        return campana(id);
    }

    @GetMapping("/api/admin/eventos/{id}/grupo-whatsapp")
    public AsignacionGrupo deEvento(@PathVariable UUID id) {
        return evento(id);
    }

    @PutMapping("/api/admin/eventos/{id}/grupo-whatsapp")
    @Transactional
    public AsignacionGrupo asignarEvento(@PathVariable UUID id, @RequestBody Asignacion cuerpo) {
        evento(id);
        UUID grupo = comprobar(cuerpo == null ? null : cuerpo.grupoWhatsappId());
        jdbc.sql("update crm.evento set grupo_whatsapp_id = ? where id = ?").params(grupo, id).update();
        auditar("EVENTO", id, grupo);
        return evento(id);
    }

    // ------------------------------------------------------------------ lectura

    private AsignacionGrupo campana(UUID id) {
        var fila = jdbc.sql("select grupo_whatsapp_id, evento_id from crm.campana where id = ?").param(id)
                .query((rs, i) -> new UUID[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)}).optional()
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + id));
        Efectivo propio = activo(fila[0], "CAMPANA");
        if (propio != null) return new AsignacionGrupo(fila[0], propio);
        UUID delEvento = jdbc.sql("select grupo_whatsapp_id from crm.evento where id = ?").param(fila[1])
                .query(UUID.class).optional().orElse(null);
        return new AsignacionGrupo(fila[0], activo(delEvento, "EVENTO"));
    }

    private AsignacionGrupo evento(UUID id) {
        // Un arreglo para distinguir «sin grupo» (null dentro) de «no existe el evento» (sin fila).
        UUID propio = jdbc.sql("select grupo_whatsapp_id from crm.evento where id = ?").param(id)
                .query((rs, i) -> new UUID[] {rs.getObject(1, UUID.class)}).optional()
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el evento " + id))[0];
        return new AsignacionGrupo(propio, activo(propio, "EVENTO"));
    }

    private Efectivo activo(UUID grupo, String origen) {
        if (grupo == null) return null;
        return jdbc.sql("select nombre from crm.grupo_whatsapp where id = ? and activo = true").param(grupo)
                .query(String.class).optional().map(n -> new Efectivo(grupo, n, origen)).orElse(null);
    }

    /** Solo se asigna un grupo que existe y está encendido; {@code null} lo quita. */
    private UUID comprobar(UUID grupo) {
        if (grupo == null) return null;
        boolean activo = jdbc.sql("select count(*) from crm.grupo_whatsapp where id = ? and activo = true").param(grupo)
                .query(Long.class).single() > 0;
        if (!activo) {
            throw new GestionGrupos.GrupoInvalido(Map.of("grupoWhatsappId", "Elige un grupo que esté encendido."));
        }
        return grupo;
    }

    private void auditar(String entidad, UUID id, UUID grupo) {
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("grupoWhatsappId", grupo == null ? null : grupo.toString());
        auditoria.registrar(GestionGrupos.ACTOR, Acciones.GRUPO_ASIGNADO, entidad, id, null, json.writeValueAsString(detalle));
    }
}
