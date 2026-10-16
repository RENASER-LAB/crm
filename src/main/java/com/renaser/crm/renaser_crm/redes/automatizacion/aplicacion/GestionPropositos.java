package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RepositorioRedes.Cuenta;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RepositorioRedes.Proposito;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * «¿Qué hace esta cuenta?» (specs/016-proposito-por-cuenta). Guarda el propósito de cada cuenta de red, lo valida con
 * mensajes en llano y lo deja auditado. Cambiarlo sube la revisión de la cuenta: el portero lo lee en ≤ 60 s.
 *
 * <p>Sin fila la cuenta es {@code NINGUNO}: no contesta mensajes directos. <b>Falla seguro</b>: un propósito que ya no
 * se puede cumplir (campaña archivada, guía vacía) se publica como no válido y el portero aplica {@code NINGUNO}.
 */
@Service
public class GestionPropositos {

    static final String ACTOR = "consola";
    static final int PREGUNTAS_MAX = 20;
    static final int GUIA_MAX = 1000;

    public record Pregunta(String pregunta, String respuesta) {
    }

    /** {@code RedPropositoEntrada} del contrato. */
    public record Entrada(String tipo, UUID campanaId, String texto, String boton, String guia, List<Pregunta> preguntas) {
    }

    /** {@code RedProposito} del contrato: lo guardado más si todavía se puede cumplir. */
    public record Vista(String tipo, UUID campanaId, String campanaNombre, String campanaCodigo, String texto, String boton,
                        String guia, List<Pregunta> preguntas, boolean valido, String motivo) {
        /** Lo que el resolutor necesita saber de la cuenta. */
        public ResolucionDeFlujo.CuentaProposito paraResolver() {
            return new ResolucionDeFlujo.CuentaProposito(tipo, valido, campanaCodigo);
        }
    }

    private final RepositorioRedes repositorio;
    private final Revisiones revisiones;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final Clock reloj;

