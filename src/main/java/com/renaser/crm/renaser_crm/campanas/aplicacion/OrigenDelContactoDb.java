package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link OrigenDelContacto} sobre la base: de dónde viene quien escribe al bot (FR-026), para
 * llevarlo por la ruta de su campaña.
 *
 * <p>Busca en este orden y corta en la primera que encuentra:
 * <ol>
 *   <li><b>CODIGO</b>: el {@code (c:…)} del mensaje, de variante o de campaña (el mismo espacio de
 *       códigos). Una variante archivada sigue valiendo: nunca se pierde un contacto;</li>
 *   <li><b>ATRIBUCION</b>: su registro atribuido más reciente ({@code campana_atribucion});</li>
 *   <li><b>REGISTRO</b>: su inscripción en un evento que todavía no pasó (sin campaña);</li>
 *   <li><b>INTERESADO</b>: escribió antes con el enlace de una campaña y aún no se inscribió;</li>
 *   <li><b>RECORRIDO</b>: anduvo por la ruta de una campaña en las últimas 24 h.</li>
 * </ol>
 *
 * <p><b>Solo lectura y barato</b>: hasta cinco consultas indexadas por teléfono o código, por
 * {@code JdbcClient} porque cruzan tablas de varios módulos (asistente, interesado, bot_recorrido)
 * que {@code campanas} solo lee. Con {@code renaser.campanas.bot=false} no consulta nada: el bot es
 * el de siempre. Nunca lanza: quien llama está contestando a una persona, y un origen que no se
 * pudo leer es un origen que no se sabe.
 */
@Component
public class OrigenDelContactoDb implements OrigenDelContacto {

    private static final Logger log = LoggerFactory.getLogger(OrigenDelContactoDb.class);

    /** El rastro de un recorrido vale lo que la ventana de WhatsApp. */
    static final Duration VENTANA_RECORRIDO = Duration.ofHours(24);

    /** Columnas comunes: la campaña (y su evento, día y ruta) a la que se llega por un {@code join}. */
    private static final String CAMPANA = "c.id as campana_id, c.evento_id, c.dia_evento_id, c.ruta_activa";

    private final JdbcClient jdbc;
    private final CampanasProperties propiedades;
    private final TelefonoNormalizador normalizador;
    private final Clock reloj;
    private final ZoneId zona;

    public OrigenDelContactoDb(JdbcClient jdbc, CampanasProperties propiedades, TelefonoNormalizador normalizador,
                               Clock reloj, ZoneId zona) {
        this.jdbc = jdbc;
        this.propiedades = propiedades;
        this.normalizador = normalizador;
        this.reloj = reloj;
        this.zona = zona;
    }

