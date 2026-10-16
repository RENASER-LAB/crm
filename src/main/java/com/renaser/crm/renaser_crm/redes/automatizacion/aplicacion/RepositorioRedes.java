package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.renaser.crm.renaser_crm.shared.JdbcFechas;

/** Las tablas {@code red_*} y {@code contacto_red} por SQL (specs/014, V40). Las listas son {@code text ARRAY}. */
@Repository
public class RepositorioRedes {

    /** Una cuenta de red. {@code credencialCifrada} nunca sale de la capa de aplicación en claro. */
    public record Cuenta(UUID id, String red, String idExterno, String usuario, String estado, String credencialCifrada,
                         String kid, Instant venceEn, boolean webhookSuscrito, String limites, boolean activa,
                         boolean sondeo, long revision, Instant saludVerificadaEn, String ultimoError, boolean tombstone,
                         Instant creadaEn, Instant actualizadaEn, String idPagina) {
        public String sourceId() {
            return "cuenta:" + red.toLowerCase() + ":" + idExterno;
        }

        /** Nunca la credencial. */
        @Override
        public String toString() {
            return "Cuenta[" + red + ":" + idExterno + " " + estado + "]";
        }
    }

    public record Regla(UUID id, UUID cuentaId, String alcance, String publicacionExterna, String publicacionTitulo,
                        String disparador, String parametros, String acciones, int prioridad, UUID campanaId,
                        String etiqueta, boolean activa, long version, long revision, Instant vigenteDesde,
                        Instant vigenteHasta, boolean tombstone, String creadoPor, Instant creadaEn, Instant actualizadaEn,
                        String campanaModo) {
    }

    /** El propósito de una cuenta (V42). Sin fila, la cuenta es {@code NINGUNO}. */
    public record Proposito(UUID cuentaId, String tipo, UUID campanaId, String texto, String boton, String guia,
                            String preguntas, String actualizadoPor, Instant actualizadoEn) {
    }

    public record Contacto(UUID id, String red, UUID cuentaId, String idExternoHash, String usuario, UUID campanaId,
                           UUID reglaId, String publicacionExterna, List<String> etiquetas, String telefono,
                           String metodoVinculo, Instant vinculadoEn, Instant revocadoEn, Instant primeraVez,
                           Instant ultimaVez) {
    }

    private static final String C_CUENTA = """
            id, red, id_externo, usuario, estado, credencial_cifrada, kid, vence_en, webhook_suscrito, limites,
            activa, sondeo, revision, salud_verificada_en, ultimo_error, tombstone, created_at, updated_at, id_pagina""";
    private static final String C_REGLA = """
            id, cuenta_id, alcance, publicacion_externa, publicacion_titulo, disparador, parametros, acciones, prioridad,
            campana_id, etiqueta, activa, version, revision, vigente_desde, vigente_hasta, tombstone, creado_por,
            created_at, updated_at, campana_modo""";
    private static final String C_CONTACTO = """
            id, red, cuenta_id, id_externo_hash, usuario, campana_id, regla_id, publicacion_externa, etiquetas,
            telefono_normalizado, metodo_vinculo, vinculado_en, revocado_en, primera_vez, ultima_vez""";

    private final JdbcClient jdbc;

    public RepositorioRedes(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }

    // ------------------------------------------------------------------ revisión

    /** La mayor revisión entre cuentas y reglas; la siguiente es esta más uno. */
    public long revisionMaxima() {
        return jdbc.sql("""
                select max(r) from (select coalesce(max(revision), 0) r from crm.red_cuenta
                union all select coalesce(max(revision), 0) from crm.red_regla) t""").query(Long.class).single();
    }

    // ------------------------------------------------------------------ cuentas

    public List<Cuenta> cuentas(boolean conTombstone) {
        return jdbc.sql("select " + C_CUENTA + " from crm.red_cuenta" + (conTombstone ? "" : " where tombstone = false")
                + " order by red, lower(usuario)").query((rs, i) -> cuenta(rs)).list();
    }

