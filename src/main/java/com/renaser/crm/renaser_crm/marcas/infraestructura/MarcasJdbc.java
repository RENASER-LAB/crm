package com.renaser.crm.renaser_crm.marcas.infraestructura;

import static com.renaser.crm.renaser_crm.shared.JdbcFechas.instante;

import com.renaser.crm.renaser_crm.marcas.aplicacion.RepositorioDeMarcas;
import com.renaser.crm.renaser_crm.marcas.dominio.Marca;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.ports.PortafolioMeta.Activo;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * SQL de las marcas y de las cuentas de Meta (V58). Sin reglas de negocio. Las cuentas de Instagram y Facebook siguen en
 * {@code red_cuenta}: aquí solo se les lee y se les suma la marca, el portafolio y si son compartidas.
 */
@Repository
public class MarcasJdbc implements RepositorioDeMarcas {

    private static final String MARCA = "select id, nombre, slug, iniciales, color, voz, logo_clave, logo_nombre, logo_mime, logo_bytes, archivada_en, creada_en,"
            + " actualizada_en from crm.marca";
    private static final String SIN_ACCESO = "Meta ya no muestra esta cuenta en el portafolio: revisa los permisos o reconéctala.";

    private final JdbcClient jdbc;

    public MarcasJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }

    private static Marca marca(ResultSet rs, int n) throws SQLException {
        String clave = rs.getString("logo_clave");
        Marca.Logo logo = clave == null ? null
                : new Marca.Logo(clave, rs.getString("logo_nombre"), rs.getString("logo_mime"), rs.getLong("logo_bytes"));
        return new Marca(rs.getObject("id", UUID.class), rs.getString("nombre"), rs.getString("slug"),
                rs.getString("iniciales"), rs.getString("color"), rs.getString("voz"), logo, instante(rs, "archivada_en"),
                instante(rs, "creada_en"), instante(rs, "actualizada_en"));
    }

    // ------------------------------------------------------------------ marcas

    @Override
    public List<Marca> marcas(boolean conArchivadas) {
        return jdbc.sql(MARCA + (conArchivadas ? "" : " where archivada_en is null") + " order by lower(nombre)")
                .query(MarcasJdbc::marca).list();
    }

    @Override
    public Optional<Marca> marca(UUID id) {
        return jdbc.sql(MARCA + " where id = :id").param("id", id).query(MarcasJdbc::marca).optional();
    }

    @Override
    public Optional<Marca> marcaPorSlug(String slug) {
        return jdbc.sql(MARCA + " where slug = :slug").param("slug", slug).query(MarcasJdbc::marca).optional();
    }

    @Override
    public void insertar(Marca m) {
        jdbc.sql("insert into crm.marca (id, nombre, slug, iniciales, color, voz, archivada_en, creada_en, actualizada_en)"
                + " values (?,?,?,?,?,?,?,?,?)")
                .params(m.id(), m.nombre(), m.slug(), m.iniciales(), m.color(), m.voz(), ts(m.archivadaEn()), ts(m.creadaEn()),
                        ts(m.actualizadaEn()))
                .update();
    }

    @Override
    public void actualizar(Marca m) {
        jdbc.sql("update crm.marca set nombre = ?, iniciales = ?, color = ?, voz = ?, archivada_en = ?, actualizada_en = ?"
                + " where id = ?")
                .params(m.nombre(), m.iniciales(), m.color(), m.voz(), ts(m.archivadaEn()), ts(m.actualizadaEn()), m.id())
                .update();
    }

    @Override
    public void guardarLogo(UUID id, Marca.Logo logo, Instant ahora) {
        jdbc.sql("update crm.marca set logo_clave = ?, logo_nombre = ?, logo_mime = ?, logo_bytes = ?, actualizada_en = ?"
                + " where id = ?")
                .params(logo == null ? null : logo.clave(), logo == null ? null : logo.nombre(),
                        logo == null ? null : logo.mime(), logo == null ? null : logo.bytes(), ts(ahora), id)
                .update();
    }

    @Override
    public Map<UUID, Integer> cuentasPorMarca() {
        Map<UUID, Integer> cuentas = new HashMap<>();
        for (String sql : List.of(
                "select marca_id, count(*) from crm.red_cuenta where marca_id is not null and tombstone = false group by marca_id",
                "select marca_id, count(*) from crm.cuenta_anuncios where marca_id is not null group by marca_id",
                "select marca_id, count(*) from crm.cuenta_marca group by marca_id")) {
            jdbc.sql(sql).query((rs, n) -> {
                cuentas.merge(rs.getObject(1, UUID.class), rs.getInt(2), Integer::sum);
                return 0;
            }).list();
        }
        return cuentas;
    }

    @Override
    public Map<UUID, Integer> eventosPorMarca() {
        Map<UUID, Integer> eventos = new HashMap<>();
        jdbc.sql("select marca_id, count(*) from crm.evento e where not exists (select 1 from crm.campana c"
                + " where c.evento_id = e.id and c.playbook is not null) group by marca_id").query((rs, n) -> {
            eventos.put(rs.getObject(1, UUID.class), rs.getInt(2));
            return 0;
        }).list();
        return eventos;
    }

    @Override
    public List<FilaDeAtribucion> atribucionDe(UUID marcaId, Instant desde, Instant hasta) {
        String sql = """
                select rc.id as cuenta_id, rc.red, rc.usuario, rc.marca_id as cuenta_marca_id, m.nombre as cuenta_marca,
                       count(distinct a.asistente_id) as registros
                from crm.campana_atribucion a
                join crm.campana c on c.id = a.campana_id
                join crm.evento e on e.id = c.evento_id
                left join crm.campana_variante v on v.id = a.variante_id
                left join crm.red_cuenta rc on rc.id = v.red_cuenta_id
                left join crm.marca m on m.id = rc.marca_id
                where e.marca_id = :marca and a.primera = true""";
        if (desde != null) sql += " and a.creado_en >= :desde";
        if (hasta != null) sql += " and a.creado_en < :hasta";
        sql += """

                group by rc.id, rc.red, rc.usuario, rc.marca_id, m.nombre
                order by registros desc, rc.usuario""";
        var consulta = jdbc.sql(sql).param("marca", marcaId);
        if (desde != null) consulta = consulta.param("desde", ts(desde));
        if (hasta != null) consulta = consulta.param("hasta", ts(hasta));
        return consulta
                .query((rs, n) -> new FilaDeAtribucion(rs.getObject("cuenta_id", UUID.class), rs.getString("red"),
                        rs.getString("usuario"), rs.getObject("cuenta_marca_id", UUID.class), rs.getString("cuenta_marca"),
                        rs.getLong("registros")))
                .list();
    }

    // ------------------------------------------------------------------ cuentas

    @Override
    public List<Cuenta> cuentasEnElCrm() {
        List<Cuenta> todas = new java.util.ArrayList<>(jdbc.sql("""
                select id, red, id_externo, usuario, estado, marca_id, compartida, dueno from crm.red_cuenta
                where tombstone = false and red in ('FACEBOOK', 'INSTAGRAM') order by red, lower(usuario)""")
                .query((rs, n) -> new Cuenta(TipoDeCuenta.valueOf(rs.getString("red")), rs.getObject("id", UUID.class),
                        rs.getString("id_externo"), rs.getString("usuario"), rs.getString("usuario"),
                        rs.getObject("marca_id", UUID.class), rs.getString("estado"), rs.getBoolean("compartida"),
                        rs.getString("dueno")))
                .list());
        todas.addAll(jdbc.sql("select id, id_externo, nombre, estado, marca_id, compartida, dueno from crm.cuenta_anuncios"
                + " order by lower(nombre)")
                .query((rs, n) -> new Cuenta(TipoDeCuenta.ANUNCIOS, rs.getObject("id", UUID.class),
                        rs.getString("id_externo"), rs.getString("nombre"), null, rs.getObject("marca_id", UUID.class),
                        rs.getString("estado"), rs.getBoolean("compartida"), rs.getString("dueno")))
                .list());
        return todas;
    }

    @Override
    public Map<UUID, UUID> marcasDeNumeros() {
        Map<UUID, UUID> mapa = new HashMap<>();
        jdbc.sql("select cuenta_id, marca_id from crm.cuenta_marca").query((rs, n) -> {
            mapa.put(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
            return 0;
        }).list();
        return mapa;
    }

    @Override
    public boolean asignarRed(UUID cuentaId, TipoDeCuenta tipo, UUID marcaId) {
        return jdbc.sql("update crm.red_cuenta set marca_id = ? where id = ? and red = ? and tombstone = false")
                .params(marcaId, cuentaId, tipo.name()).update() > 0;
    }

    @Override
    public boolean asignarAnuncios(UUID cuentaId, UUID marcaId) {
        return jdbc.sql("update crm.cuenta_anuncios set marca_id = ? where id = ?").params(marcaId, cuentaId).update() > 0;
    }

    @Override
    public void asignarNumero(UUID cuentaId, UUID marcaId, Instant ahora) {
        if (marcaId == null) {
            jdbc.sql("delete from crm.cuenta_marca where cuenta_id = ?").param(cuentaId).update();
        } else if (jdbc.sql("update crm.cuenta_marca set marca_id = ?, asignada_en = ? where cuenta_id = ?")
                .params(marcaId, ts(ahora), cuentaId).update() == 0) {
            jdbc.sql("insert into crm.cuenta_marca (cuenta_id, marca_id, asignada_en) values (?,?,?)")
                    .params(cuentaId, marcaId, ts(ahora)).update();
        }
    }

    // ------------------------------------------------------------------ sincronización

    private long revisionSiguiente() {
        return jdbc.sql("""
                select max(r) + 1 from (select coalesce(max(revision), 0) r from crm.red_cuenta
                union all select coalesce(max(revision), 0) from crm.red_regla) t""").query(Long.class).single();
    }

    @Override
    public boolean guardarRed(String red, Activo a, String idPortafolio, Instant ahora) {
        Optional<UUID> existente = jdbc.sql("select id from crm.red_cuenta where red = ? and id_externo = ?")
                .params(red, a.idExterno()).query(UUID.class).optional();
        if (existente.isPresent()) {
            // Lo que ya estaba (credencial, estado, reglas) no se toca: solo se anota de dónde viene.
            jdbc.sql("update crm.red_cuenta set id_portafolio = ?, compartida = ?, dueno = ? where id = ?")
                    .params(idPortafolio, a.compartida(), a.dueno(), existente.get()).update();
            return false;
        }
        String usuario = a.usuario() != null && !a.usuario().isBlank() ? a.usuario() : a.nombre();
        // Nace apagada y sin credencial: el equipo la conecta y la enciende desde Redes, como cualquier otra.
        jdbc.sql("""
                insert into crm.red_cuenta (id, red, id_externo, usuario, estado, activa, revision, tombstone, created_at,
                updated_at, id_pagina, id_portafolio, compartida, dueno)
                values (?, ?, ?, ?, 'PAUSADA', false, ?, false, ?, ?, ?, ?, ?, ?)""")
                .params(Uuid7.nuevo(), red, a.idExterno(), usuario, revisionSiguiente(), ts(ahora), ts(ahora),
                        "FACEBOOK".equals(red) ? a.idExterno() : a.idPagina(), idPortafolio, a.compartida(), a.dueno())
                .update();
        return true;
    }

    @Override
    public boolean guardarAnuncios(Activo a, String idPortafolio, Instant ahora) {
        int n = jdbc.sql("""
                update crm.cuenta_anuncios set nombre = ?, compartida = ?, dueno = ?, id_portafolio = ?, actualizada_en = ?,
                estado = 'ACTIVA' where id_externo = ?""")
                .params(a.nombre(), a.compartida(), a.dueno(), idPortafolio, ts(ahora), a.idExterno()).update();
        if (n > 0) return false;
        jdbc.sql("""
                insert into crm.cuenta_anuncios (id, id_externo, nombre, dueno, compartida, estado, id_portafolio, creada_en,
                actualizada_en) values (?, ?, ?, ?, ?, 'ACTIVA', ?, ?, ?)""")
                .params(Uuid7.nuevo(), a.idExterno(), a.nombre(), a.dueno(), a.compartida(), idPortafolio, ts(ahora), ts(ahora))
                .update();
        return true;
    }

    @Override
    public int marcarRedesPerdidas(String red, String idPortafolio, Set<String> vistas, Instant ahora) {
        List<Map.Entry<UUID, String>> candidatas = jdbc.sql("""
                select id, id_externo from crm.red_cuenta where red = ? and id_portafolio = ? and tombstone = false
                and estado <> 'REQUIERE_RECONEXION'""").params(red, idPortafolio)
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class), rs.getString(2))).list();
        int perdidas = 0;
        for (Map.Entry<UUID, String> c : candidatas) {
            if (vistas.contains(c.getValue())) continue;
            jdbc.sql("""
                    update crm.red_cuenta set estado = 'REQUIERE_RECONEXION', activa = false, revision = ?, ultimo_error = ?,
                    updated_at = ? where id = ?""").params(revisionSiguiente(), SIN_ACCESO, ts(ahora), c.getKey()).update();
            perdidas++;
        }
        return perdidas;
    }

    @Override
    public int marcarAnunciosPerdidos(String idPortafolio, Set<String> vistas, Instant ahora) {
        List<String> candidatas = jdbc.sql("select id_externo from crm.cuenta_anuncios where id_portafolio = ?"
                + " and estado = 'ACTIVA'").param(idPortafolio).query(String.class).list();
        int perdidas = 0;
        for (String externo : candidatas) {
            if (vistas.contains(externo)) continue;
            jdbc.sql("update crm.cuenta_anuncios set estado = 'SIN_ACCESO', actualizada_en = ? where id_externo = ?")
                    .params(ts(ahora), externo).update();
            perdidas++;
        }
        return perdidas;
    }
}
