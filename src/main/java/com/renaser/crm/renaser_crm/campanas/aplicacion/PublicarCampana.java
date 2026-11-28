package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.attendee.GestionEventos;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CondicionesCampana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.recorridos.RecorridosCampana;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * «Aprobar y publicar» de la lista (specs/011, historia 3, FR-017): con todas las piezas listas, publica el
 * evento y enciende la inscripción por WhatsApp si la campaña es gratis, sin volver a la pantalla del evento.
 * Una campaña de pago nunca la enciende: se inscriben pagando por su enlace. «No publicar todavía» deja todo
 * listo y nada visible. Si la campaña tiene conversación propia con cambios, se publica con la misma clave
 * (specs/012); si esa conversación no está lista, 409 {@code conversacion_incompleta} y no se publica nada.
 *
 * <p>Idempotente por {@code Idempotency-Key} (queda en la auditoría con la acción): un reintento no vuelve a
 * publicar ni a auditar. 409 {@code faltan_piezas} con las claves que faltan.
 */
@Service
public class PublicarCampana {

    static final String ACTOR = GestionCampanas.ACTOR;
    public static final String PUBLICADA = "CAMPANA_PUBLICADA";
    public static final String PREPARADA = "CAMPANA_PREPARADA_SIN_PUBLICAR";

    private final Preparacion preparacion;
    private final CampanaRepository campanas;
    private final GestionEventos gestionEventos;
    private final AuditoriaService auditoria;
    private final JdbcClient jdbc;
    private final EventosDeCampanas eventos;
    private final RecorridosCampana recorridos;

    public PublicarCampana(Preparacion preparacion, CampanaRepository campanas, GestionEventos gestionEventos,
                           AuditoriaService auditoria, JdbcClient jdbc, EventosDeCampanas eventos,
                           RecorridosCampana recorridos) {
        this.eventos = eventos;
        this.recorridos = recorridos;
        this.preparacion = preparacion;
        this.campanas = campanas;
        this.gestionEventos = gestionEventos;
        this.auditoria = auditoria;
        this.jdbc = jdbc;
    }

    @Transactional
    public Preparacion.Vista publicar(UUID campanaId, UUID clave, boolean publicarAhora) {
        if (clave == null) {
            throw new IllegalArgumentException("Falta la cabecera Idempotency-Key");
        }
        Campana campana = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        if (campana.esPlaybook()) { // spec 039, FR-15: el modelo de un playbook se edita pero nunca se publica
            throw new ConflictoException("campana_de_fabrica",
                    "Esta es la campaña modelo de un playbook de fábrica: se edita, pero no se publica.");
        }
        boolean repetida = !jdbc.sql("select id from crm.auditoria where accion in (:acciones) and clave = :k"
                        + " and entidad_id = :c")
                .param("acciones", List.of(PUBLICADA, PREPARADA)).param("k", clave.toString()).param("c", campanaId)
                .query(UUID.class).list().isEmpty();
        if (repetida) {
            return preparacion.de(campanaId);
        }
        Preparacion.Vista vista = preparacion.de(campanaId);
        if (!vista.lista()) {
            String faltan = vista.piezas().stream()
                    .filter(p -> vista.pendientes().contains(p.clave()))
                    .map(Preparacion.Pieza::titulo).collect(Collectors.joining(", "));
            throw new ConflictoException("faltan_piezas", "Todavía falta: " + faltan + ".",
                    Map.of("pendientes", vista.pendientes()));
        }
        if (publicarAhora) {
            RecorridosCampana.Validacion conversacion = recorridos.validacion(campanaId);
            if (!conversacion.lista()) {
                throw new ConflictoException("conversacion_incompleta",
                        "La conversación del bot todavía no está lista: " + conversacion.faltas().size()
                                + " cosa(s) por arreglar.",
                        Map.of("faltas", conversacion.faltas()));
            }
            gestionEventos.publicar(campana.getEventoId(), inscripcionWhatsapp(campana));
            auditoria.registrarConClave(ACTOR, PUBLICADA, "CAMPANA", campanaId, clave.toString(),
                    campana.dePago() ? "PAGO" : "GRATIS", null);
            // spec 012: si la campaña tiene conversación propia con cambios, se publica con la misma clave.
            recorridos.publicarBorradorSiHayCambios(campanaId, clave.toString());
        } else {
            auditoria.registrarConClave(ACTOR, PREPARADA, "CAMPANA", campanaId, clave.toString(), null, null);
        }
        return preparacion.de(campanaId);
    }

    /**
     * Gratis o de pago con cobro del CRM (specs/018): encendida; con el CRM el bot inscribe y entrega el código de
     * pago, y sin pago no hay entrada (R0). De pago con enlace de afuera: apagada, salvo que otra campaña gratis y
     * activa del mismo evento ya la use (la inscripción por WhatsApp es del evento): entonces se queda como está.
     */
    private boolean inscripcionWhatsapp(Campana campana) {
        if (!campana.dePago() || cobraElCrm(campana)) {
            return true;
        }
        boolean otraGratis = campanas.findByEventoIdOrderByCreadoEnAsc(campana.getEventoId()).stream()
                .anyMatch(c -> !c.getId().equals(campana.getId()) && !c.archivada() && !c.dePago());
        return otraGratis && eventos.evento(campana.getEventoId()).isInscripcionWhatsapp();
    }

    private static boolean cobraElCrm(Campana campana) {
        return campana.getModoCobro() == CondicionesCampana.ModoCobro.CRM;
    }
}
