package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.agentes.dominio.EstadoTarea;
import com.renaser.crm.renaser_crm.agentes.dominio.Huella;
import com.renaser.crm.renaser_crm.agentes.dominio.ResultadoValidacion;
import com.renaser.crm.renaser_crm.agentes.dominio.Tarea;
import com.renaser.crm.renaser_crm.agentes.dominio.Validacion;
import com.renaser.crm.renaser_crm.agentes.dominio.Validador;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeProyecto;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Procesa <b>una</b> tarea de la cola (spec 028): calcula las cifras, las guarda con su huella <b>antes</b> de llamar a la IA,
 * le pide el texto al analista, lo valida y deja la propuesta con su validación y su bitácora.
 *
 * <p>No abre una transacción alrededor de la llamada a la IA, que puede tardar minutos: cada paso se guarda por separado y
 * la tarea pasa a {@code EN_CURSO} antes de empezar. Si algo falla, la tarea queda {@code FALLIDA} con un motivo legible y
 * el resto del CRM sigue igual. Nunca se loguean cifras ni textos: solo ids y estados.
 *
 * <p>Si la huella del contexto es igual a la de la última propuesta de la tarea, no se llama a la IA
 * (salvo que se pidió «Regenerar»).
 */
@Service
public class ProcesarTareas {

    private static final Logger log = LoggerFactory.getLogger(ProcesarTareas.class);

    static final String MOTIVO_TOPE_MENSUAL = "Se pasó el tope de gasto mensual de agentes. Súbelo en la configuración y reintenta.";
    static final String MOTIVO_INTERRUMPIDA = "El reporte se interrumpió (el servidor se reinició o tardó demasiado). Reintenta.";
    private static final int CARACTERES_POR_TOKEN = 3;
    private static final int MAX_INSTRUCCIONES = 8000;

    private final RepositorioDeAgentes repositorio;
    private final ArmarContexto armarContexto;
    private final GuardarPropuestasDeMejora propuestasDeMejora;
    private final AnalistaDeProyecto analista;
    private final RegistrarDecision decisiones;
    private final Bitacora bitacora;
    private final AgentesProperties propiedades;
    private final ObjectMapper json;
    private final TransactionTemplate transaccion;
    private final Clock reloj;
    private final ZoneId zona;
    private final Validador validador = new Validador();

    public ProcesarTareas(RepositorioDeAgentes repositorio, ArmarContexto armarContexto,
                          GuardarPropuestasDeMejora propuestasDeMejora, AnalistaDeProyecto analista,
                          RegistrarDecision decisiones, Bitacora bitacora, AgentesProperties propiedades,
                          ObjectMapper json, PlatformTransactionManager gestor, Clock reloj, ZoneId zona) {
        this.repositorio = repositorio;
        this.armarContexto = armarContexto;
        this.propuestasDeMejora = propuestasDeMejora;
        this.analista = analista;
        this.decisiones = decisiones;
        this.bitacora = bitacora;
        this.propiedades = propiedades;
        this.json = json;
        this.transaccion = new TransactionTemplate(gestor);
        this.reloj = reloj;
        this.zona = zona;
    }

    /** El primer instante del mes calendario de Lima que contiene a {@code ahora}. */
    static Instant inicioDelMes(Instant ahora, ZoneId zona) {
        return ahora.atZone(zona).toLocalDate().withDayOfMonth(1).atStartOfDay(zona).toInstant();
    }

    /**
     * Toma la tarea pendiente más vieja y la procesa hasta el final.
     *
     * @return falso si no había ninguna pendiente
     */
    public boolean procesarSiguiente() {
        Instant ahora = reloj.instant();
        for (Tarea vieja : repositorio.enCursoDesde(ahora.minus(propiedades.enCursoMaximo()))) {
            if (repositorio.cambiarEstado(vieja.id(), EstadoTarea.EN_CURSO, EstadoTarea.FALLIDA, MOTIVO_INTERRUMPIDA, ahora)) {
                log.warn("agentes.tarea.interrumpida id={}", vieja.id());
            }
        }
        Optional<Tarea> siguiente = repositorio.siguientePendiente();
        if (siguiente.isEmpty()) {
            return false;
        }
        Tarea tarea = siguiente.get();
        if (!repositorio.reclamar(tarea.id(), ahora)) {
            return true; // otra instancia la tomó: hubo trabajo, no hace falta esperar al siguiente turno
        }
        try {
            ejecutar(tarea);
        } catch (RuntimeException e) {
            log.warn("agentes.tarea.error id={} tipo={}", tarea.id(), e.getClass().getSimpleName());
            terminar(tarea.id(), EstadoTarea.FALLIDA, "Falló por un error inesperado del CRM. Reintenta.");
        }
        return true;
    }

