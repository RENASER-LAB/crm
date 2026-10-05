package com.renaser.crm.renaser_crm.integracion;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Marca las pruebas que necesitan PostgreSQL de verdad.
 *
 * <p>Por qué existe: {@code FOR UPDATE SKIP LOCKED}, {@code UNIQUE NULLS NOT DISTINCT} y el
 * comportamiento de las violaciones de clave son de PostgreSQL. Verificarlos con mocks
 * probaría el mock, no el sistema. Y meter una base embebida distinta sería probar otra base.
 *
 * <p>Si la base no responde, estas pruebas se <b>saltan con motivo visible</b> en vez de fallar:
 * el mensaje dice exactamente qué levantar. Nunca se marcan como verdes sin haber corrido.
 *
 * <pre>docker compose up -d postgres</pre>
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@ExtendWith(PostgresDisponible.Condicion.class)
public @interface PostgresDisponible {

    String URL = BaseAislada.url() != null ? BaseAislada.url() : System.getenv().getOrDefault(
            "DATABASE_URL", "jdbc:postgresql://localhost:5434/renaser?currentSchema=crm");
    String USUARIO = BaseAislada.url() != null ? "conversation_crm" : System.getenv().getOrDefault("DATABASE_USER", "crm_app");
    String CLAVE = BaseAislada.url() != null ? "solo-desarrollo" : System.getenv().getOrDefault("DATABASE_PASSWORD", "crm_app");

    class Condicion implements ExecutionCondition {

        private static Boolean disponible;
        private static String detalle;

        @Override
        public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext contexto) {
            if (disponible == null) {
                comprobar();
            }
            return Boolean.TRUE.equals(disponible)
                    ? ConditionEvaluationResult.enabled("PostgreSQL disponible")
                    : ConditionEvaluationResult.disabled(
                            "PostgreSQL no disponible (" + detalle + "). "
                                    + "Levantalo con: docker compose up -d postgres");
        }

        private static synchronized void comprobar() {
            if (disponible != null) {
                return;
            }
            DriverManager.setLoginTimeout(3);
            try (Connection conexion = DriverManager.getConnection(URL, USUARIO, CLAVE)) {
                disponible = conexion.isValid(3);
                detalle = "conexion valida";
            } catch (SQLException e) {
                disponible = false;
                detalle = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
        }
    }
}
