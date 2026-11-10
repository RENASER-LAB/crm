package com.renaser.crm.renaser_crm.seguimiento.aplicacion;

import com.renaser.crm.renaser_crm.seguimiento.aplicacion.RepositorioDeSeguimiento.Caso;
import com.renaser.crm.renaser_crm.seguimiento.dominio.EstadoCaso;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tomar, soltar y descartar un caso (spec 031, FR-011 y D-07). Tomar lo deja a nombre de quien lo tomó para que dos
 * personas no le escriban a la misma; solo quien lo tomó (o nadie) puede soltarlo, descartarlo o aprobarlo.
 */
@Service
public class GestionarCaso {

    private final RepositorioDeSeguimiento repositorio;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public GestionarCaso(RepositorioDeSeguimiento repositorio, AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional
    public void tomar(UUID interesadoId, String actor) {
        Caso c = cargar(interesadoId);
        cerrado(c);
        if (c.tomadoPor() != null && !c.tomadoPor().equals(actor)) {
            throw otraPersona();
        }
        Instant ahora = reloj.instant();
        guardar(c, actor, ahora, ahora);
        auditoria.registrar(actor, Acciones.SEGUIMIENTO_TOMADO, "INTERESADO", interesadoId, "TOMADO", "{}");
    }

    @Transactional
    public void soltar(UUID interesadoId, String actor) {
        Caso c = cargar(interesadoId);
        if (c.tomadoPor() != null && !c.tomadoPor().equals(actor)) {
            throw otraPersona();
        }
        guardar(c, null, null, reloj.instant());
        auditoria.registrar(actor, Acciones.SEGUIMIENTO_SOLTADO, "INTERESADO", interesadoId, "SOLTADO", "{}");
    }

    @Transactional
    public void descartar(UUID interesadoId, String motivo, String actor) {
        Caso c = cargar(interesadoId);
        cerrado(c);
        if (c.tomadoPor() != null && !c.tomadoPor().equals(actor)) {
            throw otraPersona();
        }
        Instant ahora = reloj.instant();
        Caso n = c.con(EstadoCaso.DESCARTADO);
        repositorio.guardarCaso(new Caso(n.interesadoId(), n.estado(), n.borrador(), n.modalidad(), n.verificarPago(),
                n.eventoOfrecidoId(), n.validacion(), n.regla(), n.detalle(), n.motivoBloqueo(), n.tomadoPor(), n.tomadoEn(),
                actor, ahora, n.textoFinal(), n.huellaAprobada(), n.envioResultado(), motivo == null || motivo.isBlank() ? null
                        : motivo.strip(), n.envioEn(), n.envioId(), null, n.analizadoEn()), ahora);
        auditoria.registrar(actor, Acciones.SEGUIMIENTO_DECISION, "INTERESADO", interesadoId, "DESCARTADA", "{}");
    }

    Caso cargar(UUID interesadoId) {
        return repositorio.caso(interesadoId).orElseThrow(
                () -> new RechazoConCodigoException(404, "caso_no_existe", "No existe ese caso de seguimiento."));
    }

    static void cerrado(Caso c) {
        if (c.estado() == EstadoCaso.BLOQUEADO) {
            throw new RechazoConCodigoException(409, "caso_bloqueado", "Este caso está bloqueado: no se le escribe a esta persona.");
        }
        if (c.estado() == EstadoCaso.ENVIADO) {
            throw new RechazoConCodigoException(409, "caso_cerrado", "A esta persona ya se le envió el seguimiento.");
        }
    }

    static RechazoConCodigoException otraPersona() {
        return new RechazoConCodigoException(409, "caso_tomado_por_otra_persona",
                "Otra persona del equipo ya tomó este caso. Pídele que lo suelte.");
    }

    private void guardar(Caso c, String por, Instant en, Instant ahora) {
        repositorio.guardarCaso(new Caso(c.interesadoId(), c.estado(), c.borrador(), c.modalidad(), c.verificarPago(),
                c.eventoOfrecidoId(), c.validacion(), c.regla(), c.detalle(), c.motivoBloqueo(), por, en, c.decididoPor(),
                c.decididoEn(), c.textoFinal(), c.huellaAprobada(), c.envioResultado(), c.envioMotivo(), c.envioEn(),
                c.envioId(), c.analisisPedidoEn(), c.analizadoEn()), ahora);
    }
}
