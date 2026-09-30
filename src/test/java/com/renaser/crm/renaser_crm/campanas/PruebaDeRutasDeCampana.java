package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;

import tools.jackson.databind.ObjectMapper;
import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.CodigoPublico;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.application.InboundDespachador;
import com.renaser.crm.renaser_crm.whatsapp.domain.EntradaWebhook;
import com.renaser.crm.renaser_crm.whatsapp.fake.FakeWhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaWebhookParser;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaWebhookPayload;

/**
 * Lo común de las pruebas del bot con campañas (V17): crear campañas y variantes, atribuir un
 * registro, y escribir al bot por el webhook de Meta como en {@code FlujosDelBotIT}. Cada subclase
 * fija el interruptor {@code renaser.campanas.bot} con su {@code @TestPropertySource}.
 */
public abstract class PruebaDeRutasDeCampana extends PruebaDeIntegracion {

    @Autowired protected CampanaRepository campanas;
    @Autowired protected VarianteRepository variantes;
    @Autowired protected WhatsAppGateway gateway;
    @Autowired protected MetaWebhookParser parser;
    @Autowired protected InboundDespachador despachador;
    @Autowired protected ObjectMapper objectMapper;

    protected Campana campana(Evento evento, DiaEvento dia, String nombre) {
        return campanas.save(new Campana(UUID.randomUUID(), evento.getId(), dia == null ? null : dia.getId(), nombre,
                CodigoPublico.nuevo(c -> false), null, "prueba", reloj.instant()));
    }

    protected Variante variante(Campana campana, String nombre) {
        return variantes.save(new Variante(UUID.randomUUID(), campana.getId(), nombre, CodigoPublico.nuevo(c -> false),
                null, null, "prueba", reloj.instant()));
    }

    /** Lo que hará el intake del carril BE al registrar desde un HTML final: la fila de atribución. */
    protected void atribuir(UUID asistenteId, Campana campana, Variante variante) {
        jdbc.sql("""
                insert into crm.campana_atribucion (id, asistente_id, campana_id, variante_id, canal, primera,
                                                    desde_archivada, utm, creado_en)
                values (?, ?, ?, ?, 'LANDING', true, false, '{}', ?)""")
                .params(UUID.randomUUID(), asistenteId, campana.getId(), variante == null ? null : variante.getId(),
                        Timestamp.from(reloj.instant()))
                .update();
    }

    // ------------------------------------------------------------------ escribir al bot

    protected void escribe(String telefono, String texto) throws Exception {
        despachar(telefono, """
                "type":"text","text":{"body":%s}""".formatted(objectMapper.writeValueAsString(texto)));
    }

    protected void toca(String telefono, String id, String titulo) throws Exception {
        despachar(telefono, """
                "type":"interactive","interactive":{"type":"button_reply","button_reply":{"id":%s,"title":%s}}"""
                .formatted(objectMapper.writeValueAsString(id), objectMapper.writeValueAsString(titulo)));
    }

    private void despachar(String telefono, String cuerpo) throws Exception {
        String json = """
                {"object":"whatsapp_business_account","entry":[{"id":"WABA","changes":[{
                  "field":"messages","value":{"messaging_product":"whatsapp",
                  "messages":[{"from":"%s","id":"wamid.%s","timestamp":"%s",%s}]}}]}]}"""
                .formatted(telefono.substring(1), UUID.randomUUID(), Instant.now().getEpochSecond(), cuerpo);
        EntradaWebhook.Lote lote = parser.parsear(objectMapper.readValue(json, MetaWebhookPayload.class));
        assertThat(lote.entradas()).hasSize(1);
        lote.entradas().forEach(despachador::despachar);
    }

    protected MensajeInteractivo ultimoInteractivo(String telefono) {
        return ((FakeWhatsAppGateway) gateway).interactivosEnviados().stream()
                .filter(e -> e.to().equals(telefono))
                .reduce((a, b) -> b)
                .orElseThrow()
                .mensaje();
    }

    /** Lo que salió hacia ese número, en orden: tipo, texto y estado de cada mensaje. */
    protected List<Map<String, Object>> salientes(String telefono) {
        return jdbc.sql("select m.tipo, m.texto, m.estado from crm.mensaje m"
                        + " join crm.conversacion c on c.id = m.conversacion_id"
                        + " where c.telefono_normalizado = ? and m.direccion = 'SALIENTE' order by m.creado_en")
                .param(telefono).query().listOfRows();
    }

    protected String ultimoTexto(String telefono) {
        List<Map<String, Object>> todos = salientes(telefono);
        assertThat(todos).isNotEmpty();
        return String.valueOf(todos.getLast().get("texto"));
    }

    protected List<String> pasos(String telefono) {
        return jdbc.sql("select paso from crm.bot_recorrido where telefono_normalizado = ? order by creado_en")
                .param(telefono).query(String.class).list();
    }
}
