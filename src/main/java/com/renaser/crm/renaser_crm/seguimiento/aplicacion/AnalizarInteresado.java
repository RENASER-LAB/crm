package com.renaser.crm.renaser_crm.seguimiento.aplicacion;

import com.renaser.crm.renaser_crm.seguimiento.aplicacion.RepositorioDeSeguimiento.Candidato;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.RepositorioDeSeguimiento.Caso;
import com.renaser.crm.renaser_crm.seguimiento.dominio.Elegibilidad;
import com.renaser.crm.renaser_crm.seguimiento.dominio.EstadoCaso;
import com.renaser.crm.renaser_crm.seguimiento.dominio.FrasesDeBaja;
import com.renaser.crm.renaser_crm.seguimiento.dominio.HuellaDeSeguimiento;
import com.renaser.crm.renaser_crm.seguimiento.dominio.ResultadoValidacion;
import com.renaser.crm.renaser_crm.seguimiento.dominio.ValidadorDeSeguimiento;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.events.AsistenteSolicitoBaja;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeSeguimiento;
import com.renaser.crm.renaser_crm.shared.ports.ConversacionDeInteresado;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * La lectura con IA de un interesado (spec 031, FR-005 a FR-009, FR-015 y FR-016): arma el contexto, llama al Analista de
 * Seguimiento, hace pasar lo que devuelve por el Validador y guarda etiquetas, ajuste y borrador. <b>No abre una
 * transacción alrededor de la llamada a la IA</b>, que puede tardar minutos.
 *
 * <ul>
 *   <li>Si la huella del contexto no cambió desde la última lectura (y no hay un comentario nuevo), no se llama a la IA.</li>
 *   <li>Si el gasto del mes pasó el tope de la spec 028, la lectura se pausa y el puntaje base sigue.</li>
 *   <li>Si la IA no responde, el interesado queda con el puntaje base y sin etiquetas, y el CRM sigue igual (FR-007).</li>
 *   <li>Nunca se loguean teléfonos, nombres ni conversaciones: solo ids y estados.</li>
 * </ul>
 */
@Service
public class AnalizarInteresado {

    private static final Logger log = LoggerFactory.getLogger(AnalizarInteresado.class);
    static final String INSTRUCCIONES_VERSION = "seguimiento-v1";
    static final String INSTRUCCIONES = "Eres el Analista de Seguimiento de Renaser. Lees la conversación de una persona que "
            + "dejó sus datos y no terminó de inscribirse. Devuelves etiquetas cerradas con la frase exacta que dijo la persona, "
            + "un ajuste opcional de hasta 10 puntos y un borrador amable en español de Perú. Nunca inventes datos.";
    private static final Pattern CORREO = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+");
    private static final Pattern TELEFONO = Pattern.compile("\\+?\\d(?:[ .-]?\\d){8,}");
    private static final int CARACTERES_POR_TOKEN = 3;

    /** Qué pasó con la lectura. */
    public enum Resultado { LEIDO, BAJA_AUTOMATICA, MISMA_HUELLA, NO_APLICA, PAUSADO_POR_TOPE, IA_NO_DISPONIBLE }

    private final RepositorioDeSeguimiento repositorio;
    private final AnalistaDeSeguimiento analista;
    private final ConversacionDeInteresado conversaciones;
    private final PlantillaDeSeguimiento plantilla;
    private final SeguimientoProperties propiedades;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final TransactionTemplate transaccion;
    private final Clock reloj;
    private final ZoneId zona;
    private final ApplicationEventPublisher publicador;
    private final BigDecimal topeGastoMensualUsd;
    private final int topeTokens;
    private final ValidadorDeSeguimiento validador = new ValidadorDeSeguimiento();

    public AnalizarInteresado(RepositorioDeSeguimiento repositorio, AnalistaDeSeguimiento analista,
                              ConversacionDeInteresado conversaciones, PlantillaDeSeguimiento plantilla,
                              SeguimientoProperties propiedades, AuditoriaService auditoria, ObjectMapper json,
                              PlatformTransactionManager gestor, Clock reloj, ZoneId zona, ApplicationEventPublisher publicador,
                              @Value("${renaser.agentes.tope-gasto-mensual-usd:20}") BigDecimal topeGastoMensualUsd,
                              @Value("${renaser.agentes.tope-tokens-por-tarea:60000}") int topeTokens) {
        this.repositorio = repositorio;
        this.analista = analista;
        this.conversaciones = conversaciones;
        this.plantilla = plantilla;
        this.propiedades = propiedades;
        this.auditoria = auditoria;
        this.json = json;
        this.transaccion = new TransactionTemplate(gestor);
        this.reloj = reloj;
        this.zona = zona;
        this.publicador = publicador;
        this.topeGastoMensualUsd = topeGastoMensualUsd;
        this.topeTokens = topeTokens;
    }