    public Optional<Cuenta> cuenta(UUID id) {
        return jdbc.sql("select " + C_CUENTA + " from crm.red_cuenta where id = ?").param(id)
                .query((rs, i) -> cuenta(rs)).optional();
    }

    public Optional<Cuenta> cuenta(String red, String idExterno) {
        return jdbc.sql("select " + C_CUENTA + " from crm.red_cuenta where red = ? and id_externo = ?").param(red)
                .param(idExterno).query((rs, i) -> cuenta(rs)).optional();
    }

    public void insertar(Cuenta c) {
        jdbc.sql("insert into crm.red_cuenta (" + C_CUENTA + ") values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")
                .params(c.id(), c.red(), c.idExterno(), c.usuario(), c.estado(), c.credencialCifrada(), c.kid(),
                        ts(c.venceEn()), c.webhookSuscrito(), c.limites(), c.activa(), c.sondeo(), c.revision(),
                        ts(c.saludVerificadaEn()), c.ultimoError(), c.tombstone(), ts(c.creadaEn()), ts(c.actualizadaEn()), c.idPagina())
                .update();
    }

    public void actualizar(Cuenta c) {
        jdbc.sql("""
                update crm.red_cuenta set usuario = ?, estado = ?, credencial_cifrada = ?, kid = ?, vence_en = ?,
                webhook_suscrito = ?, limites = ?, activa = ?, sondeo = ?, revision = ?, salud_verificada_en = ?,
                ultimo_error = ?, tombstone = ?, updated_at = ?, id_pagina = ? where id = ?""")
                .params(c.usuario(), c.estado(), c.credencialCifrada(), c.kid(), ts(c.venceEn()), c.webhookSuscrito(),
                        c.limites(), c.activa(), c.sondeo(), c.revision(), ts(c.saludVerificadaEn()), c.ultimoError(),
                        c.tombstone(), ts(c.actualizadaEn()), c.idPagina(), c.id())
                .update();
    }

    private static Cuenta cuenta(ResultSet rs) throws SQLException {
        return new Cuenta(rs.getObject("id", UUID.class), rs.getString("red"), rs.getString("id_externo"),
                rs.getString("usuario"), rs.getString("estado"), rs.getString("credencial_cifrada"), rs.getString("kid"),
                JdbcFechas.instante(rs, "vence_en"), rs.getBoolean("webhook_suscrito"), rs.getString("limites"),
                rs.getBoolean("activa"), rs.getBoolean("sondeo"), rs.getLong("revision"),
                JdbcFechas.instante(rs, "salud_verificada_en"), rs.getString("ultimo_error"), rs.getBoolean("tombstone"),
                JdbcFechas.instante(rs, "created_at"), JdbcFechas.instante(rs, "updated_at"), rs.getString("id_pagina"));
    }

    // ------------------------------------------------------------------ reglas

    public List<Regla> reglas(boolean conTombstone, UUID cuenta, String publicacion) {
        StringBuilder sql = new StringBuilder("select " + C_REGLA + " from crm.red_regla where 1 = 1");
        List<Object> p = new ArrayList<>();
        if (!conTombstone) sql.append(" and tombstone = false");
        if (cuenta != null) {
            sql.append(" and (cuenta_id = ? or cuenta_id is null)");
            p.add(cuenta);
        }
        if (publicacion != null && !publicacion.isBlank()) {
            sql.append(" and publicacion_externa = ?");
            p.add(publicacion);
        }
        sql.append(" order by prioridad, created_at, id");
        return jdbc.sql(sql.toString()).params(p).query((rs, i) -> regla(rs)).list();
    }

    public Optional<Regla> regla(UUID id) {
        return jdbc.sql("select " + C_REGLA + " from crm.red_regla where id = ?").param(id)
                .query((rs, i) -> regla(rs)).optional();
    }

    public void insertar(Regla r) {
        jdbc.sql("insert into crm.red_regla (" + C_REGLA + ") values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")
                .params(r.id(), r.cuentaId(), r.alcance(), r.publicacionExterna(), r.publicacionTitulo(), r.disparador(),
                        r.parametros(), r.acciones(), r.prioridad(), r.campanaId(), r.etiqueta(), r.activa(), r.version(),
                        r.revision(), ts(r.vigenteDesde()), ts(r.vigenteHasta()), r.tombstone(), r.creadoPor(),
                        ts(r.creadaEn()), ts(r.actualizadaEn()), r.campanaModo())
                .update();
    }

