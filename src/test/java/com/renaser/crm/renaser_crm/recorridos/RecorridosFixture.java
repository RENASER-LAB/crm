package com.renaser.crm.renaser_crm.recorridos;

import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Siembra por SQL el flujo de una campaña y sus versiones, sin pasar por el servicio (para pruebas de otros frentes). */
public final class RecorridosFixture {
    /** Definición mínima válida: un paso de bienvenida con una opción que termina. */
    public static final String DEFINICION = """
            {"tipo":"GRATUITO","inicio":"bienvenida","pasos":[{"id":"bienvenida","titulo":"Bienvenida","estado":"INTERES",
            "mensaje":{"texto":"¡Hola! Gracias por escribir sobre {{evento}}."},
            "opciones":[{"id":"o1","texto":"Gracias","accion":{"tipo":"TERMINAR"}}],"recordatorio":null}]}""";

    private RecorridosFixture() { }

    public static UUID flujo(JdbcClient jdbc, UUID campana, String tipo) {
        UUID id = Uuid7.nuevo();
        Timestamp t = Timestamp.from(Instant.now());
        jdbc.sql("insert into crm.recorrido_flujo (id, campana_id, tipo, creado_por, creado_en, actualizado_en)"
                + " values (?, ?, ?, 'prueba', ?, ?)").params(id, campana, tipo, t, t).update();
        return id;
    }

    public static UUID version(JdbcClient jdbc, UUID flujo, int numero, String definicion) {
        UUID id = Uuid7.nuevo();
        jdbc.sql("insert into crm.recorrido_version (id, flujo_id, numero, definicion, huella, aprobada_por, aprobada_en)"
                + " values (?, ?, ?, ?, ?, 'prueba', ?)")
                .params(id, flujo, numero, definicion, "b".repeat(63) + numero,
                        Timestamp.from(Instant.now())).update();
        return id;
    }

    public static void vigente(JdbcClient jdbc, UUID flujo, UUID version) {
        jdbc.sql("update crm.recorrido_flujo set version_vigente_id = ? where id = ?").params(version, flujo).update();
    }
}
