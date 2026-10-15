package com.renaser.crm.renaser_crm.recorridos;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Lee las plantillas que la consola sigue (V19) por SQL: {@code whatsapp} no se importa desde aquí. */
@Component
class PlantillasAprobadasDb implements PlantillasAprobadas {
    private final JdbcClient jdbc;

    PlantillasAprobadasDb(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean aprobada(String nombre) {
        return jdbc.sql("select count(*) from crm.plantilla_whatsapp where nombre = ? and estado = 'APROBADA'")
                .param(nombre).query(Long.class).single() > 0;
    }
}
