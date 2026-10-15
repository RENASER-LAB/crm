package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.contactos.Etiquetas;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RepositorioRedes.Contacto;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RepositorioRedes.Cuenta;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Lo que el portero le entrega al CRM (specs/014, contrato {@code POST /api/integraciones/redes/v1/…}):
 * <ul>
 *   <li><b>interacciones</b>: agregados del embudo, contactos de red (con su campaña y etiqueta) y las últimas
 *       interacciones con su motivo para «Registro». Todo es idempotente: repetir el mismo sobre no cambia
 *       nada (los agregados son valores absolutos, el contacto es único por red, cuenta y hash);</li>
 *   <li><b>vínculos</b>: el teléfono de un contacto de red, <b>solo</b> porque la persona escribió por
 *       WhatsApp el código de un solo uso {@code (r:token)} que el portero emitió y confirmó con el bot. Sin
 *       código no hay vínculo. Un contacto tiene a lo más un teléfono (cambiarlo exige revocar con motivo) y
 *       un teléfono, a lo más un contacto de red por vez (409).</li>
 * </ul>
 * Al vincularse, la etiqueta y la campaña pasan al contacto de WhatsApp (etiquetas y «interesado»): la primera
 * atribución manda. Del id de la red el CRM guarda solo el hash.
 */
@Service
public class RecepcionDelPortero {

    private static final Logger log = LoggerFactory.getLogger(RecepcionDelPortero.class);

    static final String ACTOR = "portero";
    static final int RESUMENES_POR_CUENTA = 200;

    private final RepositorioRedes repositorio;
    private final JdbcClient jdbc;
    private final TelefonoNormalizador telefonos;
    private final InteresadosSink interesados;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final Clock reloj;

    public RecepcionDelPortero(RepositorioRedes repositorio, JdbcClient jdbc, TelefonoNormalizador telefonos,
                               InteresadosSink interesados, AuditoriaService auditoria, ObjectMapper json, Clock reloj) {
        this.repositorio = repositorio;
        this.jdbc = jdbc;
        this.telefonos = telefonos;
        this.interesados = interesados;
        this.auditoria = auditoria;
        this.json = json;
        this.reloj = reloj;
    }

    public record Resultado(int aplicados, int ignorados) {
    }

    // ------------------------------------------------------------------ interacciones

    @Transactional
    public Resultado interacciones(String claveSolicitud, JsonNode cuerpo) {
        int aplicados = 0;
        int ignorados = 0;
        for (JsonNode a : cuerpo.path("agregados")) {
            Optional<Cuenta> cuenta = cuenta(a.path("cuenta").asString(""));
            UUID regla = uuid(a.path("regla").asString(""));
            if (cuenta.isEmpty() || regla == null || a.path("publicacion").asString("").isBlank()
                    || a.path("etapa").asString("").isBlank()) {
                ignorados++;
                continue;
            }
            repositorio.guardarEmbudo(LocalDate.parse(a.path("fecha").asString()), cuenta.get().id(),
                    a.path("publicacion").asString(), regla, a.path("etapa").asString(), Math.max(0, a.path("personas").asInt()));
            aplicados++;
        }
        for (JsonNode c : cuerpo.path("contactos")) {
            Optional<Cuenta> cuenta = cuenta(c.path("cuenta").asString(""));
            if (cuenta.isEmpty() || c.path("id_externo").asString("").isBlank()) {
                ignorados++;
                continue;
            }
            contacto(cuenta.get(), c);
            aplicados++;
        }
        int i = 0;
        for (JsonNode r : cuerpo.path("resumenes")) {
            Optional<Cuenta> cuenta = cuenta(r.path("cuenta").asString(""));
            if (cuenta.isEmpty()) {
                ignorados++;
                i++;
                continue;
            }
            // Id determinista por sobre y posición: reintentar el sobre no duplica el registro.
            UUID id = UUID.nameUUIDFromBytes((claveSolicitud + "#" + i++).getBytes(StandardCharsets.UTF_8));
            String texto = r.path("texto").isString() ? recortar(r.path("texto").asString(), 500) : null;
            repositorio.insertarResumen(id, cuenta.get().id(), uuid(r.path("regla").asString("")),
                    r.path("publicacion").isString() ? r.path("publicacion").asString() : null, r.path("tipo").asString("COMENTARIO"),
                    r.path("resultado").asString("IGNORADO"), r.path("motivo").isString() ? recortar(r.path("motivo").asString(), 300) : null,
                    texto, Instant.parse(r.path("ocurrio_en").asString()));
            repositorio.podarResumenes(cuenta.get().id(), RESUMENES_POR_CUENTA);
            aplicados++;
        }
        if (ignorados > 0) log.warn("redes.sobre: {} elementos ignorados (cuenta, regla o datos desconocidos)", ignorados);
        return new Resultado(aplicados, ignorados);
    }