    public void actualizar(Regla r) {
        jdbc.sql("""
                update crm.red_regla set cuenta_id = ?, alcance = ?, publicacion_externa = ?, publicacion_titulo = ?,
                disparador = ?, parametros = ?, acciones = ?, prioridad = ?, campana_id = ?, etiqueta = ?, activa = ?,
                version = ?, revision = ?, vigente_desde = ?, vigente_hasta = ?, tombstone = ?, updated_at = ?,
                campana_modo = ?
                where id = ?""")
                .params(r.cuentaId(), r.alcance(), r.publicacionExterna(), r.publicacionTitulo(), r.disparador(),
                        r.parametros(), r.acciones(), r.prioridad(), r.campanaId(), r.etiqueta(), r.activa(), r.version(),
                        r.revision(), ts(r.vigenteDesde()), ts(r.vigenteHasta()), r.tombstone(), ts(r.actualizadaEn()),
                        r.campanaModo(), r.id())
                .update();
    }

    public List<String> variaciones(UUID reglaId) {
        return jdbc.sql("select texto from crm.red_regla_variacion where regla_id = ? order by orden").param(reglaId)
                .query(String.class).list();
    }

    public void guardarVariaciones(UUID reglaId, List<String> textos) {
        jdbc.sql("delete from crm.red_regla_variacion where regla_id = ?").param(reglaId).update();
        for (int i = 0; i < textos.size(); i++) {
            jdbc.sql("insert into crm.red_regla_variacion (regla_id, orden, texto) values (?,?,?)")
                    .params(reglaId, i, textos.get(i)).update();
        }
    }

    public Optional<String> codigoDeCampana(UUID campanaId) {
        return jdbc.sql("select codigo from crm.campana where id = ?").param(campanaId).query(String.class).optional();
    }

    public Optional<String> nombreDeCampana(UUID campanaId) {
        return jdbc.sql("select nombre from crm.campana where id = ?").param(campanaId).query(String.class).optional();
    }

    /** Personas que llegaron por esta campaña desde una red (fichas de red con la campaña de origen). */
    public long entradasDeCampana(UUID campanaId) {
        return jdbc.sql("select count(*) from crm.contacto_red where campana_id = ?").param(campanaId).query(Long.class).single();
    }

    public Optional<String> tituloDePublicacion(String publicacion) {
        return jdbc.sql("""
                select publicacion_titulo from crm.red_regla where publicacion_externa = ? and publicacion_titulo is not null
                order by updated_at desc limit 1""").param(publicacion).query(String.class).optional();
    }

    public Optional<UUID> campanaPorCodigoOId(String valor) {
        if (valor == null || valor.isBlank()) return Optional.empty();
        try {
            UUID id = UUID.fromString(valor);
            if (jdbc.sql("select count(*) from crm.campana where id = ?").param(id).query(Long.class).single() > 0) {
                return Optional.of(id);
            }
        } catch (IllegalArgumentException noEsId) {
            // era un código
        }
        return jdbc.sql("select id from crm.campana where codigo = ?").param(valor).query(UUID.class).optional();
    }

    private static Regla regla(ResultSet rs) throws SQLException {
        return new Regla(rs.getObject("id", UUID.class), rs.getObject("cuenta_id", UUID.class), rs.getString("alcance"),
                rs.getString("publicacion_externa"), rs.getString("publicacion_titulo"), rs.getString("disparador"),
                rs.getString("parametros"), rs.getString("acciones"), rs.getInt("prioridad"),
                rs.getObject("campana_id", UUID.class), rs.getString("etiqueta"), rs.getBoolean("activa"),
                rs.getLong("version"), rs.getLong("revision"), JdbcFechas.instante(rs, "vigente_desde"),
                JdbcFechas.instante(rs, "vigente_hasta"), rs.getBoolean("tombstone"), rs.getString("creado_por"),
                JdbcFechas.instante(rs, "created_at"), JdbcFechas.instante(rs, "updated_at"), rs.getString("campana_modo"));
    }

