package com.renaser.crm.renaser_crm.experimentos.aplicacion;

import com.renaser.crm.renaser_crm.shared.ports.ExperimentosDeLaMarca.Resumen;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lo que el módulo necesita de {@code experimento} y {@code experimento_envio}. Lo implementa {@code infraestructura.ExperimentosJdbc}. */
public interface RepositorioDeExperimentos {

    record NuevoExperimento(UUID id, UUID marcaId, UUID campanaId, String clave, String flujo, String paso, String varianteA, String varianteB,
                            Instant creadoEn) {
    }

    /** Un envío que ya pasó las 48 horas y todavía no se midió. */
    record Pendiente(UUID envioId, UUID experimentoId, UUID marcaId, String telefono, String etapaAlEnviar) {
    }

    Optional<UUID> idPorClave(String clave);

    /** Falso si otro pedido ganó la carrera por la misma clave. */
    boolean insertarExperimento(NuevoExperimento nuevo);

    /** Falso si esa persona ya estaba en el experimento. */
    boolean insertarEnvio(UUID id, UUID experimentoId, String telefono, int variante, Instant enviadoEn, String etapaAlEnviar);

    List<Pendiente> pendientesDeMedir(Instant enviadosAntesDe, int tope);

    void guardarMedicion(UUID envioId, String etapaA48h, boolean avanzo, Instant ahora);

    /** Cierra el experimento con su ganadora (0 o 1). Solo si seguía en curso. */
    void declararGanadora(UUID experimentoId, int ganadora, Instant ahora);

    List<Resumen> deLaMarca(UUID marcaId);

    List<Resumen> todos();

    Optional<Resumen> experimento(UUID id);
}
