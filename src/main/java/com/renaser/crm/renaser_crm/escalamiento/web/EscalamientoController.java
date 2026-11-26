package com.renaser.crm.renaser_crm.escalamiento.web;

import com.renaser.crm.renaser_crm.escalamiento.aplicacion.GestionEscalamiento;
import com.renaser.crm.renaser_crm.escalamiento.dominio.ReglaDeEscalamiento;
import com.renaser.crm.renaser_crm.escalamiento.dominio.Responsable;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Quién recibe las alertas de un pase sin atender, para la consola (spec 042, C-01, FR-08, FR-40). Los teléfonos salen enmascarados; para
 * guardar sin cambiarlos, la consola devuelve el mismo texto enmascarado. Bajo {@code /api/admin}, con {@code RENASER_GESTION_EVENTOS}.
 */
@RestController
@RequestMapping("/api/admin/marcas/{marcaId}/escalamiento")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class EscalamientoController {

    private static final String ACTOR = "CONSOLA";

    private final GestionEscalamiento escalamiento;

    public EscalamientoController(GestionEscalamiento escalamiento) {
        this.escalamiento = escalamiento;
    }

    /** {@code telefono} solo viaja al guardar y solo si se escribió; al leer sale {@code telefonoEnmascarado}. */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public record ResponsableJson(UUID id, Integer orden, UUID cuentaId, String nombre, String telefono, String telefonoEnmascarado,
                                  Responsable.Rol rol, LocalTime silencioDesde, LocalTime silencioHasta, boolean activo) {
        static ResponsableJson enmascarado(Responsable r) {
            return new ResponsableJson(r.id(), r.orden(), r.cuentaId(), r.nombre(), null, Telefonos.enmascarar(r.telefono()), r.rol(),
                    r.silencioDesde(), r.silencioHasta(), r.activo());
        }

        GestionEscalamiento.Entrada aEntrada() {
            return new GestionEscalamiento.Entrada(id, orden, cuentaId, nombre, telefono, rol, silencioDesde, silencioHasta, activo);
        }
    }

    public record ReglaJson(boolean activo, int minutosSiguiente, int minutosJefe, List<ResponsableJson> responsables) {
        static ReglaJson de(ReglaDeEscalamiento r) {
            return new ReglaJson(r.activo(), r.minutosSiguiente(), r.minutosJefe(),
                    r.responsables().stream().map(ResponsableJson::enmascarado).toList());
        }
    }

    @GetMapping
    public ReglaJson ver(@PathVariable UUID marcaId) {
        return ReglaJson.de(escalamiento.leer(marcaId));
    }

    @PutMapping
    public ReglaJson guardar(@PathVariable UUID marcaId, @RequestBody ReglaJson pedido) {
        List<GestionEscalamiento.Entrada> entradas = pedido.responsables() == null ? List.of()
                : pedido.responsables().stream().map(ResponsableJson::aEntrada).toList();
        return ReglaJson.de(escalamiento.guardar(marcaId, pedido.activo(), pedido.minutosSiguiente(), pedido.minutosJefe(), entradas, ACTOR));
    }
}