    // ------------------------------------------------------------------ propósito de la cuenta (V42)

    private static final String C_PROPOSITO = "cuenta_id, tipo, campana_id, texto, boton, guia, preguntas, actualizado_por, updated_at";

    public Optional<Proposito> proposito(UUID cuentaId) {
        return jdbc.sql("select " + C_PROPOSITO + " from crm.red_cuenta_proposito where cuenta_id = ?").param(cuentaId)
                .query((rs, i) -> proposito(rs)).optional();
    }

    public List<Proposito> propositos() {
        return jdbc.sql("select " + C_PROPOSITO + " from crm.red_cuenta_proposito order by cuenta_id")
                .query((rs, i) -> proposito(rs)).list();
    }

    /** Inserta o reemplaza el propósito de la cuenta. */
    public void guardarProposito(Proposito p) {
        int n = jdbc.sql("""
                update crm.red_cuenta_proposito set tipo = ?, campana_id = ?, texto = ?, boton = ?, guia = ?, preguntas = ?,
                actualizado_por = ?, updated_at = ? where cuenta_id = ?""")
                .params(p.tipo(), p.campanaId(), p.texto(), p.boton(), p.guia(), p.preguntas(), p.actualizadoPor(),
                        ts(p.actualizadoEn()), p.cuentaId()).update();
        if (n == 0) {
            jdbc.sql("insert into crm.red_cuenta_proposito (" + C_PROPOSITO + ") values (?,?,?,?,?,?,?,?,?)")
                    .params(p.cuentaId(), p.tipo(), p.campanaId(), p.texto(), p.boton(), p.guia(), p.preguntas(),
                            p.actualizadoPor(), ts(p.actualizadoEn())).update();
        }
    }

    private static Proposito proposito(ResultSet rs) throws SQLException {
        return new Proposito(rs.getObject("cuenta_id", UUID.class), rs.getString("tipo"), rs.getObject("campana_id", UUID.class),
                rs.getString("texto"), rs.getString("boton"), rs.getString("guia"), rs.getString("preguntas"),
                rs.getString("actualizado_por"), JdbcFechas.instante(rs, "updated_at"));
    }

    /** {@code ACTIVA} o {@code ARCHIVADA}; vacío si la campaña ya no existe. */
    public Optional<String> estadoDeCampana(UUID campanaId) {
        return jdbc.sql("select estado from crm.campana where id = ?").param(campanaId).query(String.class).optional();
    }

    // ------------------------------------------------------------------ contactos de red

    public Optional<Contacto> contacto(String red, UUID cuentaId, String hash) {
        return jdbc.sql("select " + C_CONTACTO + " from crm.contacto_red where red = ? and cuenta_id = ? and id_externo_hash = ?")
                .params(red, cuentaId, hash).query((rs, i) -> contacto(rs)).optional();
    }

    public Optional<Contacto> contacto(UUID id) {
        return jdbc.sql("select " + C_CONTACTO + " from crm.contacto_red where id = ?").param(id)
                .query((rs, i) -> contacto(rs)).optional();
    }

    /** La ficha «principal» de ese teléfono (la que no está unida a otra); las demás de red se le unen. */
    public Optional<Contacto> contactoVinculadoA(String telefono) {
        return jdbc.sql("select " + C_CONTACTO + " from crm.contacto_red where telefono_normalizado = ? and revocado_en is null"
                + " and unida_a is null order by vinculado_en, id limit 1")
                .param(telefono).query((rs, i) -> contacto(rs)).optional();
    }

    /** A qué ficha está unida (si lo está). */
    public Optional<UUID> unidaA(UUID id) {
        return jdbc.sql("select unida_a from crm.contacto_red where id = ?").param(id).query(UUID.class).optional();
    }

    public void unir(UUID id, UUID aFicha, Instant cuando) {
        jdbc.sql("update crm.contacto_red set unida_a = ?, unida_en = ? where id = ?").params(aFicha, ts(cuando), id).update();
    }

