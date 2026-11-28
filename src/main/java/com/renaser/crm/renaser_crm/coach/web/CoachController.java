package com.renaser.crm.renaser_crm.coach.web;

import com.renaser.crm.renaser_crm.coach.aplicacion.ConsultarInformes;
import com.renaser.crm.renaser_crm.coach.aplicacion.DecidirCambios;
import com.renaser.crm.renaser_crm.coach.aplicacion.GenerarInforme;
import com.renaser.crm.renaser_crm.coach.dominio.Cambio;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * El coach en la consola (spec 043, C-08): informes con sus cambios, aprobar, descartar, revertir, regenerar y los interruptores por marca. Bajo
 * {@code /api/admin}, detrás de la clave del panel. Ver es de quien ve KPIs; decidir, de quien administra la marca (el aprobador queda con su nombre
 * cuando el panel lo manda en {@code X-Usuario}; si no, «CONSOLA»). La auditoría no lleva el texto de los cambios.
 */
@RestController
@RequestMapping("/api/admin")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class CoachController {

    private final ConsultarInformes informes;
    private final GenerarInforme generar;
    private final DecidirCambios cambios;

    public CoachController(ConsultarInformes informes, GenerarInforme generar, DecidirCambios cambios) {
        this.informes = informes;
        this.generar = generar;
        this.cambios = cambios;
    }

    public record CambioJson(UUID id, String tipo, String titulo, String antes, String despues, String cifra, String resultadoEsperado, String estado,
                             String validacion, String regla, String detalle, String aprobadoPor, Integer versionCreada, String revertidoPor) {
        static CambioJson de(Cambio c) {
            String estado = switch (c.estado()) {
                case PENDIENTE -> c.bloqueado() ? "BLOQUEADO" : "PROPUESTO";
                default -> c.estado().name();
            };
            String cifra = c.datoCifra() == null ? null : c.datoCifra() + " = " + (c.datoValor() == null ? "" : c.datoValor().stripTrailingZeros().toPlainString());
            return new CambioJson(c.id(), c.tipo(), c.titulo(), c.antes(), c.despues(), cifra, c.resultadoEsperado(), estado, c.validacion(), c.regla(),
                    c.detalle(), c.decididoPor(), c.versionCreada(), c.revertidoPor());
        }
    }

    public record InformeJson(UUID id, UUID marcaId, String marcaNombre, LocalDate semana, String estado, String motivo, String resumen, boolean nuevo,
                              List<CambioJson> cambios) {
        static InformeJson de(ConsultarInformes.Vista v) {
            var i = v.informe();
            return new InformeJson(i.id(), i.marcaId(), v.marcaNombre(), i.desde(), i.estado().name(), i.motivo(), i.resumen(), v.nuevo(),
                    i.cambios().stream().map(CambioJson::de).toList());
        }
    }

    public record ListaJson(List<InformeJson> items, int total) {
    }

    public record InterruptoresJson(boolean califica, boolean informe) {
    }

    private static String actor(HttpServletRequest r) {
        for (String cabecera : List.of("X-Usuario", "X-Remote-User")) {
            String v = r.getHeader(cabecera);
            if (v != null && !v.isBlank()) return v.strip().length() > 80 ? v.strip().substring(0, 80) : v.strip();
        }
        return "CONSOLA";
    }

    @GetMapping("/coach/informes")
    public ListaJson listar(@RequestParam(required = false) UUID marcaId, @RequestParam(defaultValue = "20") int limit) {
        var items = informes.listar(marcaId, limit).stream().map(InformeJson::de).toList();
        return new ListaJson(items, items.size());
    }

    @GetMapping("/coach/informes/{id}")
    public InformeJson ver(@PathVariable UUID id) {
        return InformeJson.de(informes.ver(id));
    }

    @PostMapping("/coach/informes/{id}/regenerar")
    public InformeJson regenerar(@PathVariable UUID id) {
        return InformeJson.de(informes.vista(generar.regenerar(id)));
    }

    @PostMapping("/coach/cambios/{id}/aprobar")
    public CambioJson aprobar(@PathVariable UUID id, HttpServletRequest r) {
        return CambioJson.de(cambios.aprobar(id, actor(r)));
    }

    @PostMapping("/coach/cambios/{id}/descartar")
    public CambioJson descartar(@PathVariable UUID id, HttpServletRequest r) {
        return CambioJson.de(cambios.descartar(id, actor(r)));
    }

    @PostMapping("/coach/cambios/{id}/revertir")
    public CambioJson revertir(@PathVariable UUID id, HttpServletRequest r) {
        return CambioJson.de(cambios.revertir(id, actor(r)));
    }

    @GetMapping("/marcas/{marcaId}/coach")
    public InterruptoresJson interruptores(@PathVariable UUID marcaId) {
        var v = informes.interruptores(marcaId);
        return new InterruptoresJson(v.califica(), v.informe());
    }

    @PutMapping("/marcas/{marcaId}/coach")
    public InterruptoresJson guardar(@PathVariable UUID marcaId, @RequestBody InterruptoresJson cuerpo, HttpServletRequest r) {
        var v = informes.guardarInterruptores(marcaId, cuerpo.califica(), cuerpo.informe(), actor(r));
        return new InterruptoresJson(v.califica(), v.informe());
    }
}
