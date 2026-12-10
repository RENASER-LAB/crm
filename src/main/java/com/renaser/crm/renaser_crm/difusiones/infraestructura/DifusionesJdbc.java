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

    /** Una fila de una lista importada con lo que hace falta para citar su permiso. */
    public record PersonaDeLista(UUID listaId, String archivo, String importadoPor, Instant importadoEn, String telefono,
                                 String nombre, boolean acepto, int fila, String fechaAceptacion) {
    }

    /** Un inscrito de un evento con su consentimiento vigente (el más reciente). */
    public record Inscrito(UUID asistenteId, String telefono, String nombre, String textoVersion, String textoAceptado,
                           Instant otorgadoEn) {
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

    /** Cuántas de esas listas son de la marca: sirve para rechazar una lista ajena o que no existe. */
    public int listasDeLaMarca(UUID marcaId, List<UUID> ids) {
        if (ids.isEmpty()) {
            return 0;
        }
        return jdbc.sql("select count(*) from crm.lista_importada where marca_id = :m and id in (:ids)")
                .param("m", marcaId).param("ids", ids).query(Integer.class).single();
    }

    /** Las personas de esas listas, en el orden en que se pidieron las listas y luego por fila. */
    public List<PersonaDeLista> personasDeListas(List<UUID> ids) {
        List<PersonaDeLista> todas = new java.util.ArrayList<>();
        for (UUID id : ids) {
            todas.addAll(jdbc.sql("""
                    select l.id, l.archivo, l.creado_por, l.creado_en, p.telefono_normalizado, p.nombre, p.acepto, p.fila,
                           p.fecha_aceptacion
                    from crm.persona_importada p join crm.lista_importada l on l.id = p.lista_id
                    where l.id = :id order by p.fila
                    """).param("id", id)
                    .query((rs, n) -> new PersonaDeLista(rs.getObject("id", UUID.class), rs.getString("archivo"),
                            rs.getString("creado_por"), rs.getTimestamp("creado_en").toInstant(),
                            rs.getString("telefono_normalizado"), rs.getString("nombre"), rs.getBoolean("acepto"),
                            rs.getInt("fila"), rs.getString("fecha_aceptacion"))).list());
        }
        return todas;
    }

    /**
     * Los asistentes de eventos de la marca con un consentimiento aceptado y sin revocar, del más reciente al más antiguo.
     * Incluye a quien tiene la baja: el público la cuenta aparte.
     */
    public List<Inscrito> inscritosConConsentimiento(UUID marcaId) {
        return jdbc.sql("""
                select a.id, a.telefono_normalizado, a.nombre, c.texto_version, c.texto_aceptado, c.otorgado_en
                from crm.asistente a
                join crm.evento e on e.id = a.evento_id
                join crm.consentimiento c on c.asistente_id = a.id
                where e.marca_id = :m and c.aceptado = true and c.revocado_en is null
                order by c.otorgado_en desc, a.id
                """).param("m", marcaId)
                .query((rs, n) -> new Inscrito(rs.getObject("id", UUID.class), rs.getString("telefono_normalizado"),
                        rs.getString("nombre"), rs.getString("texto_version"), rs.getString("texto_aceptado"),
                        rs.getTimestamp("otorgado_en").toInstant())).list();
    }
}
