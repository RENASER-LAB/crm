package com.renaser.crm.renaser_crm.coach.aplicacion;

import com.renaser.crm.renaser_crm.coach.dominio.Cambio;
import com.renaser.crm.renaser_crm.coach.dominio.CambioPropuesto;
import com.renaser.crm.renaser_crm.coach.dominio.Informe;
import com.renaser.crm.renaser_crm.coach.dominio.TipoDeCambio;
import com.renaser.crm.renaser_crm.coach.dominio.ValidadorDeCambios;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.ports.DocumentosDelAgente;
import com.renaser.crm.renaser_crm.shared.ports.ExperimentosDeLaMarca;
import com.renaser.crm.renaser_crm.shared.ports.RedactorDelInforme;
import com.renaser.crm.renaser_crm.shared.ports.VariantesDePaso;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Procesa <b>un</b> informe de la cola (spec 043, FR-18 a FR-22 y FR-38): arma las cifras (las guarda con su huella <b>antes</b> de llamar al modelo),
 * pide los cambios al redactor, revisa cada uno con el Validador puro y guarda hasta 3 con su versión base. Sin modelo (apagado, sin sesión, sin plan)
 * el informe sale {@code SIN_MODELO} solo con cifras y el motivo escrito: <b>nunca</b> cae a la clave de pago. Al tope diario queda {@code PAUSADO_POR_TOPE}.
 * Nunca se loguean cifras ni textos.
 */
@Service
public class ProcesarInformes {

    private static final Logger log = LoggerFactory.getLogger(ProcesarInformes.class);
    static final String MOTIVO_INTERRUMPIDO = "El informe se interrumpió (el servidor se reinició o tardó demasiado). Pídelo de nuevo.";

    private final RepositorioDelCoach repositorio;
    private final ArmarContextoDelCoach armar;
    private final RedactorDelInforme redactor;
    private final DocumentosDelAgente documentos;
    private final ExperimentosDeLaMarca experimentos;
    private final VariantesDePaso variantes;
    private final CoachProperties propiedades;
    private final TransactionTemplate transaccion;
    private final Clock reloj;
    private final ZoneId zona;

    ProcesarInformes(RepositorioDelCoach repositorio, ArmarContextoDelCoach armar, RedactorDelInforme redactor, DocumentosDelAgente documentos,
                     ExperimentosDeLaMarca experimentos, VariantesDePaso variantes, CoachProperties propiedades, PlatformTransactionManager gestor,
                     Clock reloj, ZoneId zona) {
        this.repositorio = repositorio;
        this.armar = armar;
        this.redactor = redactor;
        this.documentos = documentos;
        this.experimentos = experimentos;
        this.variantes = variantes;
        this.propiedades = propiedades;
        this.transaccion = new TransactionTemplate(gestor);
        this.reloj = reloj;
        this.zona = zona;
    }

    /** @return falso si no había ninguno pendiente */
    public boolean procesarSiguiente() {
        Instant ahora = reloj.instant();
        repositorio.cerrarInterrumpidos(ahora.minus(propiedades.enCursoMaximo()), MOTIVO_INTERRUMPIDO, ahora);
        Optional<Informe> siguiente = repositorio.siguientePendiente();
        if (siguiente.isEmpty()) return false;
        Informe informe = siguiente.get();
        if (!repositorio.reclamar(informe.id(), ahora)) return true; // otra instancia la tomó
        try {
            ejecutar(informe);
        } catch (RuntimeException e) {
            log.warn("coach.informe.error id={} tipo={}", informe.id(), e.getClass().getSimpleName());
            terminar(informe.id(), Informe.Estado.FALLIDO, "Falló por un error inesperado del CRM. Pídelo de nuevo.", null);
        }
        return true;
    }

