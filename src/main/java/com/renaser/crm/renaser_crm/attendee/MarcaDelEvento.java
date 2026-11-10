package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * La marca organizadora de un evento nuevo (spec 029, fase 2). Se lee de la tabla {@code marca} (V58) sin depender del
 * módulo {@code marcas}: aquí solo se comprueba que exista y no esté archivada.
 *
 * <p>Sin marca en la petición, el evento es de Paraíso Renaser: así no se rompen los clientes que todavía no la mandan
 * (la consola siempre la manda).
 */
@Component
public class MarcaDelEvento {

    private final JdbcClient jdbc;

    public MarcaDelEvento(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * @param pedida {@code null} = Paraíso Renaser
     * @throws RechazoConCodigoException 422 {@code marca_desconocida} si no existe; 409 {@code marca_archivada} si está
     *                                   archivada (restáurala o elige otra)
     */
    public UUID resolver(UUID pedida) {
        UUID id = pedida == null ? Evento.MARCA_POR_DEFECTO : pedida;
        var filas = jdbc.sql("select archivada_en is not null from crm.marca where id = :id").param("id", id)
                .query(Boolean.class).list();
        if (filas.isEmpty()) {
            throw new RechazoConCodigoException(422, "marca_desconocida", "Esa marca no existe: elige otra.");
        }
        if (filas.getFirst()) {
            throw new RechazoConCodigoException(409, "marca_archivada",
                    "Esa marca está archivada: restáurala o elige otra para crear el evento.");
        }
        return id;
    }
}
