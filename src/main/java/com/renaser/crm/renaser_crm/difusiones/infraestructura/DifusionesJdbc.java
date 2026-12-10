package com.renaser.crm.renaser_crm.difusiones.infraestructura;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * SQL de la difusión con plantilla (V78) y lo que este módulo lee de otros por SQL sin importarlos: las bajas. Sin reglas:
 * solo leer y escribir.
 */
@Repository
public class DifusionesJdbc {

    /** Una persona de la lista tal como se guarda; {@code fechaAceptacion} es nula si no vino. */
    public record PersonaGuardada(String telefono, String nombre, boolean acepto, int fila, String fechaAceptacion) {
    }

    public record ListaResumen(UUID id, String nombre, String archivo, int aceptaron, Instant creadoEn) {
    }

    private final JdbcClient jdbc;

    public DifusionesJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------ quién queda fuera

    /** Baja en el CRM: en cualquier evento ({@code asistente.estado = BAJA}) o la lista global. */
    public Set<String> bajas() {
        Set<String> bajas = new HashSet<>(jdbc.sql("select telefono_normalizado from crm.asistente where estado = 'BAJA'")
                .query(String.class).list());
        bajas.addAll(jdbc.sql("select telefono_normalizado from crm.supresion_global").query(String.class).list());
        return bajas;
    }

    // ------------------------------------------------------------------ listas importadas

    public void crearLista(UUID id, UUID marcaId, String nombre, String archivo, int filas, int aceptaron, String creadoPor,
                           Instant ahora) {
        jdbc.sql("""
                insert into crm.lista_importada (id, marca_id, nombre, archivo, filas, aceptaron, creado_por, creado_en)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """).params(id, marcaId, nombre, archivo, filas, aceptaron, creadoPor, Timestamp.from(ahora)).update();
    }

    public void agregarPersonas(UUID listaId, List<PersonaGuardada> personas) {
        for (PersonaGuardada p : personas) {
            jdbc.sql("""
                    insert into crm.persona_importada (lista_id, telefono_normalizado, nombre, acepto, fila, fecha_aceptacion)
                    values (?, ?, ?, ?, ?, ?)
                    """).params(listaId, p.telefono(), p.nombre(), p.acepto(), p.fila(), p.fechaAceptacion()).update();
        }
    }

    public List<ListaResumen> listas(UUID marcaId) {
        return jdbc.sql("""
                select id, nombre, archivo, aceptaron, creado_en from crm.lista_importada
                where marca_id = :m order by creado_en desc, id
                """).param("m", marcaId)
                .query((rs, n) -> new ListaResumen(rs.getObject("id", UUID.class), rs.getString("nombre"),
                        rs.getString("archivo"), rs.getInt("aceptaron"), rs.getTimestamp("creado_en").toInstant())).list();
    }
}
