package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.renaser.crm.renaser_crm.redes.analisis.dominio.Dias;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Formato;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;

/** Las explicaciones de la IA guardadas ({@code analisis_explicacion}, V79). Una a la vez: lo asegura {@link #tomarSiguiente}. */
public interface AlmacenDeExplicaciones {

    void crear(FilaDeExplicacion fila);

    /** La más reciente de esa cuenta, formato y periodo, sea cual sea su estado. */
    Optional<FilaDeExplicacion> ultima(Red red, String cuentaId, Formato formato, Dias dias);

    /** La más reciente con esa huella que está lista o en marcha: la que devuelve pedir otra vez lo mismo (FR-035). */
    Optional<FilaDeExplicacion> vigenteConHuella(Red red, String cuentaId, Formato formato, Dias dias, String huella);

    /** Toma la pendiente más antigua y la pasa a {@code EN_CURSO}, sin que dos trabajos tomen la misma. */
    Optional<FilaDeExplicacion> tomarSiguiente(Instant ahora);

    /** Cierra una explicación en curso. {@code resultado} es nulo si no salió bien. */
    void terminar(UUID id, EstadoExplicacion estado, String resultado, String motivo, int imagenesVistas, String proveedor,
                  String modelo, Instant ahora);

    /** Las que llevan en curso desde antes de {@code limite} se dan por interrumpidas: {@code FALLIDA}. */
    int interrumpirEnCursoDesde(Instant limite, String motivo, Instant ahora);
}