    public Resultado analizar(UUID interesadoId) {
        Instant ahora = reloj.instant();
        Caso caso = repositorio.caso(interesadoId).orElse(null);
        var candidato = repositorio.candidato(interesadoId);
        var puntaje = repositorio.puntaje(interesadoId);
        if (caso == null || candidato.isEmpty() || puntaje.isEmpty() || caso.estado() == EstadoCaso.ENVIADO
                || caso.estado() == EstadoCaso.BLOQUEADO) {
            cerrar(caso, ahora, null);
            return Resultado.NO_APLICA;
        }
        Candidato c = candidato.get();
        if (!Elegibilidad.evaluar(c.estado(), c.mensajeEnviadoEn(), c.bajaOSupresion(), c.pagoPendiente(), ahora).elegible()) {
            cerrar(caso, ahora, null);
            return Resultado.NO_APLICA;
        }
        // Contexto: lo que se le da a la IA, sin teléfonos ni correos.
        UUID cuenta = repositorio.cuentaDelEvento(c.eventoId()).orElse(c.cuentaId());
        var hilo = conversaciones.de(c.telefono(), cuenta, propiedades.mensajesPorLectura())
                .orElse(ConversacionDeInteresado.Hilo.sinConversacion());
        // Regla determinista, sin IA y antes que el tope de gasto: un «no me escriban» inequívoco es una BAJA (principio II).
        if (FrasesDeBaja.algunaEs(hilo.mensajes().stream().filter(m -> "ENTRANTE".equals(m.direccion()))
                .map(AnalistaDeSeguimiento.Mensaje::texto).toList())) {
            registrarBaja(caso, c, ahora);
            return Resultado.BAJA_AUTOMATICA;
        }
        if (repositorio.gastoDesde(inicioDelMes(ahora)).compareTo(topeGastoMensualUsd) >= 0) {
            cerrar(caso, ahora, "Se pasó el tope de gasto mensual de IA: queda el puntaje base.");
            return Resultado.PAUSADO_POR_TOPE;
        }
        List<AnalistaDeSeguimiento.Mensaje> mensajes = hilo.mensajes().stream()
                .map(m -> new AnalistaDeSeguimiento.Mensaje(m.direccion(), enmascarar(m.texto()))).toList();
        LocalDate hoy = LocalDate.ofInstant(ahora, zona);
        var evento = repositorio.eventoParaMensaje(c.eventoId(), c.campanaCodigo(), hoy).orElseThrow();
        var otros = repositorio.otrosEventosOfrecibles(c.marcaId(), c.eventoId(), c.telefono(), hoy);
        boolean plantillaAprobada = plantilla.aprobada(cuenta);
        String comentario = comentarioPendiente(interesadoId, caso);
        String huellaLectura = HuellaDeSeguimiento.sha256(json.writeValueAsString(Map.of(
                "base", puntaje.get().huella(), "mensajes", mensajes.stream().map(m -> m.direccion() + "|" + m.texto()).toList(),
                "comentario", comentario == null ? "" : comentario, "ventana", hilo.ventanaAbierta(),
                "plantilla", plantillaAprobada, "otros", otros.stream().map(o -> o.id().toString()).toList(),
                "v", INSTRUCCIONES_VERSION)));
        if (comentario == null && huellaLectura.equals(puntaje.get().huellaLectura())) {
            log.info("seguimiento.misma_huella id={}: no se llama a la IA", interesadoId);
            cerrar(caso, ahora, null);
            return Resultado.MISMA_HUELLA;
        }
        if ((json.writeValueAsString(mensajes).length() + INSTRUCCIONES.length()) / CARACTERES_POR_TOKEN > topeTokens) {
            cerrar(caso, ahora, "La conversación pasa el tope de tokens por tarea: queda el puntaje base.");
            return Resultado.PAUSADO_POR_TOPE;
        }

        var peticion = new AnalistaDeSeguimiento.Peticion(interesadoId, c.marcaId(), c.marcaNombre(), c.eventoId(),
                c.eventoNombre(), c.acceso(), evento.precio(), evento.dia(), primerNombre(c.nombre()), c.etapa(),
                c.respuesta() == null ? "NINGUNA" : c.respuesta(), puntaje.get().base(), c.pagoPendiente(),
                c.asistioAntes(), c.cuposQueQuedan(), mensajes, hilo.ventanaAbierta(),
                otros.stream().map(o -> new AnalistaDeSeguimiento.EventoAlterno(o.id(), o.nombre(), o.dia(), o.precio())).toList(),
                comentario, INSTRUCCIONES, INSTRUCCIONES_VERSION);
        var resultado = analista.leer(peticion);
        if (!resultado.disponible()) {
            // FR-007: queda el puntaje base, sin etiquetas, y el CRM sigue igual.
            auditoria.registrar("seguimiento", Acciones.SEGUIMIENTO_LECTURA, "INTERESADO", interesadoId, "NO_DISPONIBLE",
                    json.writeValueAsString(java.util.Collections.singletonMap("motivo", resultado.motivo())));
            cerrar(caso, ahora, "La IA no respondió (" + resultado.motivo() + "): queda el puntaje base.");
            return Resultado.IA_NO_DISPONIBLE;
        }

        // El Validador revisa todo lo que devolvió la IA.
        Set<UUID> permitidos = otros.stream().map(RepositorioDeSeguimiento.EventoParaMensaje::id).collect(Collectors.toSet());
        var contexto = new ValidadorDeSeguimiento.Contexto(primerNombre(c.nombre()), c.pagoPendiente(), hilo.ventanaAbierta(),
                plantillaAprobada, mensajes.stream().filter(m -> "ENTRANTE".equals(m.direccion()))
                        .map(AnalistaDeSeguimiento.Mensaje::texto).toList(), permitidos);
        var propuesta = new ValidadorDeSeguimiento.Propuesta(
                resultado.etiquetas().stream().map(e -> new ValidadorDeSeguimiento.EtiquetaPropuesta(e.etiqueta(), e.frase())).toList(),
                resultado.ajuste() == null ? null : new ValidadorDeSeguimiento.AjustePropuesto(resultado.ajuste().puntos(),
                        resultado.ajuste().motivo(), resultado.ajuste().frase()),
                resultado.borrador(), resultado.eventoOfrecidoId());
        // Las frases se comparan contra lo que dijo la persona, sin enmascarar: el Validador usa los mensajes originales.
        var originales = new ValidadorDeSeguimiento.Contexto(contexto.nombre(), contexto.pagoPendiente(),
                contexto.ventanaAbierta(), contexto.plantillaAprobada(), hilo.mensajes().stream()
                        .filter(m -> "ENTRANTE".equals(m.direccion())).map(AnalistaDeSeguimiento.Mensaje::texto).toList(),
                permitidos);
        var revisado = validador.revisar(propuesta, originales);

        String etiquetas = json.writeValueAsString(revisado.etiquetas().stream()
                .map(e -> Map.of("codigo", e.etiqueta().codigo(), "frase", e.frase())).toList());
        Instant t = reloj.instant();
        transaccion.executeWithoutResult(s -> {
            repositorio.guardarLectura(interesadoId, revisado.ajuste(), revisado.motivoAjuste(), etiquetas, huellaLectura, t);
            repositorio.guardarCostoDeLectura(interesadoId, resultado.proveedor(), resultado.modelo(),
                    resultado.tokensEntrada(), resultado.tokensSalida(), resultado.costoUsd(),
                    revisado.resultado().name(), revisado.regla().name(), t);
            Caso actual = repositorio.caso(interesadoId).orElseThrow();
            EstadoCaso nuevo = revisado.bloqueado() ? EstadoCaso.BLOQUEADO
                    : revisado.borrador() != null ? EstadoCaso.BORRADOR : EstadoCaso.SIN_ANALISIS;
            Caso c2 = actual.con(nuevo);
            repositorio.guardarCaso(new Caso(c2.interesadoId(), c2.estado(), revisado.borrador(),
                    revisado.modalidad() == null ? null : revisado.modalidad().name(), revisado.verificarPago(),
                    revisado.eventoOfrecidoId(), revisado.resultado().name(), revisado.regla().name(), revisado.detalle(),
                    revisado.motivoBloqueo(), c2.tomadoPor(), c2.tomadoEn(), c2.decididoPor(), c2.decididoEn(),
                    c2.textoFinal(), c2.huellaAprobada(), c2.envioResultado(), c2.envioMotivo(), c2.envioEn(),
                    c2.envioId(), null, t), t);
            auditoria.registrar("seguimiento", Acciones.SEGUIMIENTO_LECTURA, "INTERESADO", interesadoId, resultado.proveedor(),
                    json.writeValueAsString(detalleDeLectura(resultado, revisado.etiquetas().size(), revisado.ajuste())));
            auditoria.registrar("validador", Acciones.SEGUIMIENTO_VALIDACION, "INTERESADO", interesadoId,
                    revisado.resultado().name(), json.writeValueAsString(Map.of("regla", revisado.regla().name())));
        });
        log.info("seguimiento.leido id={} validacion={}", interesadoId, revisado.resultado());
        return Resultado.LEIDO;
    }

