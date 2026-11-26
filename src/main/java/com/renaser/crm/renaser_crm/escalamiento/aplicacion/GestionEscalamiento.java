package com.renaser.crm.renaser_crm.escalamiento.aplicacion;

import com.renaser.crm.renaser_crm.escalamiento.dominio.ReglaDeEscalamiento;
import com.renaser.crm.renaser_crm.escalamiento.dominio.Responsable;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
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

    /**
     * Una persona como la manda la consola: sin {@code telefono} (y con {@code id}) se conserva el que ya tenía; sin {@code orden}, vale su
     * lugar en la lista de su número.
     */
    public record Entrada(UUID id, Integer orden, UUID cuentaId, String nombre, String telefono, Responsable.Rol rol, LocalTime silencioDesde,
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
                    conLugares(Objects.requireNonNullElse(entradas, List.<Entrada>of()), guardados));
        } catch (IllegalArgumentException e) {
            throw new RechazoConCodigoException(422, "escalamiento_invalido", e.getMessage());
        }
        repositorio.guardar(marcaId, regla, actor, reloj.instant());
        // El detalle no lleva teléfonos ni nombres: solo cuántas personas y si quedó encendida.
        auditoria.registrar(actor, Acciones.ESCALAMIENTO_GUARDADO, "marca", marcaId, null,
                "activo=" + activo + "; personas=" + regla.responsables().size() + "; minutos=" + minutosSiguiente + "/" + minutosJefe);
        return regla;
    }

    private Responsable responsable(Entrada e, int lugar, List<Responsable> guardados) {
        Responsable previo = e.id() == null ? null : guardados.stream().filter(g -> g.id().equals(e.id())).findFirst().orElse(null);
        return new Responsable(e.id() == null ? UUID.randomUUID() : e.id(), e.orden() == null ? lugar : e.orden(), e.cuentaId(), e.nombre(),
                telefonoDe(e, previo), e.rol(), e.silencioDesde(), e.silencioHasta(), e.activo());
    }

    /** El lugar de cada persona es su posición dentro de la lista de su número (o de la marca), si no trae orden propio. */
    private List<Responsable> conLugares(List<Entrada> entradas, List<Responsable> guardados) {
        java.util.Map<UUID, Integer> contados = new java.util.HashMap<>();
        UUID marca = new UUID(0, 0);
        return entradas.stream().map(e -> responsable(e, contados.merge(e.cuentaId() == null ? marca : e.cuentaId(), 1, Integer::sum),
                guardados)).toList();
    }

    /** El que escribieron (normalizado) o, si no escribieron ninguno, el que ya estaba guardado para ese id. */
    private String telefonoDe(Entrada e, Responsable previo) {
        if (e.telefono() == null || e.telefono().isBlank()) {
            if (previo == null) {
                throw new RechazoConCodigoException(422, "escalamiento_invalido", "Falta el teléfono de " + e.nombre() + ".");
            }
            return previo.telefono();
        }
        try {
            return telefonos.normalizar(e.telefono().strip());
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
