package com.renaser.crm.renaser_crm;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/**
 * Base de las pruebas de contactos, conversaciones filtradas y oportunidades: escribe filas a mano
 * en las tablas de cada módulo, como las dejaría el sistema, para probar la lectura cruzada sin
 * depender de todo el flujo de inscripción.
 */
abstract class PruebaDeContactos extends PruebaDeIntegracion {

    protected Instant ahora() {
        return reloj.instant();
    }

    protected Instant hace(long segundos) {
        return reloj.instant().minusSeconds(segundos);
    }

    protected UUID asistente(UUID evento, String nombre, String telefono, String estado) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, email, estado,
                                                   creado_en, actualizado_en)
                        values (?, ?, ?, ?, ?, ?, ?, ?)""")
                .param(id).param(evento).param(nombre).param(telefono).param(nombre.split(" ")[0].toLowerCase() + "@x.pe")
                .param(estado).param(ts(hace(7200))).param(ts(hace(3600))).update();
        return id;
    }

    protected UUID interesado(UUID evento, String telefono, String nombre, String temperatura) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        insert into crm.interesado (id, telefono_normalizado, nombre, evento_id, evento_clave, origen,
                                                    temperatura, primer_contacto, ultimo_contacto)
                        values (?, ?, ?, ?, ?, 'MENU', ?, ?, ?)""")
                .param(id).param(telefono).param(nombre).param(evento)
                .param(evento == null ? new UUID(0, 0) : evento).param(temperatura)
                .param(ts(hace(9000))).param(ts(hace(8000))).update();
        return id;
    }

    protected void consentimiento(UUID asistente, String canal) {
        jdbc.sql("""
                        insert into crm.consentimiento (id, asistente_id, aceptado, texto_version, texto_aceptado,
                                                        canal_origen, otorgado_en)
                        values (?, ?, true, 'v1', 'Acepto', ?, ?)""")
                .param(UUID.randomUUID()).param(asistente).param(canal).param(ts(hace(7200))).update();
    }

    protected UUID ticket(UUID asistente, UUID dia) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        insert into crm.ticket_checkin (id, asistente_id, dia_evento_id, token, emitido_en, expira_en)
                        values (?, ?, ?, ?, ?, ?)""")
                .param(id).param(asistente).param(dia).param("tok-" + id).param(ts(hace(7000)))
                .param(ts(ahora().plusSeconds(86_400))).update();
        return id;
    }

    protected void escaneo(UUID ticket, UUID asistente, UUID dia) {
        jdbc.sql("""
                        insert into crm.escaneo (id, ticket_id, asistente_id, dia_evento_id, escaneado_en, registrado_en, modo)
                        values (?, ?, ?, ?, ?, ?, 'QR')""")
                .param(UUID.randomUUID()).param(ticket).param(asistente).param(dia).param(ts(hace(600)))
                .param(ts(hace(600))).update();
    }

    protected void transicion(UUID asistente, String de, String a) {
        jdbc.sql("""
                        insert into crm.auditoria (id, ocurrido_en, actor, accion, entidad, entidad_id, detalle)
                        values (?, ?, 'test', 'TRANSICION', 'ASISTENTE', ?, ?)""")
                .param(UUID.randomUUID()).param(ts(hace(3600))).param(asistente)
                .param("{\"de\":\"" + de + "\",\"a\":\"" + a + "\"}").update();
    }

    protected void suprimir(String telefono) {
        jdbc.sql("insert into crm.supresion_global (id, telefono_normalizado, motivo, origen, creado_en) values (?, ?, 'BAJA', 'WHATSAPP', ?)")
                .param(UUID.randomUUID()).param(telefono).param(ts(hace(30))).update();
    }

    protected UUID conversacion(String telefono, UUID asistente, Instant ultimoEntrante) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        insert into crm.conversacion (id, telefono_normalizado, asistente_id, ultimo_entrante_en,
                                                      creado_en, actualizado_en)
                        values (?, ?, ?, ?, ?, ?)""")
                .param(id).param(telefono).param(asistente).param(ts(ultimoEntrante)).param(ts(ultimoEntrante))
                .param(ts(ultimoEntrante)).update();
        return id;
    }

    protected UUID mensaje(UUID conversacion, String direccion, String texto, String estado, Instant en) {
        return mensaje(conversacion, direccion, texto, estado, en, null);
    }

    protected UUID mensaje(UUID conversacion, String direccion, String texto, String estado, Instant en,
                           String providerId) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        insert into crm.mensaje (id, conversacion_id, direccion, tipo, texto, estado, provider_message_id,
                                                 creado_en)
                        values (?, ?, ?, 'TEXTO', ?, ?, ?, ?)""")
                .param(id).param(conversacion).param(direccion).param(texto).param(estado).param(providerId)
                .param(ts(en)).update();
        return id;
    }

    /** Un saliente que mandó alguien del equipo desde la consola: mensaje + outbox con origen CONSOLA. */
    protected void respuestaDelEquipo(UUID conversacion, String telefono, String texto, Instant en) {
        String wamid = "wamid." + UUID.randomUUID();
        mensaje(conversacion, "SALIENTE", texto, "DELIVERED", en, wamid);
        jdbc.sql("""
                        insert into crm.whatsapp_outbox (id, telefono_normalizado, texto, tipo, estado,
                                                         provider_message_id, origen, creado_en)
                        values (?, ?, ?, 'TEXTO', 'ENVIADO', ?, 'CONSOLA', ?)""")
                .param(UUID.randomUUID()).param(telefono).param(texto).param(wamid).param(ts(en)).update();
    }

    protected void etiqueta(String telefono, String etiqueta) {
        jdbc.sql("insert into crm.contacto_etiqueta (telefono_normalizado, etiqueta, creado_en) values (?, ?, ?)")
                .param(telefono).param(etiqueta).param(ts(ahora())).update();
    }

    protected static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }
}