    private void contacto(Cuenta cuenta, JsonNode c) {
        String hash = hash(c.path("id_externo").asString());
        Instant cuando = Instant.parse(c.path("ocurrio_en").asString()).truncatedTo(ChronoUnit.MICROS);
        UUID campana = repositorio.campanaPorCodigoOId(c.path("campana").asString("")).orElse(null);
        // Una regla que ya no existe (se borró) no se referencia: la atribución sigue por campaña y publicación.
        UUID regla = uuid(c.path("regla").asString(""));
        if (regla != null && repositorio.regla(regla).isEmpty()) regla = null;
        String publicacion = c.path("publicacion").isString() ? c.path("publicacion").asString() : null;
        String usuario = c.path("usuario").isString() ? recortar(c.path("usuario").asString(), 100) : null;
        List<String> etiquetas = new ArrayList<>();
        if (c.path("etiqueta").isString()) etiquetaValida(c.path("etiqueta").asString()).ifPresent(etiquetas::add);
        Optional<Contacto> previo = repositorio.contacto(cuenta.red(), cuenta.id(), hash);
        if (previo.isEmpty()) {
            repositorio.insertar(new Contacto(UUID.randomUUID(), cuenta.red(), cuenta.id(), hash, usuario, campana, regla,
                    publicacion, etiquetas, null, null, null, null, cuando, cuando));
            return;
        }
        Contacto p = previo.get();
        List<String> todas = new ArrayList<>(p.etiquetas());
        etiquetas.stream().filter(e -> !todas.contains(e)).forEach(todas::add);
        // La primera atribución manda: campaña, regla y publicación solo se llenan si estaban vacías.
        Instant ultima = cuando.isAfter(p.ultimaVez()) ? cuando : p.ultimaVez();
        repositorio.actualizar(new Contacto(p.id(), p.red(), p.cuentaId(), p.idExternoHash(), usuario != null ? usuario : p.usuario(),
                p.campanaId() != null ? p.campanaId() : campana, p.reglaId() != null ? p.reglaId() : regla,
                p.publicacionExterna() != null ? p.publicacionExterna() : publicacion, todas, p.telefono(), p.metodoVinculo(),
                p.vinculadoEn(), p.revocadoEn(), p.primeraVez(), ultima), null);
        if (p.telefono() != null && p.revocadoEn() == null) propagar(p.telefono(), repositorio.contacto(p.id()).orElse(p));
    }

    // ------------------------------------------------------------------ vínculos

    public record Vinculo(UUID contactoId, boolean repetido) {
    }

    @Transactional
    public Vinculo vincular(JsonNode c) {
        Cuenta cuenta = cuenta(c.path("cuenta").asString("")).orElseThrow(
                () -> new RecursoNoEncontradoException("Esa cuenta de red no existe."));
        Contacto contacto = repositorio.contacto(cuenta.red(), cuenta.id(), hash(c.path("id_externo").asString("")))
                .orElseThrow(() -> new RecursoNoEncontradoException("Ese contacto de red no existe."));
        String telefono;
        try {
            telefono = telefonos.normalizar(c.path("telefono").asString(""));
        } catch (TelefonoInvalidoException e) {
            throw new ErroresRedes.Invalido("telefono", "Ese teléfono no es válido.");
        }
        // WHATSAPP_TOKEN es el nombre que le da el portero (F2); CODIGO_WHATSAPP, el del contrato original: el mismo hecho.
        if (!Set.of("CODIGO_WHATSAPP", "WHATSAPP_TOKEN").contains(c.path("metodo").asString(""))) {
            throw new ErroresRedes.Invalido("metodo", "El vínculo solo vale con el código de un solo uso llegado por WhatsApp.");
        }
        if (c.path("evidence_hash").asString("").isBlank()) {
            throw new ErroresRedes.Invalido("evidence_hash", "Falta la evidencia del código.");
        }
        if (contacto.telefono() != null && contacto.revocadoEn() == null) {
            if (contacto.telefono().equals(telefono)) return new Vinculo(contacto.id(), true);
            throw new ErroresRedes.Conflicto("contacto_ya_vinculado",
                    "Ese contacto ya está vinculado a otro teléfono; para cambiarlo hay que revocar el vínculo con un motivo.");
        }
        Optional<Contacto> otro = repositorio.contactoVinculadoA(telefono);
        if (otro.isPresent() && !otro.get().id().equals(contacto.id())) {
            throw new ErroresRedes.Conflicto("telefono_ya_vinculado", "Ese teléfono ya está vinculado a otro contacto de red.");
        }
        Instant verificado = Instant.parse(c.path("verificado_en").asString()).truncatedTo(ChronoUnit.MICROS);
        Contacto n = new Contacto(contacto.id(), contacto.red(), contacto.cuentaId(), contacto.idExternoHash(), contacto.usuario(),
                contacto.campanaId(), contacto.reglaId(), contacto.publicacionExterna(), contacto.etiquetas(), telefono,
                c.path("metodo").asString(), verificado, null, contacto.primeraVez(), contacto.ultimaVez());
        repositorio.actualizar(n, null);
        propagar(telefono, n);
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("red", n.red());
        detalle.put("metodo", n.metodoVinculo());
        detalle.put("telefono", Telefonos.enmascarar(telefono));
        detalle.put("evidence_hash", c.path("evidence_hash").asString());
        auditoria.registrar(ACTOR, Acciones.RED_VINCULO_CREADO, "CONTACTO_RED", n.id(), null, json.writeValueAsString(detalle));
        return new Vinculo(n.id(), false);
    }

