package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LectorDeContenido.CuentaDeContenido;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LectorDeContenido.PublicacionLeida;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Publicacion;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;

/**
 * Lo que el análisis guarda de Meta y lo que lee para armar la pantalla (FR-006: abrirla no consulta a Meta). Una cuenta
 * solo se guarda si se leyó entera, todo en una transacción.
 */
public interface AlmacenDeContenido {

    /**
     * Guarda la cuenta, sus publicaciones y las cifras de {@code dia}, y la marca como leída entera ({@code ahora}), todo
     * en una transacción: si algo falla, no queda nada de esta lectura. Repetirla el mismo día sustituye las cifras de ese día.
     */
    void guardarCuenta(CuentaDeContenido cuenta, List<PublicacionLeida> publicaciones, LocalDate dia, Instant ahora);

    /** Apunta por qué no se pudo leer. No toca las publicaciones ni la última lectura buena. */
    void registrarFallo(CuentaDeContenido cuenta, String motivo, Instant ahora);

    /** Si la cuenta se leyó entera desde ese instante. */
    boolean leidaDesde(Red red, String cuentaId, Instant desde);

    /** Las cuentas guardadas, de una marca si se pide. Con su marca de {@code red_cuenta}. */
    List<CuentaGuardada> cuentas(UUID marcaId);

    Optional<CuentaGuardada> cuenta(Red red, String cuentaId);

    /** Las publicaciones guardadas de la cuenta, con las cifras del último día en que se leyeron. */
    List<Publicacion> publicaciones(Red red, String cuentaId);
}
