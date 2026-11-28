package com.renaser.crm.renaser_crm.marcas.aplicacion;

import com.renaser.crm.renaser_crm.shared.ErroresPorCampoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Los interruptores de la marca de la spec 044 (D-10, FR-10): {@code pedir_testimonios} (nace apagado) y los minutos del recordatorio y del aviso al jefe del
 * publicador (por defecto 30 y 60; el aviso siempre va después y ninguno pasa de 120). Se guardan por SQL en columnas aditivas de {@code marca}, como el
 * mensaje del cliente: no cambian el resto de la marca. Cada cambio queda en la auditoría.
 */
@Service
public class AjustesDeTestimonios {

    static final String ACTOR = "consola";

    public record Ajustes(boolean pedirTestimonios, int minutosRecordatorio, int minutosAviso) {
    }

    private final JdbcClient jdbc;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public AjustesDeTestimonios(JdbcClient jdbc, AuditoriaService auditoria, Clock reloj) {
        this.jdbc = jdbc;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    public Ajustes de(UUID marcaId) {
        return jdbc.sql("select pedir_testimonios, publicador_minutos_recordatorio, publicador_minutos_jefe from crm.marca where id = ?").param(marcaId)
                .query((rs, i) -> new Ajustes(rs.getBoolean(1), rs.getInt(2), rs.getInt(3))).optional()
                .orElseThrow(() -> new RecursoNoEncontradoException("Esa marca ya no existe."));
    }

    /** Aplica solo lo que llega (nulo = no tocar). Sin cambios, no hace nada. */
    @Transactional
    public Ajustes fijar(UUID marcaId, Boolean pedir, Integer minutosRecordatorio, Integer minutosAviso) {
        Ajustes actual = de(marcaId);
        boolean nuevoPedir = pedir == null ? actual.pedirTestimonios() : pedir;
        int rec = minutosRecordatorio == null ? actual.minutosRecordatorio() : minutosRecordatorio;
        int aviso = minutosAviso == null ? actual.minutosAviso() : minutosAviso;
        validar(rec, aviso);
        Ajustes nuevo = new Ajustes(nuevoPedir, rec, aviso);
        if (nuevo.equals(actual)) {
            return actual;
        }
        jdbc.sql("""
                update crm.marca set pedir_testimonios = ?, publicador_minutos_recordatorio = ?, publicador_minutos_jefe = ?, actualizada_en = ?
                where id = ?""").params(nuevoPedir, rec, aviso, Timestamp.from(reloj.instant()), marcaId).update();
        if (nuevoPedir != actual.pedirTestimonios()) {
            auditoria.registrar(ACTOR, Acciones.TESTIMONIOS_MARCA_CAMBIADO, "MARCA", marcaId, null, "{\"pedirTestimonios\":" + nuevoPedir + "}");
        }
        if (rec != actual.minutosRecordatorio() || aviso != actual.minutosAviso()) {
            auditoria.registrar(ACTOR, Acciones.PUBLICADOR_CAMBIADO, "MARCA", marcaId, null,
                    "{\"minutosRecordatorio\":" + rec + ",\"minutosAviso\":" + aviso + "}");
        }
        return nuevo;
    }

    static void validar(int recordatorio, int aviso) {
        if (recordatorio < 1 || recordatorio > 120) {
            throw new ErroresPorCampoException(Map.of("minutosRecordatorio", "El recordatorio va de 1 a 120 minutos."));
        }
        if (aviso < 1 || aviso > 120) {
            throw new ErroresPorCampoException(Map.of("minutosAviso", "El aviso al jefe va de 1 a 120 minutos."));
        }
        if (aviso <= recordatorio) {
            throw new ErroresPorCampoException(Map.of("minutosAviso", "El aviso al jefe tiene que ir después del recordatorio."));
        }
    }
}