    /** Revoca el vínculo con un motivo; no borra el rastro. */
    @Transactional
    public void revocar(UUID contactoId, String motivo) {
        Contacto c = repositorio.contacto(contactoId).orElseThrow(() -> new RecursoNoEncontradoException("Ese contacto ya no existe."));
        if (motivo == null || motivo.strip().length() < 5) {
            throw new ErroresRedes.Invalido("motivo", "Cuenta por qué se revoca (al menos 5 letras).");
        }
        if (c.telefono() == null || c.revocadoEn() != null) return;
        Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MICROS);
        repositorio.actualizar(new Contacto(c.id(), c.red(), c.cuentaId(), c.idExternoHash(), c.usuario(), c.campanaId(), c.reglaId(),
                c.publicacionExterna(), c.etiquetas(), null, c.metodoVinculo(), c.vinculadoEn(), ahora, c.primeraVez(),
                c.ultimaVez()), motivo.strip());
        auditoria.registrar("consola", Acciones.RED_VINCULO_REVOCADO, "CONTACTO_RED", c.id(), motivo.strip(),
                json.writeValueAsString(Map.of("red", c.red())));
    }

    /** Etiquetas al contacto de WhatsApp y, si no existía, un interesado con la campaña; la primera atribución manda. */
    private void propagar(String telefono, Contacto c) {
        Instant ahora = reloj.instant();
        for (String etiqueta : c.etiquetas()) {
            int ya = jdbc.sql("select count(*) from crm.contacto_etiqueta where telefono_normalizado = ? and etiqueta = ?")
                    .param(telefono).param(etiqueta).query(Integer.class).single();
            if (ya == 0) {
                jdbc.sql("insert into crm.contacto_etiqueta (telefono_normalizado, etiqueta, creado_en) values (?, ?, ?)")
                        .param(telefono).param(etiqueta).param(java.sql.Timestamp.from(ahora)).update();
            }
        }
        if (c.campanaId() != null) {
            UUID evento = jdbc.sql("select evento_id from crm.campana where id = ?").param(c.campanaId()).query(UUID.class)
                    .optional().orElse(null);
            interesados.registrar(telefono, evento, "REDES", InteresadosSink.Temperatura.FRIO, null, c.campanaId(), null);
        }
    }

    // ------------------------------------------------------------------ ayudas

    /** {@code cuenta:<red>:<id_externo>} → la cuenta. */
    Optional<Cuenta> cuenta(String sourceId) {
        String[] partes = sourceId == null ? new String[0] : sourceId.split(":", 3);
        if (partes.length != 3 || !"cuenta".equals(partes[0])) return Optional.empty();
        String red = switch (partes[1].toLowerCase()) {
            case "instagram" -> "INSTAGRAM";
            case "messenger", "facebook" -> "FACEBOOK";
            case "tiktok" -> "TIKTOK";
            default -> null;
        };
        return red == null ? Optional.empty() : repositorio.cuenta(red, partes[2]).filter(c -> !c.tombstone());
    }

    private static Optional<String> etiquetaValida(String cruda) {
        try {
            return Optional.of(Etiquetas.normalizar(cruda));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static UUID uuid(String texto) {
        String t = texto == null ? "" : texto.startsWith("regla:") ? texto.substring(6) : texto;
        try {
            return UUID.fromString(t);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String recortar(String t, int max) {
        return t.length() <= max ? t : t.substring(0, max);
    }

    /** SHA-256 en hexadecimal: del id de la red el CRM no guarda más que esto. */
    public static String hash(String idExterno) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(idExterno.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
