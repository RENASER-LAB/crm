package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Los números de WhatsApp que atienden cada evento (spec 025, {@code crm.evento_numero}). Los números son del bot; aquí
 * solo se guarda cuáles elige el evento y, en orden, con una copia del nombre y del número visible para armar los
 * enlaces (landing, flyer, botón de redes) sin llamar al bot. El de {@code orden 0} es el de los enlaces y el de las
 * inscripciones por la landing.
 *
 * <p>Un evento sin filas es un evento del principal: así quedan todos los que existían antes.
 *
 * <p>Se guarda en dos pasos para que un id equivocado no deje un evento a medias: primero {@link #resolver} (que
 * habla con el bot y rechaza lo que no vale), después {@link #guardar} dentro de la transacción de quien crea o edita.
 */
@Service
public class NumerosDeEvento {

    private static final String ACTOR = "consola";

    /** Un número elegido por un evento, con la copia de su nombre y de su número visible. */
    public record Elegido(UUID cuentaId, String nombre, String numeroVisible) {
    }

    private final JdbcClient jdbc;
    private final AuditoriaService auditoria;
    private final ObjectProvider<NumerosWhatsApp> bot;

    public NumerosDeEvento(JdbcClient jdbc, AuditoriaService auditoria, ObjectProvider<NumerosWhatsApp> bot) {
        this.jdbc = jdbc;
        this.auditoria = auditoria;
        this.bot = bot;
    }

    /** Los números del evento, en su orden. Vacío = el evento es del principal. */
    @Transactional(readOnly = true)
    public List<Elegido> de(UUID eventoId) {
        return jdbc.sql("select cuenta_id, nombre, numero_visible from crm.evento_numero where evento_id = :e order by orden")
                .param("e", eventoId)
                .query((rs, i) -> new Elegido(rs.getObject("cuenta_id", UUID.class), rs.getString("nombre"),
                        rs.getString("numero_visible")))
                .list();
    }

    /**
     * Los números que se proponen al crear un evento de esa marca (spec 029, regla 6): los que la marca tiene asignados
     * ({@code crm.cuenta_marca}) y que el bot conoce y tienen número visible, en el orden en que se le asignaron. Vacío
     * si la marca no tiene ninguno (o el bot no contesta): el evento queda con el principal, como siempre.
     */
    @Transactional(readOnly = true)
    public List<Elegido> propuestosDeMarca(UUID marcaId) {
        List<UUID> asignados = jdbc.sql("select cuenta_id from crm.cuenta_marca where marca_id = :m order by asignada_en, cuenta_id")
                .param("m", marcaId).query(UUID.class).list();
        if (asignados.isEmpty()) {
            return List.of();
        }
        NumerosWhatsApp puerto = bot.getIfAvailable();
        if (puerto == null) {
            return List.of();
        }
        List<NumerosWhatsApp.Numero> conocidos;
        try {
            conocidos = puerto.disponibles();
        } catch (NumerosWhatsApp.NoDisponible e) {
            return List.of();
        }
        Map<UUID, NumerosWhatsApp.Numero> porId = conocidos.stream()
                .collect(Collectors.toMap(NumerosWhatsApp.Numero::cuentaId, Function.identity(), (a, b) -> a));
        List<Elegido> propuestos = new ArrayList<>();
        for (UUID id : asignados) {
            NumerosWhatsApp.Numero n = porId.get(id);
            if (n != null && n.numeroVisible() != null && !n.numeroVisible().isBlank()) {
                propuestos.add(new Elegido(id, n.nombre() == null || n.nombre().isBlank() ? n.numeroVisible() : n.nombre(),
                        n.numeroVisible()));
            }
        }
        return propuestos;
    }

    /**
     * Comprueba la lista pedida contra los números que el bot tiene y devuelve cada uno con su nombre y su número.
     *
     * @throws RechazoConCodigoException 400 {@code evento_sin_numeros} si viene vacía; 422 {@code numero_desconocido}
     *                                   si alguno no existe en el bot (o aún no tiene número visible); 503
     *                                   {@code bot_no_disponible} si el bot no contesta
     */
    public List<Elegido> resolver(List<UUID> pedidos) {
        if (pedidos == null || pedidos.isEmpty()) {
            throw new RechazoConCodigoException(400, "evento_sin_numeros",
                    "Un evento necesita al menos un número de WhatsApp que lo atienda.");
        }
        Set<UUID> ordenados = new LinkedHashSet<>(pedidos);
        NumerosWhatsApp puerto = bot.getIfAvailable();
        List<NumerosWhatsApp.Numero> conocidos;
        try {
            conocidos = puerto == null ? List.of() : puerto.disponibles();
        } catch (NumerosWhatsApp.NoDisponible e) {
            throw new RechazoConCodigoException(503, "bot_no_disponible",
                    "No hay conexión con el bot para comprobar los números. Vuelve a intentarlo en un momento.");
        }
        Map<UUID, NumerosWhatsApp.Numero> porId = conocidos.stream()
                .collect(Collectors.toMap(NumerosWhatsApp.Numero::cuentaId, Function.identity(), (a, b) -> a));
        List<Elegido> resultado = new ArrayList<>();
        for (UUID id : ordenados) {
            NumerosWhatsApp.Numero n = porId.get(id);
            if (n == null || n.numeroVisible() == null || n.numeroVisible().isBlank()) {
                throw new RechazoConCodigoException(422, "numero_desconocido",
                        "Ese número de WhatsApp no existe o todavía no está conectado: " + id);
            }
            resultado.add(new Elegido(id, n.nombre() == null || n.nombre().isBlank() ? n.numeroVisible() : n.nombre(),
                    n.numeroVisible()));
        }
        return resultado;
    }

    /**
     * Reemplaza los números del evento por los ya resueltos, en ese orden. Sin cambios no escribe ni audita. La
     * publicación hacia el bot se entera sola: los números viajan en el contenido del evento.
     */
    @Transactional
    public void guardar(UUID eventoId, List<Elegido> nuevos) {
        List<Elegido> actuales = de(eventoId);
        if (actuales.equals(nuevos)) {
            return;
        }
        jdbc.sql("delete from crm.evento_numero where evento_id = :e").param("e", eventoId).update();
        int orden = 0;
        for (Elegido n : nuevos) {
            jdbc.sql("""
                    insert into crm.evento_numero (evento_id, cuenta_id, numero_visible, nombre, orden)
                    values (:e, :c, :numero, :nombre, :orden)
                    """).param("e", eventoId).param("c", n.cuentaId()).param("numero", n.numeroVisible())
                    .param("nombre", n.nombre()).param("orden", orden++).update();
        }
        auditoria.registrar(ACTOR, Acciones.EVENTO_NUMEROS_CAMBIADOS, "EVENTO", eventoId, null,
                "{\"evento_id\":\"" + eventoId + "\",\"antes\":" + ids(actuales) + ",\"despues\":" + ids(nuevos) + "}");
    }

    private static String ids(List<Elegido> lista) {
        return lista.stream().map(n -> "\"" + n.cuentaId() + "\"").collect(Collectors.joining(",", "[", "]"));
    }
}