    private void ejecutar(Tarea tarea) {
        Instant ahora = reloj.instant();
        if (repositorio.gastoDesde(inicioDelMes(ahora, zona)).compareTo(propiedades.topeGastoMensualUsd()) >= 0) {
            terminar(tarea.id(), EstadoTarea.PAUSADA_POR_TOPE, MOTIVO_TOPE_MENSUAL);
            return;
        }
        Optional<ContextoDeTarea> armado = armarContexto.para(tarea);
        if (armado.isEmpty()) {
            terminar(tarea.id(), EstadoTarea.FALLIDA,
                    Tarea.MARCA.equals(tarea.alcanceTipo()) ? "La marca ya no existe." : "El evento ya no existe.");
            return;
        }
        ContextoDeTarea contexto = armado.get();
        FuenteDeCifras.Cifras c = contexto.cifras();
        var instrucciones = contexto.instrucciones();
        String texto = instrucciones.texto().length() > MAX_INSTRUCCIONES
                ? instrucciones.texto().substring(0, MAX_INSTRUCCIONES) : instrucciones.texto();

        String contenido = contenidoCanonico(tarea, contexto);
        String huella = Huella.sha256(contenido);
        if ((contenido.length() + texto.length()) / CARACTERES_POR_TOKEN > propiedades.topeTokensPorTarea()) {
            terminar(tarea.id(), EstadoTarea.FALLIDA, "El contexto pasa el tope de tokens por tarea (renaser.agentes.tope-tokens-por-tarea).");
            return;
        }

        // Las cifras y su huella quedan guardadas ANTES de llamar a la IA.
        UUID contextoId = UUID.randomUUID();
        repositorio.guardarContexto(contextoId, tarea.id(), contenido, huella, instrucciones.version(), ahora);

        if (!tarea.regenerar() && huella.equals(repositorio.huellaDeLaUltimaPropuesta(tarea.id()).orElse(null))) {
            log.info("agentes.tarea.misma_huella id={}: no se llama a la IA", tarea.id());
            terminar(tarea.id(), EstadoTarea.LISTA, null);
            return;
        }

        var peticion = new AnalistaDeProyecto.Peticion(tarea.id(), tarea.alcanceTipo(), tarea.alcanceId(), c.nombre(),
                tarea.desde(), tarea.hasta(), c.acceso().name(), c.cifras(), c.desglose(), texto, instrucciones.version(),
                contexto.maxPropuestas(), contexto.resultadosPrevios());
        var resultado = analista.analizar(peticion);
        if (!resultado.disponible()) {
            terminar(tarea.id(), EstadoTarea.FALLIDA, motivoLegible(resultado.motivo()));
            return;
        }

        List<BigDecimal> numeros = new ArrayList<>(c.cifras().values());
        c.desglose().forEach(f -> numeros.addAll(f.cifras().values()));
        Validacion validacion = validador.validar(resultado.texto(),
                new Validador.Alcance(c.nombre(), tarea.desde(), tarea.hasta(), c.acceso(), numeros));

        UUID propuestaId = UUID.randomUUID();
        BigDecimal costo = costoDe(resultado);
        transaccion.executeWithoutResult(s -> {
            Instant t = reloj.instant();
            repositorio.guardarPropuesta(new RepositorioDeAgentes.NuevaPropuesta(propuestaId, tarea.id(), contextoId,
                    resultado.texto(), resultado.proveedor(), resultado.modelo(), resultado.esfuerzo(),
                    resultado.tokensEntrada(), resultado.tokensSalida(), costo, t));
            bitacora.propuesta(tarea.id(), propuestaId, resultado.proveedor(), resultado.modelo(),
                    resultado.tokensEntrada(), resultado.tokensSalida(), costo);
            repositorio.guardarValidacion(UUID.randomUUID(), propuestaId, validacion.resultado(), validacion.regla().name(),
                    validacion.detalle(), t);
            bitacora.validacion(tarea.id(), propuestaId, validacion.resultado().name(), validacion.regla().name());
            if (validacion.resultado() == ResultadoValidacion.AUTOMATICO) {
                decisiones.registrarDe(propuestaId, tarea.id(), resultado.texto(), RegistrarDecision.APROBADA,
                        RegistrarDecision.SISTEMA);
            }
            if (Tarea.MARCA.equals(tarea.alcanceTipo())) {
                propuestasDeMejora.guardar(tarea, propuestaId, c, resultado.propuestas(), t);
            }
            repositorio.cambiarEstado(tarea.id(), EstadoTarea.EN_CURSO, EstadoTarea.LISTA, null, t);
        });
        log.info("agentes.tarea.lista id={} validacion={}", tarea.id(), validacion.resultado());
    }

