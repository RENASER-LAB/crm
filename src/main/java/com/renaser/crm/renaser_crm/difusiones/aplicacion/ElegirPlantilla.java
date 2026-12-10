package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasAprobadas;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasAprobadas.Aprobada;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Las plantillas que se pueden elegir para una difusión: solo las APROBADAS en la cuenta del número de salida (FR-010, AC-07). */
@Service
public class ElegirPlantilla {

    private final PlantillasAprobadas aprobadas;

    public ElegirPlantilla(PlantillasAprobadas aprobadas) {
        this.aprobadas = aprobadas;
    }

    /** Las aprobadas de ese número, para que la consola las ofrezca. */
    public List<Aprobada> aprobadas(UUID cuentaId) {
        return aprobadas.de(cuentaId);
    }

    /** La que sigue aprobada ahora en esa cuenta, si hay. Sirve para cerrar lo pendiente cuando deja de estarlo. */
    public Optional<Aprobada> vigente(UUID cuentaId, String nombre, String idioma) {
        return aprobadas.de(cuentaId).stream().filter(a -> a.nombre().equals(nombre) && a.idioma().equals(idioma)).findFirst();
    }

    /** @throws RechazoConCodigoException 422 {@code plantilla_no_aprobada} si no está aprobada en la cuenta de ese número */
    public Aprobada exigir(UUID cuentaId, String nombre, String idioma) {
        return vigente(cuentaId, nombre, idioma).orElseThrow(() -> new RechazoConCodigoException(422, "plantilla_no_aprobada",
                "La plantilla «" + nombre + "» no está aprobada en la cuenta de ese número: elige otra de la lista."));
    }
}
