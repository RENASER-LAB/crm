package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.agentes.dominio.Acceso;
import com.renaser.crm.renaser_crm.agentes.dominio.EstadoDePropuesta;
import com.renaser.crm.renaser_crm.agentes.dominio.Regla;
import com.renaser.crm.renaser_crm.agentes.dominio.Validacion;
import com.renaser.crm.renaser_crm.agentes.dominio.Validador;
import com.renaser.crm.renaser_crm.agentes.dominio.ValidadorDePropuestas;
import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * La persona corrige el texto de una propuesta pendiente (spec 032, FR-006). El dato que la respalda no se toca; el
 * Validador la revisa de nuevo con las mismas cifras con las que se hizo, así que un texto editado no puede colar un número
 * ni un teléfono.
 */
@Service
public class EditarPropuesta {

    private final RepositorioDePropuestas repositorio;
    private final AgentesProperties propiedades;
    private final Bitacora bitacora;
    private final ObjectMapper json;
    private final Clock reloj;
    private final ValidadorDePropuestas validador = new ValidadorDePropuestas();

    public EditarPropuesta(RepositorioDePropuestas repositorio, AgentesProperties propiedades, Bitacora bitacora,
                           ObjectMapper json, Clock reloj) {
        this.repositorio = repositorio;
        this.propiedades = propiedades;
        this.bitacora = bitacora;
        this.json = json;
        this.reloj = reloj;
    }

    @Transactional
    public PropuestaDeMejoraVista editar(UUID id, String cambio, String resultadoEsperado, String quien) {
        PropuestaDeMejoraVista p = repositorio.propuesta(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la propuesta " + id));
        if (p.estado() != EstadoDePropuesta.PENDIENTE) {
            throw new OperacionNoPermitidaException("La propuesta ya no está pendiente: no se puede editar.");
        }
        String c = cambio == null ? "" : cambio.strip();
        String r = resultadoEsperado == null ? "" : resultadoEsperado.strip();
        if (c.isEmpty() || c.length() > GuardarPropuestasDeMejora.MAX_CAMBIO) {
            throw new DatoNoProcesableException("Qué cambiar va de 1 a " + GuardarPropuestasDeMejora.MAX_CAMBIO + " caracteres.");
        }
        if (r.isEmpty() || r.length() > GuardarPropuestasDeMejora.MAX_RESULTADO) {
            throw new DatoNoProcesableException("El resultado esperado va de 1 a " + GuardarPropuestasDeMejora.MAX_RESULTADO
                    + " caracteres.");
        }
        String contenido = repositorio.contextoDe(id).orElse("{}");
        var cifras = ContextoGuardado.cifras(json, contenido);
        var alcance = new Validador.Alcance(p.marca(), p.semanaDesde(), p.semanaHasta(), Acceso.MIXTO,
                ContextoGuardado.numeros(json, contenido));
        var borrador = new ValidadorDePropuestas.Borrador(p.tipo(), c, p.datoCifra(), p.datoValor(), p.cifraObjetivo(), r);
        var dictamen = validador.validar(borrador, cifras, alcance, propiedades.criterios());
        Validacion v = dictamen.validacion();
        if (v.regla() == Regla.DATO_PERSONAL) {
            throw new DatoNoProcesableException("El texto trae un teléfono o un correo: quítalo.");
        }
        repositorio.editar(id, c, r, v.resultado(), v.regla().name(), v.detalle(), dictamen.pocaEvidencia(), reloj.instant());
        bitacora.mejoraDecision(quien, id, "EDITADA");
        return repositorio.propuesta(id).orElseThrow();
    }
}