    /**
     * La baja automática: la persona lo dijo sin dudas. Se registra por el mecanismo de consentimiento (el evento
     * {@code AsistenteSolicitoBaja}, que escucha {@code consent}: supresión global por teléfono, auditada), el caso queda
     * {@code BLOQUEADO} y no se llama a la IA. Nunca se loguea el teléfono.
     */
    private void registrarBaja(Caso caso, Candidato c, Instant ahora) {
        transaccion.executeWithoutResult(s -> {
            Caso actual = repositorio.caso(c.interesadoId()).orElseThrow();
            Caso n = actual.con(EstadoCaso.BLOQUEADO);
            repositorio.guardarCaso(new Caso(n.interesadoId(), n.estado(), null, null, false, null,
                    ResultadoValidacion.BLOQUEADO.name(), "BAJA_AUTOMATICA", "Lo dijo con una frase inequívoca",
                    "Pidió que no le escriban: se registró su baja.", n.tomadoPor(), n.tomadoEn(), n.decididoPor(),
                    n.decididoEn(), n.textoFinal(), n.huellaAprobada(), n.envioResultado(), n.envioMotivo(), n.envioEn(),
                    n.envioId(), null, ahora), ahora);
            auditoria.registrar("seguimiento", Acciones.SEGUIMIENTO_DECISION, "INTERESADO", c.interesadoId(),
                    "BAJA_AUTOMATICA", json.writeValueAsString(Map.of("regla", "BAJA_AUTOMATICA")));
            publicador.publishEvent(new AsistenteSolicitoBaja(c.telefono()));
        });
        log.info("seguimiento.baja_automatica id={}", c.interesadoId());
    }