    private void ejecutar(Informe informe) {
        Instant ahora = reloj.instant();
        if (repositorio.gastoDesde(ahora.atZone(zona).toLocalDate().atStartOfDay(zona).toInstant()).compareTo(propiedades.topeDiarioUsd()) >= 0) {
            terminar(informe.id(), Informe.Estado.PAUSADO_POR_TOPE, GenerarInforme.MOTIVO_TOPE, null);
            return;
        }
        var armado = armar.armar(informe.marcaId(), informe.desde(), informe.hasta());
        if (armado.isEmpty()) {
            terminar(informe.id(), Informe.Estado.FALLIDO, "La marca ya no existe.", null);
            return;
        }
        ContextoDelCoach contexto = armado.get();
        // Las cifras y su huella quedan guardadas ANTES de llamar al modelo.
        repositorio.guardarContexto(informe.id(), contexto.json(), ArmarContextoDelCoach.huella(contexto), ahora);
        if (!repositorio.interruptores(informe.marcaId()).informe()) {
            terminar(informe.id(), Informe.Estado.SIN_MODELO, "El informe con modelo está apagado para esta marca: solo se muestran las cifras.", null);
            return;
        }
        var peticion = new RedactorDelInforme.Peticion(informe.id(), informe.marcaId(), contexto.marcaNombre(), informe.desde(), informe.hasta(), contexto.cifras(),
                contexto.objeciones(), contexto.motivosDePase(), contexto.instrucciones() == null ? "" : contexto.instrucciones(),
                contexto.instruccionesVersion(), contexto.experimentos(), contexto.resultadosPrevios(), propiedades.maxCambios(), contexto.documentos());
        var resultado = redactor.redactar(peticion);
        if (!resultado.disponible()) {
            terminar(informe.id(), Informe.Estado.SIN_MODELO, motivoLegible(resultado.motivo()), null);
            return;
        }
        List<Cambio> cambios = new ArrayList<>();
        for (var propuesto : ValidadorDeCambios.limitar(resultado.cambios())) {
            cambios.add(construir(informe, contexto, cambios.size() + 1, propuesto));
        }
        transaccion.executeWithoutResult(s -> {
            cambios.forEach(repositorio::insertarCambio);
            repositorio.guardarResultado(informe.id(), new RepositorioDelCoach.Resultado(Informe.Estado.LISTO, null, resultado.resumen(), resultado.proveedor(),
                    resultado.modelo(), resultado.tokensEntrada(), resultado.tokensSalida(), costo(resultado)), reloj.instant());
        });
        log.info("coach.informe.listo id={} cambios={}", informe.id(), cambios.size());
    }

    /** Con la suscripción el costo es 0 aunque los tokens se cuenten; con otra cosa, lo que informe el agente. */
    private static BigDecimal costo(RedactorDelInforme.Resultado r) {
        return "SUSCRIPCION".equals(r.proveedor()) || r.costoUsd() == null ? BigDecimal.ZERO : r.costoUsd();
    }

