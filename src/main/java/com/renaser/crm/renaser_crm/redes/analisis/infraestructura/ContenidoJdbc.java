package com.renaser.crm.renaser_crm.redes.analisis.infraestructura;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.AlmacenDeContenido;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.CuentaGuardada;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LectorDeContenido.CuentaDeContenido;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LectorDeContenido.PublicacionLeida;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Cifras;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Publicacion;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.TipoDePublicacion;
import com.renaser.crm.renaser_crm.shared.JdbcFechas;

/**
 * Las tablas {@code analisis_*} de V79. El texto de una publicación se guarda entero (lo necesita la IA) y nunca va a un
 * registro. Una cifra que Meta no dio se guarda nula. La marca no se copia: se lee de {@code red_cuenta.marca_id}.
 */
@Repository
class ContenidoJdbc implements AlmacenDeContenido {

    private final JdbcClient jdbc;

    ContenidoJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void guardarCuenta(CuentaDeContenido cuenta, List<PublicacionLeida> publicaciones, LocalDate dia, Instant ahora) {
        String red = cuenta.red().name();
        Timestamp t = Timestamp.from(ahora);
        int cambiadas = jdbc.sql("update crm.analisis_cuenta set nombre = :nombre, ultima_completa_en = :ahora,"
                + " ultimo_fallo_en = null, ultimo_fallo_motivo = null where red = :red and cuenta_id = :id")
                .param("nombre", cuenta.nombre()).param("ahora", t).param("red", red).param("id", cuenta.id()).update();
        if (cambiadas == 0) {
            jdbc.sql("insert into crm.analisis_cuenta (red, cuenta_id, nombre, ultima_completa_en)"
                    + " values (:red, :id, :nombre, :ahora)")
                    .param("red", red).param("id", cuenta.id()).param("nombre", cuenta.nombre()).param("ahora", t).update();
        }
        guardarSeguidores(cuenta, dia, t);
        for (PublicacionLeida p : publicaciones) {
            guardarPublicacion(red, cuenta.id(), p, t);
            guardarCifras(red, cuenta.id(), p, dia, t);
        }
    }

    private void guardarSeguidores(CuentaDeContenido cuenta, LocalDate dia, Timestamp t) {
        String red = cuenta.red().name();
        int cambiadas = jdbc.sql("update crm.analisis_foto_cuenta set seguidores = :s, tomada_en = :t"
                + " where red = :red and cuenta_id = :id and dia = :dia")
                .param("s", cuenta.seguidores(), Types.BIGINT).param("t", t).param("red", red).param("id", cuenta.id())
                .param("dia", dia).update();
        if (cambiadas == 0) {
            jdbc.sql("insert into crm.analisis_foto_cuenta (red, cuenta_id, dia, seguidores, tomada_en)"
                    + " values (:red, :id, :dia, :s, :t)")
                    .param("red", red).param("id", cuenta.id()).param("dia", dia).param("s", cuenta.seguidores(), Types.BIGINT)
                    .param("t", t).update();
        }
    }