    /** Lo que se anota de una lectura: modelo, tokens, cuántas etiquetas y el ajuste; nunca el texto ni la conversación. */
    private static Map<String, Object> detalleDeLectura(AnalistaDeSeguimiento.Resultado r, int etiquetas, int ajuste) {
        Map<String, Object> d = new java.util.LinkedHashMap<>();
        d.put("modelo", r.modelo());
        d.put("tokensEntrada", r.tokensEntrada());
        d.put("tokensSalida", r.tokensSalida());
        d.put("etiquetas", etiquetas);
        d.put("ajuste", ajuste);
        return d;
    }

    /** Cierra la lectura pedida; con {@code aviso}, lo deja visible en el caso. */
    private void cerrar(Caso caso, Instant ahora, String aviso) {
        if (caso == null) {
            return;
        }
        Caso c = caso;
        repositorio.guardarCaso(new Caso(c.interesadoId(), c.estado(), c.borrador(), c.modalidad(), c.verificarPago(),
                c.eventoOfrecidoId(), aviso == null ? c.validacion() : ResultadoValidacion.REVISION.name(),
                aviso == null ? c.regla() : "IA_NO_DISPONIBLE", aviso == null ? c.detalle() : aviso, c.motivoBloqueo(),
                c.tomadoPor(), c.tomadoEn(), c.decididoPor(), c.decididoEn(), c.textoFinal(), c.huellaAprobada(),
                c.envioResultado(), c.envioMotivo(), c.envioEn(), c.envioId(), null, c.analizadoEn()), ahora);
    }

    /** El último comentario del equipo escrito después de la última lectura; nulo si no hay. */
    private String comentarioPendiente(UUID interesadoId, Caso caso) {
        var comentarios = repositorio.comentarios(interesadoId);
        for (int i = comentarios.size() - 1; i >= 0; i--) {
            var c = comentarios.get(i);
            if (caso.analizadoEn() == null || c.creadoEn().isAfter(caso.analizadoEn())) {
                return enmascarar(c.texto());
            }
        }
        return null;
    }

    static String enmascarar(String texto) {
        if (texto == null) {
            return "";
        }
        String sinCorreos = CORREO.matcher(texto).replaceAll("[correo]");
        var m = TELEFONO.matcher(sinCorreos);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            long digitos = m.group().chars().filter(Character::isDigit).count();
            m.appendReplacement(sb, digitos >= 9 ? "[número]" : java.util.regex.Matcher.quoteReplacement(m.group()));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    static String primerNombre(String nombre) {
        String n = nombre == null ? "" : nombre.strip();
        int i = n.indexOf(' ');
        return i < 0 ? n : n.substring(0, i);
    }

    private Instant inicioDelMes(Instant ahora) {
        return ahora.atZone(zona).toLocalDate().withDayOfMonth(1).atStartOfDay(zona).toInstant();
    }
}
