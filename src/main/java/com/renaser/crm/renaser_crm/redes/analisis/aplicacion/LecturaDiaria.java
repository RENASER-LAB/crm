package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.analisis.AnalisisProperties;

/**
 * La pasada programada (FR-007, plan «Lectura»): cada hora de 06:00 a 23:00, hora de Lima, y solo si hoy no hay una lectura
 * completa. Si una pasada quedó {@code PARCIAL} (una cuenta falló o Meta limitó el uso), la siguiente lee solo las cuentas que
 * hoy todavía faltan. Con el módulo apagado no hace nada.
 */
@Service
public class LecturaDiaria {

    /** Lo que hizo la pasada. */
    public enum Resultado { APAGADO, YA_HABIA, EN_CURSO, LEIDA }

    private final AnalisisProperties propiedades;
    private final RegistroDeLecturas lecturas;
    private final LeerCuentas leer;
    private final Clock reloj;

    public LecturaDiaria(AnalisisProperties propiedades, RegistroDeLecturas lecturas, LeerCuentas leer, Clock reloj) {
        this.propiedades = propiedades;
        this.lecturas = lecturas;
        this.leer = leer;
        this.reloj = reloj;
    }

    public Resultado correr() {
        if (!propiedades.habilitado()) return Resultado.APAGADO;
        var ahora = reloj.instant();
        var inicioDelDia = ahora.atZone(LeerCuentas.LIMA).toLocalDate().atStartOfDay(LeerCuentas.LIMA).toInstant();
        if (lecturas.hayCompletaDesde(inicioDelDia)) return Resultado.YA_HABIA;
        Optional<UUID> id = lecturas.iniciar(Origen.PROGRAMADA, ahora);
        if (id.isEmpty()) return Resultado.EN_CURSO;
        leer.leer(id.get(), true);
        return Resultado.LEIDA;
    }
}
