package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.agentes.dominio.EstadoDePropuesta;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lectura de la bandeja de propuestas de una marca para la consola (spec 032, FR-006 y FR-009). */
@Service
public class ConsultarPropuestas {

    private final RepositorioDePropuestas repositorio;
    private final FuenteDeCifrasDeMarca marcas;

    public ConsultarPropuestas(RepositorioDePropuestas repositorio, FuenteDeCifrasDeMarca marcas) {
        this.repositorio = repositorio;
        this.marcas = marcas;
    }

    /** @param estado nulo = todas */
    @Transactional(readOnly = true)
    public List<PropuestaDeMejoraVista> deLaMarca(UUID marcaId, EstadoDePropuesta estado) {
        existe(marcaId);
        return repositorio.deLaMarca(marcaId, estado);
    }

    @Transactional(readOnly = true)
    public PropuestaDeMejoraVista detalle(UUID id) {
        return repositorio.propuesta(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la propuesta " + id));
    }

    /** Cuántas funcionaron, cuántas no y cuántas quedaron sin evidencia, por tipo. */
    @Transactional(readOnly = true)
    public List<RepositorioDePropuestas.AciertoPorTipo> acierto(UUID marcaId) {
        existe(marcaId);
        return repositorio.aciertoPorTipo(marcaId);
    }

    private void existe(UUID marcaId) {
        marcas.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca " + marcaId));
    }
}
