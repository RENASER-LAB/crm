package com.renaser.crm.renaser_crm.shared.audit;

import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Único camino para escribir en {@code auditoria}.
 *
 * <ul>
 *   <li>{@code registrar*} se une a la transacción en curso: la transición de estado y su fila de
 *       auditoría son atómicas.</li>
 *   <li>{@code registrarSiempre*} abre transacción propia: un rechazo queda auditado aunque el
 *       llamador termine haciendo rollback.</li>
 * </ul>
 */
@Service
public class AuditoriaService {

    private final AuditoriaRepository repositorio;
    private final Clock reloj;

    public AuditoriaService(AuditoriaRepository repositorio, Clock reloj) {
        this.repositorio = repositorio;
        this.reloj = reloj;
    }

    @Transactional
    public void registrar(String actor, String accion, String entidad, UUID entidadId,
                          String motivo, String detalle) {
        guardar(actor, accion, entidad, entidadId, null, motivo, detalle);
    }

    @Transactional
    public void registrarConClave(String actor, String accion, String entidad, UUID entidadId,
                                  String clave, String motivo, String detalle) {
        guardar(actor, accion, entidad, entidadId, clave, motivo, detalle);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarSiempre(String actor, String accion, String entidad, UUID entidadId,
                                 String motivo, String detalle) {
        guardar(actor, accion, entidad, entidadId, null, motivo, detalle);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrarSiempreConClave(String actor, String accion, String entidad,
                                         UUID entidadId, String clave, String motivo,
                                         String detalle) {
        guardar(actor, accion, entidad, entidadId, clave, motivo, detalle);
    }

    /** Si ya hay una fila de esa acción sobre esa entidad con ese motivo (p. ej. «esta orden la anuló esta captura»). */
    @Transactional(readOnly = true)
    public boolean existe(String accion, String entidad, UUID entidadId, String motivo) {
        return repositorio.findByEntidadAndEntidadIdOrderByOcurridoEnDesc(entidad, entidadId).stream()
                .anyMatch(a -> accion.equals(a.getAccion()) && motivo.equals(a.getMotivo()));
    }

    private void guardar(String actor, String accion, String entidad, UUID entidadId, String clave,
                         String motivo, String detalle) {
        repositorio.save(new Auditoria(UUID.randomUUID(), reloj.instant(), actor, accion, entidad,
                entidadId, clave, motivo, detalle));
    }
}
