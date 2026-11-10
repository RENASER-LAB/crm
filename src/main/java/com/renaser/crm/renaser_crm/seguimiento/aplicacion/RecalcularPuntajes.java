package com.renaser.crm.renaser_crm.seguimiento.aplicacion;

import com.renaser.crm.renaser_crm.seguimiento.aplicacion.RepositorioDeSeguimiento.Candidato;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.RepositorioDeSeguimiento.PuntajeGuardado;
import com.renaser.crm.renaser_crm.seguimiento.dominio.Calificador;
import com.renaser.crm.renaser_crm.seguimiento.dominio.Elegibilidad;
import com.renaser.crm.renaser_crm.seguimiento.dominio.HuellaDeSeguimiento;
import com.renaser.crm.renaser_crm.seguimiento.dominio.Senales;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Calcula el puntaje base (sin IA) de los interesados elegibles (spec 031, FR-001 a FR-004, FR-015). Se llama de dos maneras:
 * al instante, cuando cambia una señal de una persona ({@link #delTelefono}), y una vez al día para todos ({@link #todos}).
 * Si las señales no cambiaron (misma huella), no escribe nada. Nunca loguea teléfonos ni nombres.
 */
@Service
public class RecalcularPuntajes {

    private static final Logger log = LoggerFactory.getLogger(RecalcularPuntajes.class);

    private final RepositorioDeSeguimiento repositorio;
    private final SeguimientoProperties propiedades;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final Clock reloj;

    public RecalcularPuntajes(RepositorioDeSeguimiento repositorio, SeguimientoProperties propiedades,
                              AuditoriaService auditoria, ObjectMapper json, Clock reloj) {
        this.repositorio = repositorio;
        this.propiedades = propiedades;
        this.auditoria = auditoria;
        this.json = json;
        this.reloj = reloj;
    }

    /** @return cuántos puntajes se escribieron (nuevos o con cambios) */
    @Transactional
    public int todos() {
        return procesar(repositorio.candidatos());
    }

    @Transactional
    public int delTelefono(String telefonoNormalizado) {
        return procesar(repositorio.candidatosDelTelefono(telefonoNormalizado));
    }

    private int procesar(List<Candidato> candidatos) {
        Instant ahora = reloj.instant();
        int escritos = 0;
        for (Candidato c : candidatos) {
            var motivo = Elegibilidad.evaluar(c.estado(), c.mensajeEnviadoEn(), c.bajaOSupresion(), c.pagoPendiente(), ahora);
            if (!motivo.elegible()) {
                continue; // BAJA, supresión, sin mensaje único o todavía muy reciente: no se califica ni se lista
            }
            if (calificar(c, ahora)) {
                escritos++;
            }
        }
        log.info("seguimiento.puntajes candidatos={} escritos={}", candidatos.size(), escritos);
        return escritos;
    }

    private boolean calificar(Candidato c, Instant ahora) {
        Senales.Respuesta respuesta = "SI".equals(c.respuesta()) ? Senales.Respuesta.SI
                : "NO".equals(c.respuesta()) ? Senales.Respuesta.NO : Senales.Respuesta.NINGUNA;
        var senales = new Senales("DIA".equals(c.etapa()), respuesta, c.pagoPendiente(), c.asistioAntes(),
                c.cuposQueQuedan(), c.cuentaQueConvierte(), c.ultimaActividad());
        var puntaje = Calificador.calcular(senales, propiedades.pesosDeDominio(), ahora);
        String desglose = json.writeValueAsString(puntaje.desglose().stream()
                .map(a -> Map.of("senal", a.senal(), "puntos", a.puntos(), "maximo", a.maximo())).toList());
        String huella = HuellaDeSeguimiento.sha256(puntaje.base() + "|" + desglose);
        var actual = repositorio.puntaje(c.interesadoId());
        repositorio.asegurarCaso(c.interesadoId(), ahora);
        if (actual.filter(p -> p.huella().equals(huella) && p.marcaId().equals(c.marcaId())).isPresent()) {
            return false;
        }
        repositorio.guardarPuntajeBase(new PuntajeGuardado(c.interesadoId(), c.marcaId(), c.eventoId(), puntaje.base(),
                desglose, 0, null, "[]", huella, null, ahora, null));
        auditoria.registrar("seguimiento", Acciones.SEGUIMIENTO_CALIFICADO, "INTERESADO", c.interesadoId(),
                String.valueOf(puntaje.base()), "{\"huella\":\"" + huella + "\"}");
        return true;
    }
}