    /**
     * El costo que informa el agente; si no viene (la clave de API a veces no lo trae), se estima con los tokens y los precios
     * configurables. Con la suscripción el costo es 0, aunque los tokens igual se cuentan.
     */
    BigDecimal costoDe(AnalistaDeProyecto.Resultado r) {
        if ("SUSCRIPCION".equals(r.proveedor())) {
            return BigDecimal.ZERO;
        }
        if (r.costoUsd() != null) {
            return r.costoUsd();
        }
        BigDecimal millon = BigDecimal.valueOf(1_000_000);
        BigDecimal entrada = BigDecimal.valueOf(r.tokensEntrada() == null ? 0 : r.tokensEntrada())
                .multiply(propiedades.precioEntradaUsdMtok());
        BigDecimal salida = BigDecimal.valueOf(r.tokensSalida() == null ? 0 : r.tokensSalida())
                .multiply(propiedades.precioSalidaUsdMtok());
        return entrada.add(salida).divide(millon, 6, java.math.RoundingMode.HALF_UP);
    }

    private void terminar(UUID tareaId, EstadoTarea estado, String motivo) {
        repositorio.cambiarEstado(tareaId, EstadoTarea.EN_CURSO, estado, motivo, reloj.instant());
    }

    /** El motivo del contrato del agente dicho para quien mira la consola. */
    static String motivoLegible(String motivo) {
        if (motivo == null) {
            return "El agente no está disponible.";
        }
        return switch (motivo) {
            case "sin_sesion" -> "La sesión de ChatGPT del agente no está iniciada.";
            case "sesion_vencida" -> "La sesión de ChatGPT del agente venció.";
            case "limite_plan" -> "El plan de ChatGPT llegó a su límite y no hay clave de respaldo.";
            case "sin_clave" -> "El agente no tiene clave de IA configurada.";
            case "timeout" -> "El agente tardó demasiado en responder.";
            case "modelo_no_disponible" -> "El modelo de IA configurado no está disponible en el agente.";
            case "salida_invalida" -> "El agente devolvió un texto que no cumple el formato.";
            default -> "El agente no está disponible.";
        };
    }

    /**
     * El contexto tal como se guarda y se hashea: claves ordenadas y números sin ceros de sobra, para que dos cálculos
     * iguales den la misma huella. Incluye la versión de las instrucciones: si cambian, hay que redactar de nuevo.
     */
    private String contenidoCanonico(Tarea t, ContextoDeTarea contexto) {
        FuenteDeCifras.Cifras c = contexto.cifras();
        String versionInstrucciones = contexto.instrucciones().version();
        Map<String, Object> raiz = new TreeMap<>();
        raiz.put("alcanceTipo", t.alcanceTipo());
        raiz.put("alcanceId", t.alcanceId().toString());
        raiz.put("nombre", c.nombre());
        raiz.put("desde", t.desde().toString());
        raiz.put("hasta", t.hasta().toString());
        raiz.put("acceso", c.acceso().name());
        raiz.put("cifras", ordenadas(c.cifras()));
        raiz.put("desglose", c.desglose().stream().map(f -> {
            Map<String, Object> fila = new TreeMap<>();
            fila.put("etiqueta", f.etiqueta());
            fila.put("cifras", ordenadas(f.cifras()));
            return fila;
        }).toList());
        raiz.put("instruccionesVersion", versionInstrucciones);
        if (contexto.maxPropuestas() > 0) {
            // Spec 032: si cambia cuántas propuestas se piden o cómo les fue a las anteriores, hay que redactar de nuevo.
            raiz.put("maxPropuestas", contexto.maxPropuestas());
            raiz.put("resultadosPrevios", contexto.resultadosPrevios().stream()
                    .map(r -> r.tipo() + "|" + r.veredicto() + "|" + r.cambio()).toList());
        }
        return json.writeValueAsString(raiz);
    }

    private static Map<String, Object> ordenadas(Map<String, BigDecimal> cifras) {
        Map<String, Object> m = new TreeMap<>();
        cifras.forEach((k, v) -> {
            BigDecimal n = v.stripTrailingZeros();
            m.put(k, n.scale() < 0 ? n.setScale(0) : n);
        });
        return m;
    }
}