    /** Suelta la unión de {@code id} y las de las fichas que estaban unidas a ella. */
    public int soltarUniones(UUID id) {
        return jdbc.sql("update crm.contacto_red set unida_a = null, unida_en = null where id = ? or unida_a = ?")
                .params(id, id).update();
    }

    public List<UUID> unidasA(UUID id) {
        return jdbc.sql("select id from crm.contacto_red where unida_a = ? order by unida_en, id").param(id)
                .query(UUID.class).list();
    }

    public void insertar(Contacto c) {
        jdbc.sql("insert into crm.contacto_red (" + C_CONTACTO + ") values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")
                .params(c.id(), c.red(), c.cuentaId(), c.idExternoHash(), c.usuario(), c.campanaId(), c.reglaId(),
                        c.publicacionExterna(), c.etiquetas().toArray(String[]::new), c.telefono(), c.metodoVinculo(),
                        ts(c.vinculadoEn()), ts(c.revocadoEn()), ts(c.primeraVez()), ts(c.ultimaVez()))
                .update();
    }

    public void actualizar(Contacto c, String motivoRevocacion) {
        jdbc.sql("""
                update crm.contacto_red set usuario = ?, campana_id = ?, regla_id = ?, publicacion_externa = ?,
                etiquetas = ?, telefono_normalizado = ?, metodo_vinculo = ?, vinculado_en = ?, revocado_en = ?,
                revocado_motivo = coalesce(?, revocado_motivo), ultima_vez = ? where id = ?""")
                .params(c.usuario(), c.campanaId(), c.reglaId(), c.publicacionExterna(), c.etiquetas().toArray(String[]::new),
                        c.telefono(), c.metodoVinculo(), ts(c.vinculadoEn()), ts(c.revocadoEn()), motivoRevocacion,
                        ts(c.ultimaVez()), c.id())
                .update();
    }

    private static Contacto contacto(ResultSet rs) throws SQLException {
        List<String> etiquetas = new ArrayList<>();
        Array a = rs.getArray("etiquetas");
        if (a != null) {
            for (Object o : (Object[]) a.getArray()) etiquetas.add(String.valueOf(o));
        }
        return new Contacto(rs.getObject("id", UUID.class), rs.getString("red"), rs.getObject("cuenta_id", UUID.class),
                rs.getString("id_externo_hash"), rs.getString("usuario"), rs.getObject("campana_id", UUID.class),
                rs.getObject("regla_id", UUID.class), rs.getString("publicacion_externa"), etiquetas,
                rs.getString("telefono_normalizado"), rs.getString("metodo_vinculo"), JdbcFechas.instante(rs, "vinculado_en"),
                JdbcFechas.instante(rs, "revocado_en"), JdbcFechas.instante(rs, "primera_vez"),
                JdbcFechas.instante(rs, "ultima_vez"));
    }

    // ------------------------------------------------------------------ embudo y resumen

    public void guardarEmbudo(LocalDate fecha, UUID cuenta, String publicacion, UUID regla, String etapa, int personas) {
        int n = jdbc.sql("""
                update crm.red_embudo_dia set personas = ? where fecha = ? and cuenta_id = ? and publicacion_externa = ?
                and regla_id = ? and etapa = ?""").params(personas, java.sql.Date.valueOf(fecha), cuenta, publicacion, regla, etapa)
                .update();
        if (n == 0) {
            jdbc.sql("""
                    insert into crm.red_embudo_dia (fecha, cuenta_id, publicacion_externa, regla_id, etapa, personas)
                    values (?,?,?,?,?,?)""").params(java.sql.Date.valueOf(fecha), cuenta, publicacion, regla, etapa, personas).update();
        }
    }

    public record FilaEmbudo(String publicacion, String etapa, long personas) {
    }

