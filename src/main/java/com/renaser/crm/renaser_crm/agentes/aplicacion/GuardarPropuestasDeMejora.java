package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.agentes.dominio.Acceso;
import com.renaser.crm.renaser_crm.agentes.dominio.Tarea;
import com.renaser.crm.renaser_crm.agentes.dominio.Validacion;
import com.renaser.crm.renaser_crm.agentes.dominio.Regla;
import com.renaser.crm.renaser_crm.agentes.dominio.Validador;
import com.renaser.crm.renaser_crm.agentes.dominio.ValidadorDePropuestas;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeProyecto.PropuestaIA;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Guarda las propuestas de mejora que devolvió el Analista de una marca (spec 032): cada una pasa por el
 * {@link ValidadorDePropuestas} y queda con su veredicto. Una BLOQUEADA se guarda igual (la persona ve por qué) pero solo se
 * puede descartar. Como mucho {@code maxPropuestas}; las pendientes de un reporte anterior de la misma tarea las reemplazan
 * las nuevas. Participa de la transacción de quien llama.
 */
@Service
public class GuardarPropuestasDeMejora {

    static final String OCULTO = "(Texto oculto: traía un dato personal)";
    static final int MAX_CAMBIO = 400;
    static final int MAX_RESULTADO = 300;
    static final int MAX_TIPO = 40;

    private final RepositorioDePropuestas repositorio;
    private final AgentesProperties propiedades;
    private final Bitacora bitacora;
    private final ValidadorDePropuestas validador = new ValidadorDePropuestas();

    public GuardarPropuestasDeMejora(RepositorioDePropuestas repositorio, AgentesProperties propiedades, Bitacora bitacora) {
        this.repositorio = repositorio;
        this.propiedades = propiedades;
        this.bitacora = bitacora;
    }

    /** @return cuántas guardó */
    public int guardar(Tarea tarea, UUID propuestaDeReporteId, FuenteDeCifras.Cifras contexto,
                       List<PropuestaIA> propuestas, Instant ahora) {
        if (propuestas.isEmpty() || propiedades.maxPropuestas() == 0) {
            return 0;
        }
        int reemplazadas = repositorio.descartarPendientesDeLaTarea(tarea.id(), RegistrarDecision.SISTEMA, ahora);
        if (reemplazadas > 0) {
            bitacora.mejoraDecision(RegistrarDecision.SISTEMA, tarea.id(), "REEMPLAZADA");
        }
        List<BigDecimal> numeros = new ArrayList<>(contexto.cifras().values());
        contexto.desglose().forEach(f -> numeros.addAll(f.cifras().values()));
        Acceso acceso = contexto.acceso();
        var alcance = new Validador.Alcance(contexto.nombre(), tarea.desde(), tarea.hasta(), acceso, numeros);

        int guardadas = 0;
        for (PropuestaIA p : propuestas.subList(0, Math.min(propuestas.size(), propiedades.maxPropuestas()))) {
            var borrador = new ValidadorDePropuestas.Borrador(p.tipo(), p.cambio(), p.datoCifra(), p.datoValor(),
                    p.cifraObjetivo(), p.resultadoEsperado());
            var dictamen = validador.validar(borrador, contexto.cifras(), alcance, propiedades.criterios());
            Validacion v = dictamen.validacion();
            boolean personal = v.regla() == Regla.DATO_PERSONAL;
            String cambio = personal ? OCULTO : recortar(p.cambio(), MAX_CAMBIO);
            String esperado = personal ? OCULTO : recortar(p.resultadoEsperado(), MAX_RESULTADO);
            String tipo = tipoSeguro(p.tipo());
            String objetivo = p.cifraObjetivo() != null && contexto.cifras().containsKey(p.cifraObjetivo())
                    ? p.cifraObjetivo() : (p.datoCifra() != null && contexto.cifras().containsKey(p.datoCifra()) ? p.datoCifra() : null);
            UUID id = UUID.randomUUID();
            repositorio.guardar(new RepositorioDePropuestas.Nueva(id, tarea.id(), propuestaDeReporteId, tarea.alcanceId(),
                    tipo, cambio.isBlank() ? "(sin texto)" : cambio,
                    objetivoValido(p.datoCifra(), contexto) ? p.datoCifra() : null,
                    objetivoValido(p.datoCifra(), contexto) ? p.datoValor() : null,
                    objetivo, esperado.isBlank() ? "(sin texto)" : esperado, dictamen.pocaEvidencia(), v.resultado(),
                    v.regla().name(), v.detalle(), ahora));
            bitacora.mejoraPropuesta(tarea.id(), id, tipo, v.resultado().name(), v.regla().name());
            guardadas++;
        }
        return guardadas;
    }

    /** Solo se guarda el nombre de un dato si es una cifra del contexto: así nunca queda un texto libre de la IA. */
    private static boolean objetivoValido(String cifra, FuenteDeCifras.Cifras contexto) {
        return cifra != null && contexto.cifras().containsKey(cifra);
    }

    private static String recortar(String s, int max) {
        String t = s == null ? "" : s.strip();
        return t.length() > max ? t.substring(0, max) : t;
    }

    /** El tipo que dijo la IA, limpio: letras, dígitos y guion bajo, para que nunca guarde un texto largo. */
    static String tipoSeguro(String tipo) {
        String s = tipo == null ? "" : tipo.replaceAll("[^A-Za-z0-9_]", "");
        if (s.isEmpty()) {
            return "SIN_TIPO";
        }
        return s.length() > MAX_TIPO ? s.substring(0, MAX_TIPO) : s;
    }
}
