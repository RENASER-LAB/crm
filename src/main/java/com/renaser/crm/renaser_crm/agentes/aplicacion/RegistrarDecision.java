package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.agentes.dominio.Huella;
import com.renaser.crm.renaser_crm.agentes.dominio.ResultadoValidacion;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Quien responde por el reporte lo da por bueno o lo descarta (spec 028, regla 7). Deja la decisión con la huella del texto
 * final y su fila de auditoría. Un texto {@code BLOQUEADO} solo se puede descartar.
 */
@Service
public class RegistrarDecision {

    public static final String APROBADA = "APROBADA";
    public static final String DESCARTADA = "DESCARTADA";
    /** Quien decide cuando el Validador dejó el texto {@code AUTOMATICO}. */
    public static final String SISTEMA = "SISTEMA";

    private final RepositorioDeAgentes repositorio;
    private final Bitacora bitacora;
    private final Clock reloj;

    public RegistrarDecision(RepositorioDeAgentes repositorio, Bitacora bitacora, Clock reloj) {
        this.repositorio = repositorio;
        this.bitacora = bitacora;
        this.reloj = reloj;
    }

    /** @param accion {@link #APROBADA} o {@link #DESCARTADA} */
    @Transactional
    public ReporteVista registrar(UUID tareaId, String accion, String quien) {
        if (!APROBADA.equals(accion) && !DESCARTADA.equals(accion)) {
            throw new IllegalArgumentException("La acción debe ser APROBADA o DESCARTADA.");
        }
        ReporteVista reporte = repositorio.reporte(tareaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el reporte " + tareaId));
        ReporteVista.PropuestaVista propuesta = reporte.propuesta();
        if (propuesta == null) {
            throw new OperacionNoPermitidaException("El reporte todavía no tiene un texto que decidir.");
        }
        if (APROBADA.equals(accion) && propuesta.validacion() != null
                && propuesta.validacion().resultado() == ResultadoValidacion.BLOQUEADO) {
            throw new OperacionNoPermitidaException("El Validador bloqueó este texto: solo se puede descartar.");
        }
        registrarDe(propuesta.id(), propuesta.tareaId(), propuesta.texto(), accion, quien);
        return repositorio.reporte(tareaId).orElseThrow();
    }

    /** Lo usa también {@link ProcesarTareas} cuando el Validador deja el texto {@code AUTOMATICO}. */
    void registrarDe(UUID propuestaId, UUID tareaId, String texto, String accion, String quien) {
        repositorio.guardarDecision(UUID.randomUUID(), propuestaId, quien, accion, texto, Huella.sha256(texto),
                reloj.instant());
        bitacora.decision(quien, tareaId, propuestaId, accion);
    }
}
