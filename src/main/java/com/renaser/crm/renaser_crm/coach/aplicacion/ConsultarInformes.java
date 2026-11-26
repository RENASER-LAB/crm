package com.renaser.crm.renaser_crm.coach.aplicacion;

import com.renaser.crm.renaser_crm.coach.dominio.Informe;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lista y detalle de los informes (spec 043, FR-23) y los dos interruptores por marca (FR-06, FR-22). Abrir un informe lo marca como visto. */
@Service
public class ConsultarInformes {

    public record Vista(Informe informe, String marcaNombre, boolean nuevo) {
    }

    private final RepositorioDelCoach repositorio;
    private final ConsultaDeMarcas marcas;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    ConsultarInformes(RepositorioDelCoach repositorio, ConsultaDeMarcas marcas, AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.marcas = marcas;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional(readOnly = true)
    public List<Vista> listar(UUID marcaId, int limite) {
        var informes = repositorio.informes(marcaId, Math.max(1, Math.min(limite, 100)));
        var ids = informes.stream().map(Informe::id).toList();
        var nuevos = repositorio.sinVer(ids);
        var nombres = repositorio.nombresDeMarcas(informes.stream().map(Informe::marcaId).collect(Collectors.toSet()));
        return informes.stream().map(i -> new Vista(i, nombres.getOrDefault(i.marcaId(), ""), nuevos.contains(i.id()))).toList();
    }

    /** El detalle marca el informe como visto: la respuesta trae {@code nuevo=false}. */
    @Transactional
    public Vista ver(UUID id) {
        Informe i = repositorio.informe(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe ese informe."));
        repositorio.marcarVisto(id, reloj.instant());
        return new Vista(i, repositorio.nombresDeMarcas(List.of(i.marcaId())).getOrDefault(i.marcaId(), ""), false);
    }

    public Vista vista(Informe i) {
        return new Vista(i, repositorio.nombresDeMarcas(List.of(i.marcaId())).getOrDefault(i.marcaId(), ""), repositorio.sinVer(List.of(i.id())).contains(i.id()));
    }

    @Transactional(readOnly = true)
    public RepositorioDelCoach.Interruptores interruptores(UUID marcaId) {
        existente(marcaId);
        return repositorio.interruptores(marcaId);
    }

    @Transactional
    public RepositorioDelCoach.Interruptores guardarInterruptores(UUID marcaId, boolean califica, boolean informe, String actor) {
        existente(marcaId);
        var valores = new RepositorioDelCoach.Interruptores(califica, informe);
        repositorio.guardarInterruptores(marcaId, valores, actor, reloj.instant());
        auditoria.registrar(actor, Acciones.COACH_INTERRUPTORES, "marca", marcaId, null, "marca=" + marcaId + "; califica=" + califica + "; informe=" + informe);
        return valores;
    }

    private void existente(UUID marcaId) {
        marcas.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
    }
}
