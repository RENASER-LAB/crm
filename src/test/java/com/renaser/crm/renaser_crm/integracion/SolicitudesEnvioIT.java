package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.conversationclient.JsonContrato;
import com.renaser.crm.renaser_crm.conversationclient.RuteoDeEnvios;
import com.renaser.crm.renaser_crm.conversationclient.SolicitudesEnvio;
import com.renaser.crm.renaser_crm.shared.ports.MediaAdjunto;
import com.renaser.crm.renaser_crm.shared.ports.MedioPorEnlace;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ClaveDeEnvio;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.RutaDeSalida;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * T023: traducción de cada productor del CRM a la {@code SolicitudEnvio} del contrato, fila por
 * fila de la matriz de paridad (PAR-02..PAR-09), sin enviar nada. La puerta de entrada real (gate,
 * fases) la prueba {@code EmisorUnicoIT}.
 */
class SolicitudesEnvioIT extends PruebaDeIntegracion {
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-000000000301");
    static final String V7 = "[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}";
    static final Set<String> CAMPOS = Set.of("request_id", "account_id", "origin", "subject_ref", "content",
            "authorization_ref", "valid_until", "correlation_id", "conversation_id", "expected_revision");
    @Autowired SolicitudesEnvio traductor;
    @Autowired JsonContrato contrato;
    @Autowired ObjectMapper json;

    List<SolicitudesEnvio.Solicitud> traducir(PeticionEnvio p) {
        var lista = traductor.traducir(p, CUENTA);
        lista.forEach(s -> {
            JsonNode n = s.cuerpo();
            assertThat(n.propertyNames()).containsExactlyInAnyOrderElementsOf(CAMPOS);
            for (String k : List.of("request_id", "account_id", "correlation_id", "conversation_id")) assertThat(n.path(k).asString()).matches(V7);
            assertThat(n.path("authorization_ref").path("id").asString()).matches(V7);
            JsonNode sujeto = n.path("subject_ref");
            assertThat(sujeto.propertyNames()).containsExactlyInAnyOrder("account_id", "interlocutor", "conversation_id",
                    "message_id", "provider_message_id", "occurred_at", "evidence_hash");
            assertThat(sujeto.path("interlocutor").asString()).matches("[0-9]{5,20}");
            assertThat(sujeto.path("message_id").asString()).matches(V7);
            assertThat(Instant.parse(n.path("valid_until").asString())).isAfter(Instant.parse(sujeto.path("occurred_at").asString()));
            assertThat(s.requestId().toString()).isEqualTo(n.path("request_id").asString());
        });
        return lista;
    }

    @Test
    void par02InscripcionPorChatEsRespuestaDeInscripcionConClaveDelTurno() {
        var dos = ClaveDeEnvio.enTurno("wamid.par02", () -> List.of(
                traducir(ClaveDeEnvio.asignar(PeticionEnvio.texto(null, "+51999999401", "¿Cómo te llamas?", OrigenEnvio.INSCRIPCION))).getFirst(),
                traducir(ClaveDeEnvio.asignar(PeticionEnvio.texto(null, "+51999999401", "Gracias", OrigenEnvio.INSCRIPCION))).getFirst()));
        assertThat(dos.get(0).clave()).isEqualTo("respuesta:wamid.par02:0");
        assertThat(dos.get(1).clave()).isEqualTo("respuesta:wamid.par02:1");
        JsonNode n = dos.get(0).cuerpo();
        assertThat(n.path("origin").asString()).isEqualTo("INSCRIPCION");
        assertThat(n.path("content").path("type").asString()).isEqualTo("text");
        assertThat(n.path("content").path("body").asString()).isEqualTo("¿Cómo te llamas?");
        assertThat(n.path("subject_ref").path("provider_message_id").asString()).isEqualTo("wamid.par02");
        assertThat(n.path("subject_ref").path("interlocutor").asString()).isEqualTo("51999999401");
        assertThat(dos.get(0).requestId()).isNotEqualTo(dos.get(1).requestId());
    }