    /**
     * El CRM, no el modelo, fija el «antes», el objetivo y la versión base: lo que rige hoy. Lo que el modelo diga de eso se ignora. Un objetivo
     * que no existe o una ganadora que no hay dejan el cambio BLOQUEADO (solo se puede descartar).
     */
    private Cambio construir(Informe informe, ContextoDelCoach contexto, int orden, RedactorDelInforme.CambioIA ia) {
        String objetivo = ia.objetivo() == null || ia.objetivo().isBlank() ? null : ia.objetivo().strip();
        String antes = null;
        String despues = ia.despues();
        Integer base = null;
        String bloqueo = null;
        var tipo = TipoDeCambio.de(ia.tipo());
        if (tipo.isPresent()) {
            switch (tipo.get()) {
                case INSTRUCCIONES_DEL_AGENTE -> {
                    objetivo = null;
                    if (contexto.instruccionesVersion() == null) bloqueo = "SIN_VERSION_BASE";
                    antes = contexto.instrucciones();
                    base = contexto.instruccionesVersion();
                }
                case DOCUMENTO_DEL_CEREBRO -> {
                    if (objetivo != null) {
                        var doc = uuid(objetivo).flatMap(id -> documentos.ver(informe.marcaId(), id));
                        if (doc.isEmpty()) bloqueo = "OBJETIVO_INEXISTENTE";
                        else {
                            antes = doc.get().texto();
                            base = doc.get().revision();
                        }
                    }
                }
                case VARIANTE_GANADORA -> {
                    var exp = uuid(objetivo).flatMap(experimentos::experimento).filter(e -> e.marcaId().equals(informe.marcaId()));
                    if (exp.isEmpty() || exp.get().ganadora() == null || exp.get().campanaId() == null) bloqueo = "SIN_GANADORA";
                    else {
                        var e = exp.get();
                        antes = "A: " + e.varianteA() + "\nB: " + e.varianteB();
                        despues = e.ganadora() == 0 ? e.varianteA() : e.varianteB();
                        base = variantes.versionVigente(e.campanaId()).orElse(null);
                    }
                }
            }
        }
        var propuesto = new CambioPropuesto(ia.tipo(), objetivo, ia.titulo(), antes, despues, ia.datoCifra(), ia.datoValor(), ia.resultadoEsperado());
        var dictamen = bloqueo != null ? new ValidadorDeCambios.Resultado("BLOQUEADO", bloqueo, null) : ValidadorDeCambios.validar(propuesto, contexto.cifras());
        String titulo = ia.titulo() == null || ia.titulo().isBlank() ? "Cambio propuesto" : ia.titulo().strip();
        return fila(informe, orden, propuesto, titulo.length() > 120 ? titulo.substring(0, 120) : titulo, dictamen, base);
    }

    private static Cambio fila(Informe informe, int orden, CambioPropuesto p, String titulo, ValidadorDeCambios.Resultado d, Integer base) {
        String tipo = p.tipo() == null || p.tipo().isBlank() ? "SIN_TIPO" : p.tipo().strip();
        return new Cambio(Uuid7.nuevo(), informe.id(), orden, tipo.length() > 60 ? tipo.substring(0, 60) : tipo, p.objetivo(), titulo, p.antes(),
                p.despues() == null || p.despues().isBlank() ? "(vacío)" : p.despues(), p.datoCifra(), p.datoValor(),
                p.resultadoEsperado() == null || p.resultadoEsperado().isBlank() ? "(sin resultado esperado)" : p.resultadoEsperado(), d.validacion(), d.regla(),
                d.detalle(), Cambio.Estado.PENDIENTE, base, null, null, null, null, null, null);
    }

    private static Optional<UUID> uuid(String texto) {
        try {
            return texto == null ? Optional.empty() : Optional.of(UUID.fromString(texto));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private void terminar(UUID id, Informe.Estado estado, String motivo, String resumen) {
        repositorio.guardarResultado(id, new RepositorioDelCoach.Resultado(estado, motivo, resumen, null, null, null, null, BigDecimal.ZERO), reloj.instant());
    }

    /** El motivo del contrato del agente dicho para quien mira la consola. */
    static String motivoLegible(String motivo) {
        if (motivo == null) return "El agente no está disponible: el informe sale solo con las cifras.";
        return switch (motivo) {
            case "sin_sesion" -> "La sesión de ChatGPT del agente no está iniciada: el informe sale solo con las cifras.";
            case "sesion_vencida" -> "La sesión de ChatGPT del agente venció: el informe sale solo con las cifras.";
            case "limite_plan" -> "El plan de ChatGPT llegó a su límite: el informe sale solo con las cifras (no se usa clave de pago).";
            case "timeout" -> "El agente tardó demasiado en responder: el informe sale solo con las cifras.";
            case "salida_invalida" -> "El agente devolvió un texto que no cumple el formato: el informe sale solo con las cifras.";
            case "datos_personales" -> "El agente detectó un celular, un correo o un documento en las instrucciones o los documentos: no se envió nada al modelo y el informe sale solo con las cifras.";
            default -> "El agente no está disponible: el informe sale solo con las cifras.";
        };
    }
}
