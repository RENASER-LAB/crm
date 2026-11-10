package com.renaser.crm.renaser_crm.seguimiento.web;

import com.renaser.crm.renaser_crm.seguimiento.aplicacion.ConsultarSeguimiento.Detalle;
import com.renaser.crm.renaser_crm.seguimiento.dominio.Etiqueta;
import com.renaser.crm.renaser_crm.seguimiento.dominio.ReglaDeSeguimiento;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Un caso de la bandeja de Seguimiento tal como lo ve la consola (espejo de {@code Caso} en {@code openapi-crm.yaml}). */
public record CasoResponse(UUID id, String nombre, String telefono, Ref marca, Ref evento, String acceso, String etapa,
                           Instant ofrecidoEn, Instant ultimaActividad, Puntaje puntaje, List<EtiquetaR> etiquetas,
                           String estado, Borrador borrador, boolean verificarPago, Validacion validacion,
                           String motivoBloqueo, UltimoEnvio ultimoEnvio, String tomadoPor, Instant tomadoEn,
                           Instant analizadoEn, boolean analisisEnCola, List<ComentarioR> comentarios) {

    public record Ref(UUID id, String nombre) {
    }

    public record Aporte(String senal, String etiqueta, int puntos, int maximo) {
    }

    public record Puntaje(int base, int ajuste, int total, String motivoAjuste, Instant calculadoEn, List<Aporte> desglose) {
    }

    public record EtiquetaR(String codigo, String texto, String frase) {
    }

    public record Borrador(String texto, String modalidad, String plantilla) {
    }

    public record Validacion(String resultado, String regla, String descripcion, String detalle) {
    }

    public record UltimoEnvio(String resultado, String motivo, Instant en) {
    }

    public record ComentarioR(String autor, String texto, Instant creadoEn) {
    }

    private static final String[] SENALES = {"RESPUESTA_SI", "ETAPA_DIA", "ESCRIBIO_RECIENTE", "ASISTIO_ANTES",
            "PAGO_PENDIENTE", "POCOS_CUPOS", "CUENTA_QUE_CONVIERTE"};
    private static final String[] TEXTOS = {"Respondió que sí al mensaje", "Llegó a elegir su día en la landing",
            "Escribió o llenó la landing hace poco", "Asistió a un evento anterior", "Tiene un pago pendiente",
            "Quedan pocos cupos", "Vino por una cuenta que convierte bien"};

    public static CasoResponse de(Detalle d, ObjectMapper json) {
        var f = d.fila();
        var p = f.puntaje();
        var c = f.caso();
        List<Aporte> desglose = new ArrayList<>();
        for (JsonNode n : json.readTree(p.desglose())) {
            String senal = n.path("senal").asString();
            desglose.add(new Aporte(senal, textoDe(senal), n.path("puntos").asInt(), n.path("maximo").asInt()));
        }
        List<EtiquetaR> etiquetas = new ArrayList<>();
        for (JsonNode n : json.readTree(p.etiquetas())) {
            String codigo = n.path("codigo").asString();
            etiquetas.add(new EtiquetaR(codigo, Etiqueta.deCodigo(codigo).map(Etiqueta::texto).orElse(codigo),
                    n.path("frase").asString()));
        }
        Borrador borrador = c.borrador() == null ? null : new Borrador(c.borrador(), c.modalidad(),
                "PLANTILLA".equals(c.modalidad()) ? "seguimiento_interes" : null);
        Validacion validacion = c.validacion() == null ? null
                : new Validacion(c.validacion(), c.regla(), descripcion(c.regla()), c.detalle());
        UltimoEnvio envio = c.envioResultado() == null ? null : new UltimoEnvio(c.envioResultado(), c.envioMotivo(), c.envioEn());
        return new CasoResponse(f.interesadoId(), f.nombre(), f.telefono(), new Ref(f.marcaId(), f.marcaNombre()),
                new Ref(f.eventoId(), f.eventoNombre()), f.acceso(), f.etapa(), f.ofrecidoEn(), f.ultimaActividad(),
                new Puntaje(p.base(), p.ajuste(), Math.max(0, Math.min(100, p.base() + p.ajuste())), p.motivoAjuste(),
                        p.calculadoEn(), desglose),
                etiquetas, c.estado().name(), borrador, c.verificarPago(), validacion, c.motivoBloqueo(), envio,
                c.tomadoPor(), c.tomadoEn(), c.analizadoEn(), c.analisisPedidoEn() != null,
                d.comentarios().stream().map(x -> new ComentarioR(x.autor(), x.texto(), x.creadoEn())).toList());
    }

    private static String textoDe(String senal) {
        for (int i = 0; i < SENALES.length; i++) {
            if (SENALES[i].equals(senal)) {
                return TEXTOS[i];
            }
        }
        return senal;
    }

    private static String descripcion(String regla) {
        if ("IA_NO_DISPONIBLE".equals(regla)) {
            return "La IA no respondió: queda el puntaje base";
        }
        try {
            return ReglaDeSeguimiento.valueOf(regla).descripcion();
        } catch (IllegalArgumentException | NullPointerException e) {
            return regla;
        }
    }
}