    private void guardarPublicacion(String red, String cuentaId, PublicacionLeida p, Timestamp t) {
        int cambiadas = jdbc.sql("update crm.analisis_publicacion set formato = :formato, tipo = :tipo, publicada_en = :en,"
                + " texto = :texto, enlace = :enlace, imagen_url = :imagen, visto_en = :t"
                + " where red = :red and cuenta_id = :cuenta and publicacion_id = :id")
                .param("formato", p.tipo().formato().name()).param("tipo", p.tipo().name())
                .param("en", p.publicadaEn() == null ? null : Timestamp.from(p.publicadaEn()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("texto", p.texto(), Types.VARCHAR).param("enlace", p.enlace(), Types.VARCHAR)
                .param("imagen", p.imagen(), Types.VARCHAR).param("t", t)
                .param("red", red).param("cuenta", cuentaId).param("id", p.id()).update();
        if (cambiadas == 0) {
            jdbc.sql("insert into crm.analisis_publicacion (red, cuenta_id, publicacion_id, formato, tipo, publicada_en,"
                    + " texto, enlace, imagen_url, visto_en) values (:red, :cuenta, :id, :formato, :tipo, :en, :texto,"
                    + " :enlace, :imagen, :t)")
                    .param("red", red).param("cuenta", cuentaId).param("id", p.id())
                    .param("formato", p.tipo().formato().name()).param("tipo", p.tipo().name())
                    .param("en", p.publicadaEn() == null ? null : Timestamp.from(p.publicadaEn()), Types.TIMESTAMP_WITH_TIMEZONE)
                    .param("texto", p.texto(), Types.VARCHAR).param("enlace", p.enlace(), Types.VARCHAR)
                    .param("imagen", p.imagen(), Types.VARCHAR).param("t", t).update();
        }
    }

    private void guardarCifras(String red, String cuentaId, PublicacionLeida p, LocalDate dia, Timestamp t) {
        Cifras c = p.cifras();
        // Una sola fila por publicación y día: la lectura repetida el mismo día sustituye a la anterior.
        jdbc.sql("delete from crm.analisis_foto_publicacion where red = :red and cuenta_id = :cuenta"
                + " and publicacion_id = :id and dia = :dia")
                .param("red", red).param("cuenta", cuentaId).param("id", p.id()).param("dia", dia).update();
        jdbc.sql("insert into crm.analisis_foto_publicacion (red, cuenta_id, publicacion_id, dia, alcance, vistas, guardados,"
                + " compartidos, comentarios, reacciones, segundos_vistos, salida_3s, tomada_en)"
                + " values (:red, :cuenta, :id, :dia, :alcance, :vistas, :guardados, :compartidos, :comentarios,"
                + " :reacciones, :segundos, :salida, :t)")
                .param("red", red).param("cuenta", cuentaId).param("id", p.id()).param("dia", dia)
                .param("alcance", c.alcance(), Types.BIGINT).param("vistas", c.vistas(), Types.BIGINT)
                .param("guardados", c.guardados(), Types.BIGINT).param("compartidos", c.compartidos(), Types.BIGINT)
                .param("comentarios", c.comentarios(), Types.BIGINT).param("reacciones", c.reacciones(), Types.BIGINT)
                .param("segundos", c.segundosVistos(), Types.DOUBLE).param("salida", c.salida3s(), Types.DOUBLE)
                .param("t", t).update();
    }

    @Override
    public void registrarFallo(CuentaDeContenido cuenta, String motivo, Instant ahora) {
        Timestamp t = Timestamp.from(ahora);
        int cambiadas = jdbc.sql("update crm.analisis_cuenta set nombre = :nombre, ultimo_fallo_en = :t, ultimo_fallo_motivo = :motivo"
                + " where red = :red and cuenta_id = :id")
                .param("nombre", cuenta.nombre()).param("t", t).param("motivo", motivo)
                .param("red", cuenta.red().name()).param("id", cuenta.id()).update();
        if (cambiadas == 0) {
            jdbc.sql("insert into crm.analisis_cuenta (red, cuenta_id, nombre, ultimo_fallo_en, ultimo_fallo_motivo)"
                    + " values (:red, :id, :nombre, :t, :motivo)")
                    .param("red", cuenta.red().name()).param("id", cuenta.id()).param("nombre", cuenta.nombre())
                    .param("t", t).param("motivo", motivo).update();
        }
    }

    @Override
    public boolean leidaDesde(Red red, String cuentaId, Instant desde) {
        return jdbc.sql("select count(*) from crm.analisis_cuenta where red = :red and cuenta_id = :id"
                + " and ultima_completa_en >= :desde")
                .param("red", red.name()).param("id", cuentaId).param("desde", Timestamp.from(desde))
                .query(Long.class).single() > 0;
    }

    // ------------------------------------------------------------------ lo que lee la pantalla

    private static final String CUENTAS = """
            select c.red, c.cuenta_id, c.nombre, c.ultima_completa_en, c.ultimo_fallo_en, c.ultimo_fallo_motivo,
                   (select f.seguidores from crm.analisis_foto_cuenta f where f.red = c.red and f.cuenta_id = c.cuenta_id
                       and f.dia = (select max(x.dia) from crm.analisis_foto_cuenta x where x.red = c.red
                           and x.cuenta_id = c.cuenta_id)) as seguidores,
                   m.id as marca_id, m.nombre as marca_nombre
            from crm.analisis_cuenta c
            left join crm.red_cuenta rc on rc.red = c.red and rc.id_externo = c.cuenta_id and rc.tombstone = false
            left join crm.marca m on m.id = rc.marca_id
            """;

    @Override
    public List<CuentaGuardada> cuentas(UUID marcaId) {
        String filtro = marcaId == null ? "" : " where m.id = :marca";
        var consulta = jdbc.sql(CUENTAS + filtro + " order by c.red, c.nombre");
        if (marcaId != null) consulta = consulta.param("marca", marcaId);
        return consulta.query((rs, n) -> cuenta(rs)).list();
    }

    @Override
    public Optional<CuentaGuardada> cuenta(Red red, String cuentaId) {
        return jdbc.sql(CUENTAS + " where c.red = :red and c.cuenta_id = :id")
                .param("red", red.name()).param("id", cuentaId).query((rs, n) -> cuenta(rs)).optional();
    }

    private static CuentaGuardada cuenta(ResultSet rs) throws SQLException {
        long seguidores = rs.getLong("seguidores");
        Long segs = rs.wasNull() ? null : seguidores;
        return new CuentaGuardada(Red.valueOf(rs.getString("red")), rs.getString("cuenta_id"), rs.getString("nombre"), segs,
                rs.getObject("marca_id", UUID.class), rs.getString("marca_nombre"),
                JdbcFechas.instante(rs, "ultima_completa_en"), JdbcFechas.instante(rs, "ultimo_fallo_en"),
                rs.getString("ultimo_fallo_motivo"));
    }

    @Override
    public List<Publicacion> publicaciones(Red red, String cuentaId) {
        return jdbc.sql("""
                select p.publicacion_id, p.tipo, p.publicada_en, p.texto, p.enlace, p.imagen_url,
                       case when c.ultima_completa_en is not null and p.visto_en < c.ultima_completa_en then true else false end as ya_no_esta,
                       f.alcance, f.vistas, f.guardados, f.compartidos, f.comentarios, f.reacciones, f.segundos_vistos, f.salida_3s
                from crm.analisis_publicacion p
                join crm.analisis_cuenta c on c.red = p.red and c.cuenta_id = p.cuenta_id
                left join crm.analisis_foto_publicacion f on f.red = p.red and f.cuenta_id = p.cuenta_id
                    and f.publicacion_id = p.publicacion_id
                    and f.dia = (select max(x.dia) from crm.analisis_foto_publicacion x where x.red = p.red
                        and x.cuenta_id = p.cuenta_id and x.publicacion_id = p.publicacion_id)
                where p.red = :red and p.cuenta_id = :id
                order by p.publicada_en desc, p.publicacion_id
                """).param("red", red.name()).param("id", cuentaId).query((rs, n) -> publicacion(rs)).list();
    }

    private static Publicacion publicacion(ResultSet rs) throws SQLException {
        Cifras cifras = new Cifras(largo(rs, "alcance"), largo(rs, "vistas"), largo(rs, "guardados"),
                largo(rs, "compartidos"), largo(rs, "comentarios"), largo(rs, "reacciones"),
                doble(rs, "segundos_vistos"), doble(rs, "salida_3s"));
        return new Publicacion(rs.getString("publicacion_id"), TipoDePublicacion.valueOf(rs.getString("tipo")),
                JdbcFechas.instante(rs, "publicada_en"), rs.getString("texto"), rs.getString("enlace"),
                rs.getString("imagen_url"), cifras, rs.getBoolean("ya_no_esta"));
    }

    /** Nulo si la base tiene NULL: nunca el 0 que devuelve {@code getLong}. */
    private static Long largo(ResultSet rs, String columna) throws SQLException {
        long v = rs.getLong(columna);
        return rs.wasNull() ? null : v;
    }

    private static Double doble(ResultSet rs, String columna) throws SQLException {
        double v = rs.getDouble(columna);
        return rs.wasNull() ? null : v;
    }
}