    @Test
    void par03LaEntradaConQrViajaComoPlantillaConCabeceraDeImagenEnBytes() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 1, 2, 3};
        PeticionEnvio qr = PeticionEnvio.plantillaConImagen(UUID.randomUUID(), "+51999999402", "entrada_evento", List.of("Rosa", "5 oct"),
                MediaAdjunto.png(png, "qr.png"), OrigenEnvio.AGENDA).conClave("agenda:qr-1", Instant.now());
        JsonNode c = traducir(qr).getFirst().cuerpo().path("content");
        assertThat(c.path("type").asString()).isEqualTo("template");
        assertThat(c.path("name").asString()).isEqualTo("entrada_evento");
        assertThat(c.path("variables").path("2").asString()).isEqualTo("5 oct");
        JsonNode cabecera = c.path("header_image");
        assertThat(cabecera.path("mime").asString()).isEqualTo("image/png");
        assertThat(java.util.Base64.getDecoder().decode(cabecera.path("data_base64").asString())).isEqualTo(png);
        assertThat(cabecera.path("sha256").asString()).isEqualTo(JsonContrato.sha256(png));
        // Nunca una URL: el servicio guarda los bytes como medio privado.
        assertThat(c.toString()).doesNotContain("http");

        PeticionEnvio jpg = PeticionEnvio.plantillaConImagen(UUID.randomUUID(), "+51999999402", "entrada_evento", List.of("Rosa"),
                new MediaAdjunto(png, "image/jpeg", "qr.jpg"), OrigenEnvio.AGENDA).conClave("agenda:qr-2", Instant.now());
        assertThatThrownBy(() -> traductor.traducir(jpg, CUENTA)).hasMessage("imagen_no_png");
    }

    @Test
    void laEntradaDeUnDiaLlevaElPayloadDeSusBotonesConElDia() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 1, 2, 3};
        String dia = UUID.randomUUID().toString();
        PeticionEnvio entrada = PeticionEnvio.plantillaConImagen(UUID.randomUUID(), "+51999999402", "entrada_dia",
                        List.of("Rosa", "Encuentro", "Jueves 30 de octubre, 6:00 p. m."), MediaAdjunto.png(png, "qr.png"),
                        OrigenEnvio.AGENDA)
                .conBotones(List.of("CONFIRMO_DIA:" + dia, "NO_PODRE_DIA:" + dia)).conClave("agenda:qr-3", Instant.now());

        JsonNode c = traducir(entrada).getFirst().cuerpo().path("content");

        assertThat(c.path("name").asString()).isEqualTo("entrada_dia");
        assertThat(c.path("quick_replies")).hasSize(2);
        assertThat(c.path("quick_replies").get(0).asString()).isEqualTo("CONFIRMO_DIA:" + dia);
        assertThat(c.path("quick_replies").get(1).asString()).isEqualTo("NO_PODRE_DIA:" + dia);
        // Sin botones con payload, la plantilla viaja como siempre (sin el campo).
        PeticionEnvio sinBotones = PeticionEnvio.plantillaConImagen(UUID.randomUUID(), "+51999999402", "entrada_evento",
                List.of("Rosa"), MediaAdjunto.png(png, "qr.png"), OrigenEnvio.AGENDA).conClave("agenda:qr-4", Instant.now());
        assertThat(traducir(sinBotones).getFirst().cuerpo().path("content").has("quick_replies")).isFalse();
        PeticionEnvio demasiados = PeticionEnvio.plantillaConImagen(UUID.randomUUID(), "+51999999402", "entrada_dia",
                        List.of("Rosa"), MediaAdjunto.png(png, "qr.png"), OrigenEnvio.AGENDA)
                .conBotones(List.of("a", "b", "c", "d")).conClave("agenda:qr-5", Instant.now());
        assertThatThrownBy(() -> traductor.traducir(demasiados, CUENTA)).hasMessage("plantilla_demasiados_botones");
    }

    @Test
    void par04ConfirmacionDeAgendaEsPlantillaConVariablesEnOrden() {
        Instant programado = Instant.parse("2026-10-04T13:00:00Z");
        PeticionEnvio p = PeticionEnvio.plantilla(UUID.randomUUID(), "+51999999403", "confirmacion_registro",
                List.of("Rosa", "Congreso", "5 de octubre"), OrigenEnvio.AGENDA).conClave("agenda:fila-1", programado);
        JsonNode n = traducir(p).getFirst().cuerpo();
        assertThat(n.path("origin").asString()).isEqualTo("AGENDA");
        assertThat(n.path("content").path("type").asString()).isEqualTo("template");
        assertThat(n.path("content").path("name").asString()).isEqualTo("confirmacion_registro");
        assertThat(n.path("content").path("language").asString()).matches("[a-z]{2,3}(_[A-Z]{2})?");
        assertThat(n.path("content").path("variables").path("1").asString()).isEqualTo("Rosa");
        assertThat(n.path("content").path("variables").path("3").asString()).isEqualTo("5 de octubre");
        // Fechas del envío lógico, no del intento: la hora programada y su vigencia.
        assertThat(n.path("subject_ref").path("occurred_at").asString()).isEqualTo("2026-10-04T13:00:00Z");
        assertThat(n.path("valid_until").asString()).isEqualTo("2026-10-04T19:00:00Z");
        assertThat(n.path("subject_ref").path("provider_message_id").asString()).isEqualTo("crm:agenda:fila-1");
    }

    @Test
    void entregaPagadaViajaComoAgendaConLaVigenciaDeLaAgenda() {
        Instant programado = Instant.parse("2026-10-04T13:00:00Z");
        PeticionEnvio agenda = PeticionEnvio.plantilla(UUID.randomUUID(), "+51999999404", "entrada_evento",
                List.of("Rosa"), OrigenEnvio.AGENDA).conClave("agenda:fila-pagada", programado);
        PeticionEnvio pagada = PeticionEnvio.plantilla(UUID.randomUUID(), "+51999999404", "entrada_evento",
                List.of("Rosa"), OrigenEnvio.ENTREGA_PAGADA).conClave("agenda:fila-pagada", programado);

        JsonNode n = traducir(pagada).getFirst().cuerpo();

        // Para el servicio de conversación es un envío de trámite como la entrada de la agenda: mismo horario de contacto.
        assertThat(n.path("origin").asString()).isEqualTo("AGENDA");
        assertThat(n.path("valid_until").asString()).isEqualTo(traducir(agenda).getFirst().cuerpo().path("valid_until").asString());
    }

    @Test
    void par05MenuBotonesYListaConIdsYPinComoSegundaSolicitud() {
        var botones = MensajeInteractivo.conBotones("¿Qué quieres hacer?", List.of(
                MensajeInteractivo.Opcion.de("menu:ubicacion", "📍 Cómo llegar al evento hoy"),
                MensajeInteractivo.Opcion.de("menu:horario", "Horario")));
        JsonNode menu = traducir(PeticionEnvio.interactivo(null, "+51999999404", botones, OrigenEnvio.MENU)
                .conClave("respuesta:wamid.par05:0", Instant.now())).getFirst().cuerpo();
        assertThat(menu.path("origin").asString()).isEqualTo("RESPUESTA");
        assertThat(menu.path("content").path("buttons").get(0).path("id").asString()).isEqualTo("menu:ubicacion");
        String titulo = menu.path("content").path("buttons").get(0).path("title").asString();
        assertThat(titulo.codePointCount(0, titulo.length())).isLessThanOrEqualTo(20);

        var conPin = traducir(PeticionEnvio.textoConUbicacion(null, "+51999999404", "Es en el auditorio",
                new PeticionEnvio.Ubicacion(-16.4, -71.5, "Auditorio"), OrigenEnvio.MENU).conClave("respuesta:wamid.par05:1", Instant.now()));
        assertThat(conPin).hasSize(2);
        assertThat(conPin.get(1).clave()).isEqualTo("respuesta:wamid.par05:1:ubicacion");
        assertThat(conPin.get(1).cuerpo().path("content").path("type").asString()).isEqualTo("location");
        assertThat(conPin.get(1).cuerpo().path("content").path("latitude").asDouble()).isEqualTo(-16.4);

        var lista = MensajeInteractivo.conLista("Elige", "Ver opciones", List.of(
                MensajeInteractivo.Opcion.de("menu:horario", "Horario del evento de hoy en la sede"),
                new MensajeInteractivo.Opcion("menu:ubicacion", "Ubicación", "Cómo llegar a la sede")));
        JsonNode l = traducir(PeticionEnvio.interactivo(null, "+51999999404", lista, OrigenEnvio.MENU)
                .conClave("respuesta:wamid.par05:2", Instant.now())).getFirst().cuerpo().path("content");
        assertThat(l.path("type").asString()).isEqualTo("interactive");
        assertThat(l.has("buttons")).isFalse();
        assertThat(l.path("button_text").asString()).isEqualTo("Ver opciones");
        assertThat(l.path("rows").get(0).path("id").asString()).isEqualTo("menu:horario");
        assertThat(l.path("rows").get(0).path("title").asString()).hasSizeLessThanOrEqualTo(24);
        assertThat(l.path("rows").get(0).has("description")).isFalse();
        assertThat(l.path("rows").get(1).path("description").asString()).isEqualTo("Cómo llegar a la sede");
    }

    @Test
    void par06CadaMensajeEntranteTieneSusPropiasClavesYLaRutaDeCampanaEsRespuesta() {
        Instant t = Instant.now();
        var a = traducir(PeticionEnvio.texto(null, "+51999999405", "Bienvenida", OrigenEnvio.MENU).conClave("respuesta:wamid.c1:0", t)).getFirst();
        var b = traducir(PeticionEnvio.texto(null, "+51999999405", "Bienvenida", OrigenEnvio.MENU).conClave("respuesta:wamid.c2:0", t)).getFirst();
        assertThat(a.requestId()).isNotEqualTo(b.requestId());
        assertThat(a.cuerpo().path("conversation_id")).isEqualTo(b.cuerpo().path("conversation_id"));
        assertThat(a.cuerpo().path("origin").asString()).isEqualTo("RESPUESTA");
    }

    @Test
    void par07ReintentoDeAgendaEsIdentico() throws Exception {
        Instant programado = Instant.parse("2026-10-05T12:00:00Z");
        PeticionEnvio recordatorio = PeticionEnvio.plantilla(UUID.randomUUID(), "+51999999406", "recordatorio_evento",
                List.of("Rosa", "mañana"), OrigenEnvio.AGENDA).conClave("agenda:fila-7", programado);
        JsonNode primero = traducir(recordatorio).getFirst().cuerpo();
        Thread.sleep(5);
        JsonNode reintento = traducir(recordatorio).getFirst().cuerpo();
        assertThat(reintento).isEqualTo(primero);
        assertThat(contrato.hash(reintento)).isEqualTo(contrato.hash(primero));
        // Misma clave con otro instante (mensaje reprocesado): misma Idempotency-Key, otro cuerpo → 409 allí.
        var tarde = traducir(recordatorio.conClave("agenda:fila-7", programado.plusSeconds(60))).getFirst();
        assertThat(tarde.requestId().toString()).isEqualTo(primero.path("request_id").asString());
        assertThat(tarde.cuerpo()).isNotEqualTo(primero);
        PeticionEnvio encuesta = PeticionEnvio.plantilla(UUID.randomUUID(), "+51999999406", "encuesta_post",
                List.of("Rosa"), OrigenEnvio.AGENDA).conClave("agenda:fila-8", programado);
        assertThat(traducir(encuesta).getFirst().requestId().toString()).isNotEqualTo(primero.path("request_id").asString());
        // La ubicación tras el QR a pedido responde a la persona: origen RESPUESTA, clave propia.
        var ubicacion = traducir(PeticionEnvio.texto(null, "+51999999406", "📍 Auditorio", OrigenEnvio.A_PEDIDO)
                .conClave("agenda:fila-9:ubicacion-qr", programado)).getFirst();
        assertThat(ubicacion.cuerpo().path("origin").asString()).isEqualTo("RESPUESTA");
    }

    @Test
    void par08RecordatorioDeInscripcionAMediasConservaSuClaveUnica() {
        Instant pendiente = Instant.parse("2026-10-02T15:00:00Z");
        String clave = "inscripcion-recordatorio:" + UUID.randomUUID() + ":"
                + com.renaser.crm.renaser_crm.shared.Telefonos.huella("+51999999407") + ":" + pendiente.toEpochMilli();
        PeticionEnvio p = PeticionEnvio.texto(null, "+51999999407", "¿Seguimos con tu inscripción?", OrigenEnvio.INSCRIPCION)
                .conClave(clave, pendiente);
        var a = traducir(p).getFirst();
        assertThat(a.cuerpo().path("origin").asString()).isEqualTo("INSCRIPCION");
        assertThat(a.cuerpo().toString()).doesNotContain("+51999999407");
        assertThat(traducir(p).getFirst().cuerpo()).isEqualTo(a.cuerpo());
        // El recordatorio vence pronto: solo vale con la ventana recién abierta.
        assertThat(a.cuerpo().path("valid_until").asString()).isEqualTo("2026-10-02T15:15:00Z");
    }

    static final String ENLACE = "https://crm.example.pe/archivos/bienvenida?clave=k&mime=video%2Fmp4&exp=1&firma=ab";

    @Test
    void unAudioPorEnlaceSaleSinPieNiNombre() {
        MedioPorEnlace audio = new MedioPorEnlace(MedioPorEnlace.Tipo.AUDIO, ENLACE, "audio/ogg", "nota.ogg");
        JsonNode contenido = traducir(PeticionEnvio.medio(UUID.randomUUID(), "+51999999411", audio, "Un pie que no debe salir",
                OrigenEnvio.AGENDA).conClave("agenda:audio-1", Instant.now())).getFirst().cuerpo().path("content");
        assertThat(contenido.path("kind").asString()).isEqualTo("audio");
        assertThat(contenido.path("link").asString()).isEqualTo(ENLACE);
        assertThat(contenido.has("caption")).as("WhatsApp no admite pie en un audio").isFalse();
        assertThat(contenido.has("filename")).as("ni nombre de archivo").isFalse();
    }

    @Test
    void bienvenidaConArchivoViajaPorEnlaceLibreOEnLaCabeceraDeLaPlantilla() {
        MedioPorEnlace video = new MedioPorEnlace(MedioPorEnlace.Tipo.VIDEO, ENLACE, "video/mp4", "v.mp4");
        JsonNode libre = traducir(PeticionEnvio.medio(UUID.randomUUID(), "+51999999410", video, "¡Bienvenida!",
                OrigenEnvio.AGENDA).conClave("agenda:bienvenida-1", Instant.now())).getFirst().cuerpo().path("content");
        assertThat(libre.path("type").asString()).isEqualTo("media");
        assertThat(libre.path("kind").asString()).isEqualTo("video");
        assertThat(libre.path("link").asString()).isEqualTo(ENLACE);
        assertThat(libre.path("caption").asString()).isEqualTo("¡Bienvenida!");
        assertThat(libre.has("filename")).as("solo un documento lleva nombre").isFalse();

        MedioPorEnlace guia = new MedioPorEnlace(MedioPorEnlace.Tipo.DOCUMENTO, ENLACE, "application/pdf", "guia.pdf");
        JsonNode plantilla = traducir(PeticionEnvio.plantillaConMedio(UUID.randomUUID(), "+51999999410", "bienvenida_guia",
                List.of("Ana", "Taller"), guia, OrigenEnvio.AGENDA).conClave("agenda:bienvenida-2", Instant.now()))
                .getFirst().cuerpo().path("content");
        assertThat(plantilla.path("type").asString()).isEqualTo("template");
        assertThat(plantilla.path("variables").path("1").asString()).isEqualTo("Ana");
        assertThat(plantilla.path("header_media").path("kind").asString()).isEqualTo("document");
        assertThat(plantilla.path("header_media").path("filename").asString()).isEqualTo("guia.pdf");
        assertThat(plantilla.has("header_image")).isFalse();

        MedioPorEnlace inseguro = new MedioPorEnlace(MedioPorEnlace.Tipo.IMAGEN, "http://crm.local/a.png", "image/png", null);
        assertThatThrownBy(() -> traducir(PeticionEnvio.medio(null, "+51999999410", inseguro, null, OrigenEnvio.AGENDA)))
                .hasMessageContaining("medio_sin_https");
    }

    @Test
    void par09ConfiguracionYDatosInvalidosNoProducenSolicitud() {
        PeticionEnvio p = PeticionEnvio.texto(null, "+51999999408", "hola", OrigenEnvio.CONSOLA);
        assertThatThrownBy(() -> traductor.traducir(p, null)).hasMessage("cuenta_no_configurada");
        assertThatThrownBy(() -> traductor.traducir(PeticionEnvio.texto(null, "999", "hola", OrigenEnvio.MENU), CUENTA))
                .hasMessage("telefono_invalido");
        // La consola no tiene reintento automático: clave propia, origen MANUAL.
        var consola = traducir(p).getFirst();
        assertThat(consola.clave()).startsWith("sin-clave:");
        assertThat(consola.cuerpo().path("origin").asString()).isEqualTo("MANUAL");
        // Habilitado pero el número no está en la lista: LEGADO, sin cliente HTTP.
        var ruteo = new RuteoDeEnvios(traductor, contrato, json, Clock.systemUTC(), "999", "[]", "", "", 2000, false);
        assertThat(ruteo.fase()).isEqualTo(RutaDeSalida.Fase.LEGADO);
        assertThat(ruteo.listo()).isFalse();
    }
}