    public GestionPropositos(RepositorioRedes repositorio, Revisiones revisiones, AuditoriaService auditoria, ObjectMapper json,
                             Clock reloj) {
        this.repositorio = repositorio;
        this.revisiones = revisiones;
        this.auditoria = auditoria;
        this.json = json;
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ lectura

    /** El propósito de la cuenta; {@code NINGUNO} (válido) si nunca se eligió. */
    public Vista de(UUID cuentaId) {
        return repositorio.proposito(cuentaId).map(this::vista).orElseGet(GestionPropositos::sinElegir);
    }

    /** Los propósitos elegidos, por cuenta (las que no están, son {@code NINGUNO}). */
    public Map<UUID, Vista> elegidos() {
        Map<UUID, Vista> salida = new LinkedHashMap<>();
        for (Proposito p : repositorio.propositos()) salida.put(p.cuentaId(), vista(p));
        return salida;
    }

    static Vista sinElegir() {
        return new Vista(ResolucionDeFlujo.NINGUNO, null, null, null, null, null, null, List.of(), true, null);
    }

    Vista vista(Proposito p) {
        String nombre = null;
        String codigo = null;
        String estado = null;
        if (p.campanaId() != null) {
            nombre = repositorio.nombreDeCampana(p.campanaId()).orElse(null);
            codigo = repositorio.codigoDeCampana(p.campanaId()).orElse(null);
            estado = repositorio.estadoDeCampana(p.campanaId()).orElse(null);
        }
        List<Pregunta> preguntas = leerPreguntas(p.preguntas());
        String motivo = motivoNoValido(p, nombre, estado, preguntas);
        return new Vista(p.tipo(), p.campanaId(), nombre, motivo == null ? codigo : null, p.texto(), p.boton(), p.guia(), preguntas,
                motivo == null, motivo);
    }

    private static String motivoNoValido(Proposito p, String nombre, String estadoCampana, List<Pregunta> preguntas) {
        String tipo = p.tipo();
        boolean usaCampana = ResolucionDeFlujo.EVENTO.equals(tipo) || (ResolucionDeFlujo.SOLO_ENLACE.equals(tipo) && p.campanaId() != null);
        if (usaCampana) {
            if (p.campanaId() == null) return "Falta elegir la campaña de esta cuenta.";
            if (estadoCampana == null) return "La campaña de esta cuenta ya no existe.";
            if (!"ACTIVA".equals(estadoCampana)) return "La campaña «" + nombre + "» está archivada.";
        }
        if (ResolucionDeFlujo.GENERICO.equals(tipo) && (p.guia() == null || p.guia().isBlank())) {
            return "Falta escribir qué hace esta cuenta (la guía).";
        }
        return null;
    }

    private List<Pregunta> leerPreguntas(String texto) {
        try {
            return json.readValue(texto == null || texto.isBlank() ? "[]" : texto, new TypeReference<List<Pregunta>>() { });
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    // ------------------------------------------------------------------ escritura

    public Vista cambiar(UUID cuentaId, Entrada e) {
        Limpia l = validar(e);
        return revisiones.cambio(revision -> {
            Cuenta c = repositorio.cuenta(cuentaId).filter(x -> !x.tombstone())
                    .orElseThrow(() -> new RecursoNoEncontradoException("Esa cuenta ya no existe."));
            if ("TIKTOK".equals(c.red())) {
                throw new ErroresRedes.Invalido("tipo", "TikTok solo entrega el enlace a WhatsApp: no tiene propósito.");
            }
            Vista antes = de(cuentaId);
            var ahora = reloj.instant().truncatedTo(ChronoUnit.MICROS);
            // La revisión de la cuenta sube: así el portero lee el cambio en su próxima pasada.
            repositorio.actualizar(new Cuenta(c.id(), c.red(), c.idExterno(), c.usuario(), c.estado(), c.credencialCifrada(),
                    c.kid(), c.venceEn(), c.webhookSuscrito(), c.limites(), c.activa(), c.sondeo(), revision,
                    c.saludVerificadaEn(), c.ultimoError(), c.tombstone(), c.creadaEn(), ahora, c.idPagina()));
            repositorio.guardarProposito(new Proposito(cuentaId, l.tipo, l.campanaId, l.texto, l.boton, l.guia,
                    json.writeValueAsString(l.preguntas), ACTOR, ahora));
            Vista despues = de(cuentaId);
            Map<String, Object> detalle = new LinkedHashMap<>();
            detalle.put("antes", antes.tipo());
            detalle.put("despues", despues.tipo());
            detalle.put("campana", despues.campanaCodigo());
            detalle.put("revision", revision);
            auditoria.registrar(ACTOR, Acciones.RED_CUENTA_PROPOSITO, ConexionCuentas.ENTIDAD, cuentaId, null,
                    json.writeValueAsString(detalle));
            return despues;
        });
    }

    private record Limpia(String tipo, UUID campanaId, String texto, String boton, String guia, List<Pregunta> preguntas) {
    }

    private Limpia validar(Entrada e) {
        if (e == null) throw new ErroresRedes.Invalido("tipo", "Elige qué hace esta cuenta.");
        Map<String, String> err = new LinkedHashMap<>();
        String tipo = e.tipo() == null ? "" : e.tipo().strip().toUpperCase(java.util.Locale.ROOT);
        if (!ResolucionDeFlujo.TIPOS.contains(tipo)) err.put("tipo", "Elige qué hace esta cuenta.");
        UUID campana = e.campanaId();
        boolean pideCampana = ResolucionDeFlujo.EVENTO.equals(tipo);
        boolean aceptaCampana = pideCampana || ResolucionDeFlujo.SOLO_ENLACE.equals(tipo);
        if (pideCampana && campana == null) err.put("campanaId", "Elige la campaña de esta cuenta.");
        if (aceptaCampana && campana != null) {
            Optional<String> estado = repositorio.estadoDeCampana(campana);
            if (estado.isEmpty()) err.put("campanaId", "Esa campaña ya no existe.");
            else if (!"ACTIVA".equals(estado.get())) err.put("campanaId", "Esa campaña está archivada: elige una activa.");
        }
        String texto = vacioANull(e.texto());
        String boton = vacioANull(e.boton());
        if (texto != null && texto.length() > 500) err.put("texto", "El mensaje es muy largo: hasta 500 letras.");
        if (boton != null && boton.length() > 20) err.put("boton", "El botón admite hasta 20 letras.");
        String guia = vacioANull(e.guia());
        if (guia != null && guia.length() > GUIA_MAX) err.put("guia", "La guía es muy larga: hasta 1000 letras.");
        List<Pregunta> preguntas = new ArrayList<>();
        for (Pregunta p : e.preguntas() == null ? List.<Pregunta>of() : e.preguntas()) {
            if (p == null) continue;
            String q = vacioANull(p.pregunta());
            String r = vacioANull(p.respuesta());
            if (q == null && r == null) continue;
            if (q == null || r == null) {
                err.put("preguntas", "Cada pregunta frecuente necesita la pregunta y su respuesta.");
                break;
            }
            if (q.length() > 200 || r.length() > 600) {
                err.put("preguntas", "Una pregunta frecuente es muy larga: hasta 200 letras la pregunta y 600 la respuesta.");
                break;
            }
            preguntas.add(new Pregunta(q, r));
        }
        if (preguntas.size() > PREGUNTAS_MAX) err.put("preguntas", "Hasta 20 preguntas frecuentes.");
        if (ResolucionDeFlujo.GENERICO.equals(tipo) && guia == null) {
            err.put("guia", "Escribe qué hace esta cuenta y qué no hace: es lo único que la IA podrá usar.");
        }
        if (!err.isEmpty()) throw new ErroresRedes.Invalido(err);
        boolean esSolo = ResolucionDeFlujo.SOLO_ENLACE.equals(tipo);
        boolean esGenerico = ResolucionDeFlujo.GENERICO.equals(tipo);
        // Cada tipo guarda solo lo suyo: lo demás se descarta para que no quede un dato viejo escondido.
        return new Limpia(tipo, aceptaCampana ? campana : null, esSolo ? texto : null, esSolo ? boton : null,
                esGenerico ? guia : null, esGenerico ? preguntas : List.of());
    }

    private static String vacioANull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
