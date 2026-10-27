package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.util.Optional;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Convierte el nombre de un secreto ({@code cuenta_cobro.referencia_credenciales}) en su valor, leyendo el entorno
 * (variables de entorno o propiedades). La base solo guarda nombres: si alguien la copia, no se lleva credenciales.
 */
@Component
public class ResolutorSecretos {

    private final Environment entorno;

    public ResolutorSecretos(Environment entorno) {
        this.entorno = entorno;
    }

    public Optional<String> valor(String nombre) {
        return Optional.ofNullable(entorno.getProperty(nombre)).filter(v -> !v.isBlank());
    }

    /** @throws IllegalStateException si falta: una cuenta sin credenciales no puede cobrar ni verificar avisos */
    public String exigir(String nombre) {
        return valor(nombre).orElseThrow(() -> new IllegalStateException("Falta el secreto " + nombre));
    }
}
