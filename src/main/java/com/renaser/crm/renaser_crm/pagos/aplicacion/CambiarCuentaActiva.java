package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.MetodoPago;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;

/**
 * Activa una cuenta de cobro nueva y retira la anterior, que queda en el historial. Las órdenes ya creadas siguen con
 * su cuenta (y sus avisos se siguen verificando con ella); las nuevas usan la nueva.
 */
@Service
public class CambiarCuentaActiva {

    private final CuentasCobro cuentas;
    private final RegistroProveedores proveedores;
    private final ResolutorSecretos secretos;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public CambiarCuentaActiva(CuentasCobro cuentas, RegistroProveedores proveedores, ResolutorSecretos secretos,
                               AuditoriaService auditoria, Clock reloj) {
        this.cuentas = cuentas;
        this.proveedores = proveedores;
        this.secretos = secretos;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    /**
     * @throws IllegalArgumentException si la pasarela no existe en este CRM o falta el secreto de sus credenciales:
     *                                  una cuenta así no podría cobrar ni verificar avisos
     */
    @Transactional
    public CuentaCobro activar(String proveedor, String alias, String referenciaCredenciales, String datosAbono,
                               String actor) {
        return activar(proveedor, alias, referenciaCredenciales, datosAbono, actor, null);
    }

    /** @param metodos los métodos de pago que la pasarela tiene activados para este comercio; vacío = solo tarjeta */
    @Transactional
    public CuentaCobro activar(String proveedor, String alias, String referenciaCredenciales, String datosAbono,
                               String actor, Set<MetodoPago> metodos) {
        if (proveedores.buscar(proveedor).isEmpty()) {
            throw new IllegalArgumentException("Esta pasarela no está disponible: " + proveedor
                    + ". Disponibles: " + proveedores.disponibles());
        }
        if (secretos.valor(referenciaCredenciales).isEmpty()) {
            throw new IllegalArgumentException("No está configurado el secreto " + referenciaCredenciales);
        }
        Instant ahora = reloj.instant();
        cuentas.activa().ifPresent(anterior -> cuentas.retirar(anterior.retirada(ahora)));
        CuentaCobro nueva = CuentaCobro.nueva(proveedor.toUpperCase(Locale.ROOT), alias, referenciaCredenciales,
                datosAbono, ahora,
                metodos);
        cuentas.insertar(nueva);
        auditoria.registrar(actor, Acciones.CUENTA_COBRO_ACTIVADA, "CUENTA_COBRO", nueva.id(), nueva.proveedor(),
                "{\"alias\":\"" + nueva.alias().replace("\"", "'") + "\"}");
        return nueva;
    }
}
