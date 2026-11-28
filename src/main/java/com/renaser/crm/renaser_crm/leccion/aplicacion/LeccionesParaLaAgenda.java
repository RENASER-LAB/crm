package com.renaser.crm.renaser_crm.leccion.aplicacion;

import com.renaser.crm.renaser_crm.leccion.dominio.Leccion;
import com.renaser.crm.renaser_crm.leccion.dominio.TipoDeLeccion;
import com.renaser.crm.renaser_crm.leccion.infraestructura.LeccionesJdbc;
import com.renaser.crm.renaser_crm.shared.Variantes;
import com.renaser.crm.renaser_crm.shared.ports.AtribucionSink;
import com.renaser.crm.renaser_crm.shared.ports.LeccionesDe;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Las lecciones de la campaña de donde vino la persona, listas para la agenda (spec 044, G5): solo si la campaña las tiene encendidas
 * y solo las activas. El texto lleva la redacción que le toca a esa persona (estable, G9) y la pregunta al final.
 */
@Service
public class LeccionesParaLaAgenda implements LeccionesDe {

    private static final java.util.Map<String, String> TIPO_DE_PIEZA = java.util.Map.of("IMAGEN", "IMAGEN", "VIDEO", "VIDEO",
            "PDF", "DOCUMENTO", "AUDIO", "AUDIO");

    private final LeccionesJdbc repositorio;
    private final AtribucionSink atribuciones;

    public LeccionesParaLaAgenda(LeccionesJdbc repositorio, AtribucionSink atribuciones) {
        this.repositorio = repositorio;
        this.atribuciones = atribuciones;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Plan> para(UUID asistenteId, UUID eventoId) {
        return atribuciones.ultimaDe(asistenteId).map(AtribucionSink.CampanaAtribuida::campanaId).flatMap(campana ->
                repositorio.campana(campana).filter(LeccionesJdbc.CampanaRef::leccionesActivas).map(ref -> {
                    List<Paso> pasos = repositorio.listar(campana).stream().filter(Leccion::activa)
                            .map(l -> paso(asistenteId, ref.marcaId(), l)).toList();
                    return new Plan(campana, pasos);
                })).filter(plan -> !plan.pasos().isEmpty());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Paso> paso(UUID asistenteId, UUID eventoId, int orden) {
        return para(asistenteId, eventoId).flatMap(plan -> plan.pasos().stream().filter(p -> p.orden() == orden).findFirst());
    }

    private Paso paso(UUID asistenteId, UUID marcaId, Leccion l) {
        String redaccion = Variantes.elegir(l.redacciones(), asistenteId + ":leccion:" + l.orden());
        var pieza = l.materialId() == null ? null : repositorio.pieza(l.materialId(), marcaId).orElse(null);
        return new Paso(l.orden(), l.diasDespues(), l.hora(), l.tipo().name(), l.tipo() == TipoDeLeccion.PEDIDO_RESUMEN ? redaccion : redaccion + "\n\n" + l.pregunta(),
                pieza == null ? null : TIPO_DE_PIEZA.get(pieza.tipo()), pieza == null ? null : pieza.archivoClave(),
                pieza == null ? null : pieza.archivoNombre(), pieza == null ? null : pieza.archivoMime(), l.plantillaRespaldo());
    }
}
