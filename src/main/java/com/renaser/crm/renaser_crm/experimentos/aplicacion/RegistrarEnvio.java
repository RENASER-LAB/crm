package com.renaser.crm.renaser_crm.experimentos.aplicacion;

import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.ports.EtapaDeLaPersona;
import com.renaser.crm.renaser_crm.shared.ports.RegistroDeExperimentos;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Guarda que a una persona le salió una variante (spec 043, FR-12): el experimento se crea la primera vez que llega su clave (cambiar el texto de
 * una variante cambia la clave, así que nace otro y no se mezclan resultados) y el envío guarda <b>la etapa de ese momento</b>, que es contra la
 * que se mide el avance a las 48 horas. Repetir el mismo envío no hace nada.
 */
@Service
class RegistrarEnvio implements RegistroDeExperimentos {

    private final RepositorioDeExperimentos repositorio;
    private final EtapaDeLaPersona etapas;
    private final Clock reloj;

    RegistrarEnvio(RepositorioDeExperimentos repositorio, EtapaDeLaPersona etapas, Clock reloj) {
        this.repositorio = repositorio;
        this.etapas = etapas;
        this.reloj = reloj;
    }

    @Override
    @Transactional
    public Resultado registrar(Envio e) {
        validar(e);
        var existente = repositorio.idPorClave(e.clave());
        var id = existente.orElseGet(() -> {
            var nuevo = new RepositorioDeExperimentos.NuevoExperimento(Uuid7.nuevo(reloj), e.marcaId(), e.campanaId(), e.clave(), e.flujo(),
                    e.paso(), e.varianteA(), e.varianteB(), reloj.instant());
            return repositorio.insertarExperimento(nuevo) ? nuevo.id() : repositorio.idPorClave(e.clave()).orElseThrow();
        });
        String etapa = etapas.etapas(e.marcaId(), List.of(e.telefono())).getOrDefault(e.telefono(), "NUEVO");
        boolean nuevo = repositorio.insertarEnvio(Uuid7.nuevo(reloj), id, e.telefono(), e.variante(), e.enviadoEn(), etapa);
        return nuevo ? Resultado.REGISTRADO : Resultado.YA_REGISTRADO;
    }

    private static void validar(Envio e) {
        if (e.variante() != 0 && e.variante() != 1) throw invalido("La variante es 0 o 1: un experimento tiene exactamente dos.");
        if (vacio(e.clave()) || vacio(e.flujo()) || vacio(e.paso()) || vacio(e.varianteA()) || vacio(e.varianteB()) || vacio(e.telefono())
                || e.marcaId() == null || e.enviadoEn() == null) {
            throw invalido("Falta un dato del envío.");
        }
    }

    private static boolean vacio(String s) {
        return s == null || s.isBlank();
    }

    private static RechazoConCodigoException invalido(String mensaje) {
        return new RechazoConCodigoException(422, "experimento_invalido", mensaje);
    }
}
