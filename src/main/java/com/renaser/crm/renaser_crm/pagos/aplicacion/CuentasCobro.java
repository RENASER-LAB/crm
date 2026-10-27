package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;

public interface CuentasCobro {

    Optional<CuentaCobro> activa();

    Optional<CuentaCobro> porId(UUID id);

    void insertar(CuentaCobro cuenta);

    /** Solo cambia la vigencia: el resto de una cuenta no se edita (es historial). */
    void retirar(CuentaCobro retirada);

    /** Todas, la activa primero y después de la más reciente a la más vieja. */
    List<CuentaCobro> historial();
}
