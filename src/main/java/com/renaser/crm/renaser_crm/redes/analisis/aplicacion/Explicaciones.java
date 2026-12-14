package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.ExplicacionVista.PuntoVista;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Dias;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Formato;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;

import tools.jackson.databind.ObjectMapper;

/** Lee la explicación guardada y la pone en la forma de {@code Explicacion} del contrato. */
@Service
public class Explicaciones {

    private final AlmacenDeExplicaciones almacen;
    private final ObjectMapper json;

    public Explicaciones(AlmacenDeExplicaciones almacen, ObjectMapper json) {
        this.almacen = almacen;
        this.json = json;
    }

    /** La más reciente: la nueva en {@code PENDIENTE} tras «volver a generar», o la lista. Vacío si nunca se pidió. */
    public Optional<ExplicacionVista> ultima(Red red, String cuentaId, Formato formato, Dias dias) {
        return almacen.ultima(red, cuentaId, formato, dias).map(this::vista);
    }

    ExplicacionVista vista(FilaDeExplicacion f) {
        ResultadoGuardado r = f.estado() == EstadoExplicacion.LISTA && f.resultado() != null
                ? json.readValue(f.resultado(), ResultadoGuardado.class) : null;
        List<PuntoVista> vacio = List.of();
        // Un texto bloqueado o fallido no se muestra: ni siquiera se guardó.
        return new ExplicacionVista(f.id(), f.formato(), f.dias().valor(), f.estado(), f.motivo(), f.generadaEn(), f.publicaciones(),
                f.imagenesVistas(), r == null ? vacio : r.mejores(), r == null ? vacio : r.peores(), r == null ? vacio : r.acciones(),
                r == null ? List.of() : r.suposiciones());
    }
}