    public List<FilaEmbudo> embudo(String publicacion, UUID cuenta, LocalDate desde, LocalDate hasta) {
        StringBuilder sql = new StringBuilder("""
                select publicacion_externa, etapa, sum(personas) as personas from crm.red_embudo_dia
                where fecha >= ? and fecha <= ?""");
        List<Object> p = new ArrayList<>(List.of(java.sql.Date.valueOf(desde), java.sql.Date.valueOf(hasta)));
        if (publicacion != null && !publicacion.isBlank()) {
            sql.append(" and publicacion_externa = ?");
            p.add(publicacion);
        }
        if (cuenta != null) {
            sql.append(" and cuenta_id = ?");
            p.add(cuenta);
        }
        sql.append(" group by publicacion_externa, etapa order by publicacion_externa");
        return jdbc.sql(sql.toString()).params(p)
                .query((rs, i) -> new FilaEmbudo(rs.getString(1), rs.getString(2), rs.getLong(3))).list();
    }

    /**
     * Guarda el resumen de una interacción, o lo actualiza si ya estaba: el resultado, el motivo y cómo va cada
     * pierna cambian después (el DM sale unos segundos más tarde). El texto y el usuario no cambian.
     */
    public boolean guardarResumen(UUID id, UUID cuenta, UUID regla, String publicacion, String tipo, String resultado,
                                  String motivo, String texto, String usuario, String piernaPublica, String piernaPrivada,
                                  Instant cuando) {
        int n = jdbc.sql("""
                update crm.red_interaccion_resumen set resultado = ?, motivo = ?, pierna_publica = ?, pierna_privada = ?
                where id = ?""").params(resultado, motivo, piernaPublica, piernaPrivada, id).update();
        if (n > 0) return false;
        jdbc.sql("""
                insert into crm.red_interaccion_resumen (id, cuenta_id, regla_id, publicacion_externa, tipo, resultado,
                motivo, texto, usuario, pierna_publica, pierna_privada, ocurrio_en) values (?,?,?,?,?,?,?,?,?,?,?,?)""")
                .params(id, cuenta, regla, publicacion, tipo, resultado, motivo, texto, usuario, piernaPublica, piernaPrivada,
                        ts(cuando)).update();
        return true;
    }

    /** Deja las {@code limite} más recientes de la cuenta. */
    public void podarResumenes(UUID cuenta, int limite) {
        jdbc.sql("""
                delete from crm.red_interaccion_resumen where cuenta_id = ? and id not in (
                select id from crm.red_interaccion_resumen where cuenta_id = ? order by ocurrio_en desc limit ?)""")
                .params(cuenta, cuenta, limite).update();
    }

    public record FilaResumen(UUID id, UUID cuentaId, UUID reglaId, String publicacion, String tipo, String resultado,
                              String motivo, String texto, String usuario, String piernaPublica, String piernaPrivada,
                              Instant cuando) {
    }

    public List<FilaResumen> resumenes(UUID cuenta, String publicacion, String q, String resultado, int limite) {
        StringBuilder sql = new StringBuilder("""
                select id, cuenta_id, regla_id, publicacion_externa, tipo, resultado, motivo, texto, usuario,
                pierna_publica, pierna_privada, ocurrio_en
                from crm.red_interaccion_resumen where 1 = 1""");
        List<Object> p = new ArrayList<>();
        if (cuenta != null) {
            sql.append(" and cuenta_id = ?");
            p.add(cuenta);
        }
        if (publicacion != null && !publicacion.isBlank()) {
            sql.append(" and publicacion_externa = ?");
            p.add(publicacion);
        }
        if (resultado != null && !resultado.isBlank()) {
            sql.append(" and resultado = ?");
            p.add(resultado);
        }
        if (q != null && !q.isBlank()) {
            sql.append(" and (lower(coalesce(texto, '')) like ? or lower(coalesce(usuario, '')) like ?)");
            String patron = "%" + q.toLowerCase().replace("%", "").replace("_", "") + "%";
            p.add(patron);
            p.add(patron);
        }
        sql.append(" order by ocurrio_en desc limit ?");
        p.add(Math.clamp(limite, 1, 200));
        return jdbc.sql(sql.toString()).params(p).query((rs, i) -> new FilaResumen(rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5),
                rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10), rs.getString(11),
                JdbcFechas.instante(rs, 12))).list();
    }
}
