package com.renaser.crm.renaser_crm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.integracion.BaseIntegracion;

/**
 * Arranque del contexto completo con los fakes activos: es CP0 del plan de integración.
 *
 * <p>Necesita PostgreSQL porque Flyway aplica {@code V2__p1_canal_y_agenda.sql} y Hibernate
 * valida las entidades contra el esquema real ({@code ddl-auto=validate}). Sin base, se salta
 * con motivo visible en vez de dar un falso verde.
 */
class RenaserCrmApplicationTests extends BaseIntegracion {

    @Test
    @DisplayName("el contexto arranca con perfil de fakes y el esquema de P1 aplicado")
    void contextLoads() {
        // El propio arranque es la aserción: si una entidad no cuadra con la migración,
        // si falta un bean de un puerto o si una propiedad no valida, esto no llega aquí.
    }
}
