package com.renaser.crm.renaser_crm.contactos;

import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lo que el equipo anota de una persona: etiquetas y notas. Tablas de V14, por teléfono.
 *
 * <p><b>Por qué por teléfono y no por asistente.</b> Una misma persona tiene una fila de
 * {@code asistente} por evento y otra de {@code interesado} por evento que le interesó. Lo que el
 * equipo sabe de ella («vino con su esposa», «pregunta por beca») vale para todas, igual que la
 * supresión, que también va por teléfono.
 *
 * <p>Este módulo no sabe si el teléfono existe en otra tabla: eso lo resuelve quien llama
 * ({@code api/Contactos}), que es quien conoce la ficha completa.
 */
@Service
public class EtiquetasYNotas {

    /** Una nota del equipo. */
    public record Nota(UUID id, String texto, String autor, Instant creadoEn) {
    }

    /** Una etiqueta y cuánta gente la lleva: para el autocompletado. */
    public record EtiquetaUso(String etiqueta, long personas) {
    }

    public static final int NOTA_MAXIMO = 2000;
    private static final int AUTOR_MAXIMO = 80;
    static final String AUTOR_POR_DEFECTO = "consola";

    private final JdbcClient jdbc;
    private final Clock reloj;

    public EtiquetasYNotas(JdbcClient jdbc, Clock reloj) {
        this.jdbc = jdbc;
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ etiquetas

    @Transactional(readOnly = true)
    public List<String> etiquetas(String telefono) {
        return jdbc.sql("select etiqueta from crm.contacto_etiqueta where telefono_normalizado = ? order by etiqueta")
                .param(telefono).query(String.class).list();
    }

    /** Todas las etiquetas de todos, por teléfono. Una lectura para pintar listas enteras. */
    @Transactional(readOnly = true)
    public Map<String, List<String>> etiquetasPorTelefono() {
        return jdbc.sql("select telefono_normalizado, etiqueta from crm.contacto_etiqueta order by etiqueta")
                .query((rs, n) -> Map.entry(rs.getString(1), rs.getString(2))).list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, LinkedHashMap::new,
                        Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    /** Las etiquetas en uso, de la más usada a la menos, para sugerirlas al escribir. */
    @Transactional(readOnly = true)
    public List<EtiquetaUso> enUso() {
        return jdbc.sql("""
                        select etiqueta, count(*) from crm.contacto_etiqueta
                        group by etiqueta order by count(*) desc, etiqueta""")
                .query((rs, n) -> new EtiquetaUso(rs.getString(1), rs.getLong(2))).list();
    }

    /**
     * Pone la etiqueta. Si ya la tenía no pasa nada (no es un error: el equipo puede pulsar dos
     * veces).
     *
     * @return las etiquetas de la persona después del cambio
     */
    @Transactional
    public List<String> etiquetar(String telefono, String etiqueta) {
        String limpia = Etiquetas.normalizar(etiqueta);
        int ya = jdbc.sql("select count(*) from crm.contacto_etiqueta where telefono_normalizado = ? and etiqueta = ?")
                .param(telefono).param(limpia).query(Integer.class).single();
        if (ya == 0) {
            jdbc.sql("insert into crm.contacto_etiqueta (telefono_normalizado, etiqueta, creado_en) values (?, ?, ?)")
                    .param(telefono).param(limpia).param(java.sql.Timestamp.from(reloj.instant())).update();
        }
        return etiquetas(telefono);
    }

    /** Quita la etiqueta. Quitar una que no estaba tampoco es un error. */
    @Transactional
    public List<String> desetiquetar(String telefono, String etiqueta) {
        String limpia = Etiquetas.paraFiltro(etiqueta);
        if (limpia != null) {
            jdbc.sql("delete from crm.contacto_etiqueta where telefono_normalizado = ? and etiqueta = ?")
                    .param(telefono).param(limpia).update();
        }
        return etiquetas(telefono);
    }

    // ------------------------------------------------------------------ notas

    /** De la más reciente a la más antigua. */
    @Transactional(readOnly = true)
    public List<Nota> notas(String telefono) {
        return jdbc.sql("""
                        select id, texto, autor, creado_en from crm.contacto_nota
                        where telefono_normalizado = ? order by creado_en desc""")
                .param(telefono)
                .query((rs, n) -> new Nota(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        com.renaser.crm.renaser_crm.shared.JdbcFechas.instante(rs, 4)))
                .list();
    }

    @Transactional
    public Nota anotar(String telefono, String texto, String autor) {
        String limpio = texto == null ? "" : texto.strip();
        if (limpio.isEmpty()) {
            throw new IllegalArgumentException("Escribe la nota antes de guardarla");
        }
        if (limpio.length() > NOTA_MAXIMO) {
            throw new IllegalArgumentException("La nota puede tener hasta " + NOTA_MAXIMO + " caracteres");
        }
        String quien = autor == null || autor.isBlank() ? AUTOR_POR_DEFECTO : autor.strip();
        if (quien.length() > AUTOR_MAXIMO) {
            quien = quien.substring(0, AUTOR_MAXIMO);
        }
        Nota nota = new Nota(UUID.randomUUID(), limpio, quien, reloj.instant());
        jdbc.sql("insert into crm.contacto_nota (id, telefono_normalizado, texto, autor, creado_en) values (?, ?, ?, ?, ?)")
                .param(nota.id()).param(telefono).param(nota.texto()).param(nota.autor())
                .param(java.sql.Timestamp.from(nota.creadoEn())).update();
        return nota;
    }

    /** Borra una nota de esa persona; la de otra persona no se toca aunque se conozca su id. */
    @Transactional
    public void borrarNota(String telefono, UUID notaId) {
        int borradas = jdbc.sql("delete from crm.contacto_nota where id = ? and telefono_normalizado = ?")
                .param(notaId).param(telefono).update();
        if (borradas == 0) {
            throw new RecursoNoEncontradoException("No existe esa nota");
        }
    }
}
