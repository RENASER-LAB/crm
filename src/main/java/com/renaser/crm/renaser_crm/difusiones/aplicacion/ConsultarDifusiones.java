package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import com.renaser.crm.renaser_crm.difusiones.infraestructura.DifusionesJdbc;
import com.renaser.crm.renaser_crm.difusiones.infraestructura.DifusionesJdbc.DifusionResumen;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Lo que muestra la pantalla de resultados (FR-018): las difusiones de la marca y, de cada una, sus cifras y sus motivos. */
@Service
public class ConsultarDifusiones {

    public record Estado(String valor) {
        static final String EN_CURSO = "EN_CURSO";
        static final String TERMINADA = "TERMINADA";
    }

    public record Cifras(UUID id, String plantilla, java.time.Instant creadoEn, String estado, int publico, int enviados,
                         int noEnviados, int enEspera, Integer respondieron) {
    }

    public record Detalle(Cifras cifras, Map<String, Integer> motivos) {
    }

    private final DifusionesJdbc jdbc;

    public ConsultarDifusiones(DifusionesJdbc jdbc) {
        this.jdbc = jdbc;
    }

    public List<Cifras> de(UUID marcaId) {
        return jdbc.difusiones(marcaId).stream().map(ConsultarDifusiones::cifras).toList();
    }

    /** @throws RecursoNoEncontradoException 404 si no existe */
    public Detalle detalle(UUID id) {
        var d = jdbc.difusionConCifras(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe la difusión."));
        return new Detalle(cifras(d), jdbc.motivos(id));
    }

    /** El estado no se guarda: está en curso mientras quede algún envío pendiente. */
    private static Cifras cifras(DifusionResumen d) {
        return new Cifras(d.id(), d.plantilla(), d.creadoEn(), d.enEspera() > 0 ? Estado.EN_CURSO : Estado.TERMINADA, d.publico(),
                d.enviados(), d.noEnviados(), d.enEspera(), d.respondieron());
    }
}