    @Override
    public Optional<Origen> resolver(String telefono, String texto) {
        if (!propiedades.bot()) {
            return Optional.empty();
        }
        try {
            Optional<String> codigo = OrigenDelContacto.codigoEn(texto);
            if (codigo.isPresent()) {
                Optional<Origen> porCodigo = porCodigo(codigo.get());
                if (porCodigo.isPresent()) {
                    return porCodigo;
                }
                // Código desconocido: como si no lo trajera (FR-026). Se sigue por el teléfono.
                log.info("campanas.origen.codigo_desconocido codigo={}", codigo.get());
            }
            Optional<String> normalizado = normalizar(telefono);
            if (normalizado.isEmpty()) {
                return Optional.empty();
            }
            String t = normalizado.get();
            return atribucion(t)
                    .or(() -> registro(t))
                    .or(() -> interesado(t))
                    .or(() -> recorrido(t));
        } catch (RuntimeException e) {
            log.warn("campanas.origen.fallo telefono={} detalle={}", Telefonos.enmascarar(telefono), e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public Optional<Origen> resolverEnEvento(String telefono, UUID eventoId) {
        if (!propiedades.bot() || eventoId == null) {
            return Optional.empty();
        }
        try {
            Optional<String> normalizado = normalizar(telefono);
            if (normalizado.isEmpty()) {
                return Optional.empty();
            }
            String t = normalizado.get();
            return atribucion(t, eventoId)
                    .or(() -> interesado(t, eventoId))
                    .or(() -> recorrido(t, eventoId));
        } catch (RuntimeException e) {
            log.warn("campanas.origen.fallo telefono={} detalle={}", Telefonos.enmascarar(telefono), e.getMessage());
            return Optional.empty();
        }
    }

    // ------------------------------------------------------------------ cada fuente

    private Optional<Origen> porCodigo(String codigo) {
        Optional<Origen> variante = jdbc.sql("select v.id as variante_id, " + CAMPANA + """
                         from crm.campana_variante v join crm.campana c on c.id = v.campana_id
                        where v.codigo = ?""")
                .param(codigo)
                .query((rs, i) -> origen(rs, true, Fuente.CODIGO))
                .optional();
        if (variante.isPresent()) {
            return variante;
        }
        return jdbc.sql("select " + CAMPANA + " from crm.campana c where c.codigo = ?")
                .param(codigo)
                .query((rs, i) -> origen(rs, false, Fuente.CODIGO))
                .optional();
    }

    private Optional<Origen> atribucion(String telefono) {
        return atribucion(telefono, null);
    }

    /** {@code eventoId} null = de cualquier evento. */
    private Optional<Origen> atribucion(String telefono, UUID eventoId) {
        return primera(jdbc.sql("select a.variante_id, " + CAMPANA + """
                         from crm.campana_atribucion a
                         join crm.asistente s on s.id = a.asistente_id
                         join crm.campana c on c.id = a.campana_id
                        where s.telefono_normalizado = :t and s.estado <> 'BAJA'
                          and (cast(:evento as uuid) is null or c.evento_id = :evento)
                        order by a.creado_en desc
                        limit 1""")
                .param("t", telefono).param("evento", eventoId)
                .query((rs, i) -> origen(rs, true, Fuente.ATRIBUCION))
                .list());
    }

    /** Inscrito en un evento con algún día de hoy en adelante: el más cercano. Sin campaña. */
    private Optional<Origen> registro(String telefono) {
        LocalDate hoy = LocalDate.now(reloj.withZone(zona));
        return primera(jdbc.sql("""
                        select s.evento_id
                          from crm.asistente s join crm.dia_evento d on d.evento_id = s.evento_id
                         where s.telefono_normalizado = ? and s.estado <> 'BAJA' and d.fecha >= ?
                         order by d.fecha asc
                         limit 1""")
                .params(telefono, hoy)
                .query((rs, i) -> new Origen(rs.getObject("evento_id", UUID.class), null, null, null, false,
                        Fuente.REGISTRO))
                .list());
    }

    private Optional<Origen> interesado(String telefono) {
        return interesado(telefono, null);
    }

    private Optional<Origen> interesado(String telefono, UUID eventoId) {
        return primera(jdbc.sql("select i.variante_id, " + CAMPANA + """
                         from crm.interesado i join crm.campana c on c.id = i.campana_id
                        where i.telefono_normalizado = :t and i.campana_id is not null
                          and (cast(:evento as uuid) is null or c.evento_id = :evento)
                        order by i.ultimo_contacto desc
                        limit 1""")
                .param("t", telefono).param("evento", eventoId)
                .query((rs, i) -> origen(rs, true, Fuente.INTERESADO))
                .list());
    }

    private Optional<Origen> recorrido(String telefono) {
        return recorrido(telefono, null);
    }

    private Optional<Origen> recorrido(String telefono, UUID eventoId) {
        Timestamp desde = Timestamp.from(reloj.instant().minus(VENTANA_RECORRIDO));
        return primera(jdbc.sql("select r.variante_id, " + CAMPANA + """
                         from crm.bot_recorrido r join crm.campana c on c.id = r.campana_id
                        where r.telefono_normalizado = :t and r.campana_id is not null and r.creado_en >= :desde
                          and (cast(:evento as uuid) is null or c.evento_id = :evento)
                        order by r.creado_en desc
                        limit 1""")
                .param("t", telefono).param("desde", desde).param("evento", eventoId)
                .query((rs, i) -> origen(rs, true, Fuente.RECORRIDO))
                .list());
    }

    // ------------------------------------------------------------------ apoyo

    private static Origen origen(java.sql.ResultSet rs, boolean conVariante, Fuente fuente) throws java.sql.SQLException {
        return new Origen(rs.getObject("evento_id", UUID.class), rs.getObject("campana_id", UUID.class),
                conVariante ? rs.getObject("variante_id", UUID.class) : null,
                rs.getObject("dia_evento_id", UUID.class), rs.getBoolean("ruta_activa"), fuente);
    }

    private static Optional<Origen> primera(java.util.List<Origen> filas) {
        return filas.stream().findFirst();
    }

    /**
     * {@code bot_recorrido} guarda el teléfono tal como llega en el mensaje y las demás tablas el
     * normalizado; los dos son E.164, así que normalizar lo que llega basta para todas.
     */
    private Optional<String> normalizar(String telefono) {
        try {
            return Optional.of(normalizador.normalizar(telefono));
        } catch (TelefonoInvalidoException e) {
            return Optional.empty();
        }
    }
}
