package com.renaser.crm.renaser_crm.escalamiento.aplicacion;

import com.renaser.crm.renaser_crm.escalamiento.dominio.ReglaDeEscalamiento;
import com.renaser.crm.renaser_crm.escalamiento.dominio.Responsable;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import java.time.Clock;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Leer y guardar la regla de escalamiento de una marca (spec 042, C-01, FR-08, FR-09, FR-39). Los datos se validan aquí, donde entran; el
 * dominio ya los recibe limpios. Una marca sin regla se ve como una regla apagada con la lista vacía.
 */
@Service
public class GestionEscalamiento {

    /** Una persona como la manda la consola: el teléfono puede venir completo o enmascarado (el de siempre, sin cambiarlo). */
    public record Entrada(int orden, UUID cuentaId, String nombre, String telefono, Responsable.Rol rol, LocalTime silencioDesde,
                          LocalTime silencioHasta, boolean activo) {
    }

    private final RepositorioDeEscalamiento repositorio;
    private final ConsultaDeMarcas marcas;
    private final TelefonoNormalizador telefonos;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public GestionEscalamiento(RepositorioDeEscalamiento repositorio, ConsultaDeMarcas marcas, TelefonoNormalizador telefonos,
                               AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.marcas = marcas;
        this.telefonos = telefonos;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional(readOnly = true)
    public ReglaDeEscalamiento leer(UUID marcaId) {
        existente(marcaId);
        return repositorio.leer(marcaId).orElseGet(GestionEscalamiento::apagada);
    }

    @Transactional
    public ReglaDeEscalamiento guardar(UUID marcaId, boolean activo, int minutosSiguiente, int minutosJefe, List<Entrada> entradas,
                                       String actor) {
        if (existente(marcaId).archivada()) {
            throw new RechazoConCodigoException(409, "marca_archivada", "La marca está archivada: restáurala para cambiar sus alertas.");
        }
        List<Responsable> guardados = repositorio.leer(marcaId).map(ReglaDeEscalamiento::responsables).orElse(List.of());
        ReglaDeEscalamiento regla;
        try {
            regla = new ReglaDeEscalamiento(activo, minutosSiguiente, minutosJefe,
                    Objects.requireNonNullElse(entradas, List.<Entrada>of()).stream().map(e -> responsable(e, guardados)).toList());
        } catch (IllegalArgumentException e) {
            throw new RechazoConCodigoException(422, "escalamiento_invalido", e.getMessage());
        }
        repositorio.guardar(marcaId, regla, actor, reloj.instant());
        // El detalle no lleva teléfonos ni nombres: solo cuántas personas y si quedó encendida.
        auditoria.registrar(actor, Acciones.ESCALAMIENTO_GUARDADO, "marca", marcaId, null,
                "activo=" + activo + "; personas=" + regla.responsables().size() + "; minutos=" + minutosSiguiente + "/" + minutosJefe);
        return regla;
    }

    private Responsable responsable(Entrada e, List<Responsable> guardados) {
        return new Responsable(e.orden(), e.cuentaId(), e.nombre(), telefonoDe(e, guardados), e.rol(), e.silencioDesde(), e.silencioHasta(),
                e.activo());
    }

    /** Un teléfono enmascarado (lo que la consola vio) vuelve a ser el que ya estaba guardado en esa misma lista. */
    private String telefonoDe(Entrada e, List<Responsable> guardados) {
        String recibido = e.telefono() == null ? "" : e.telefono().strip();
        if (recibido.contains("*")) {
            return guardados.stream().filter(g -> Objects.equals(g.cuentaId(), e.cuentaId()))
                    .filter(g -> Telefonos.enmascarar(g.telefono()).equals(recibido)).map(Responsable::telefono).findFirst()
                    .orElseThrow(() -> new RechazoConCodigoException(422, "escalamiento_invalido",
                            "Escribe de nuevo el teléfono de " + e.nombre() + ": el que se veía no coincide con ninguno guardado."));
        }
        try {
            return telefonos.normalizar(recibido);
        } catch (TelefonoInvalidoException ex) {
            throw new RechazoConCodigoException(422, "escalamiento_invalido", "El teléfono de " + e.nombre() + " no es válido.");
        }
    }

    private ConsultaDeMarcas.Datos existente(UUID marcaId) {
        return marcas.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
    }

    private static ReglaDeEscalamiento apagada() {
        return new ReglaDeEscalamiento(false, 5, 15, List.of());
    }
}
