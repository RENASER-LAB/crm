package com.renaser.crm.renaser_crm.recorridos;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Vacía las tablas de la conversación del bot (V38) al terminar una prueba. {@code PruebaDeIntegracion} borra
 * {@code campana} y no conoce estas tablas, así que cada prueba de recorridos limpia las suyas. En Postgres la
 * versión y la auditoría tienen triggers que impiden DELETE: TRUNCATE no los dispara (es el camino de las pruebas,
 * nunca el de la aplicación).
 */
public final class LimpiaRecorridos {
    private LimpiaRecorridos() { }

    public static void todo(JdbcClient jdbc) {
        jdbc.sql("delete from crm.recorrido_persona").update();
        if (postgres(jdbc)) {
            jdbc.sql("truncate table crm.recorrido_auditoria, crm.recorrido_version, crm.recorrido_flujo").update();
        } else {
            jdbc.sql("delete from crm.recorrido_auditoria").update();
            jdbc.sql("update crm.recorrido_flujo set version_vigente_id = null").update();
            jdbc.sql("delete from crm.recorrido_version").update();
            jdbc.sql("delete from crm.recorrido_flujo").update();
        }
    }

    public static boolean postgres(JdbcClient jdbc) {
        try {
            return jdbc.sql("select current_setting('server_version_num')").query(String.class).optional().isPresent();
        } catch (RuntimeException h2) {
            return false;
        }
    }
}
