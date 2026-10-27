package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

/**
 * Los adaptadores disponibles, por código. Spring inyecta todos los {@link ProveedorPago} que existan: agregar una
 * pasarela no toca esta clase (abierto a extensión, cerrado a modificación).
 */
@Component
public class RegistroProveedores {

    private final Map<String, ProveedorPago> porCodigo;

    public RegistroProveedores(List<ProveedorPago> proveedores) {
        this.porCodigo = proveedores.stream()
                .collect(Collectors.toUnmodifiableMap(p -> p.codigo().toUpperCase(Locale.ROOT), Function.identity()));
    }

    public Optional<ProveedorPago> buscar(String codigo) {
        return codigo == null ? Optional.empty() : Optional.ofNullable(porCodigo.get(codigo.toUpperCase(Locale.ROOT)));
    }

    /** @throws IllegalStateException si la cuenta usa una pasarela que este CRM no tiene (configuración inválida) */
    public ProveedorPago exigir(String codigo) {
        return buscar(codigo).orElseThrow(() -> new IllegalStateException(
                "No hay adaptador para la pasarela " + codigo + ". Disponibles: " + porCodigo.keySet()));
    }

    public Set<String> disponibles() {
        return porCodigo.keySet();
    }
}
