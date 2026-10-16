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
            // La interacción del portero manda su id: reenviarla (por ejemplo cuando cambia el estado de una pierna)
            // actualiza el mismo registro. Sin id, uno determinista por sobre y posición.
            UUID id = uuid(r.path("id").asString(""));
            if (id == null) id = UUID.nameUUIDFromBytes((claveSolicitud + "#" + i).getBytes(StandardCharsets.UTF_8));
            i++;
            String texto = r.path("texto").isString() ? recortar(r.path("texto").asString(), 500) : null;
            String usuario = r.path("usuario").isString() ? recortar(r.path("usuario").asString(), 100) : null;
            repositorio.guardarResumen(id, cuenta.get().id(), uuid(r.path("regla").asString("")),
                    r.path("publicacion").isString() ? r.path("publicacion").asString() : null, r.path("tipo").asString("COMENTARIO"),
                    r.path("resultado").asString("IGNORADO"), r.path("motivo").isString() ? recortar(r.path("motivo").asString(), 300) : null,
                    texto, usuario, pierna(r.path("pierna_publica").asString("")), pierna(r.path("pierna_privada").asString("")),
                    Instant.parse(r.path("ocurrio_en").asString()));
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

    public record Vinculo(UUID contactoId, boolean repetido, UUID unidoA) {
    }

    @Transactional
    public Vinculo vincular(JsonNode c) {
        Cuenta cuenta = cuenta(c.path("cuenta").asString("")).orElseThrow(
                () -> new RecursoNoEncontradoException("Esa cuenta de red no existe."));
        String hash = hash(c.path("id_externo").asString(""));
        Optional<Contacto> existente = repositorio.contacto(cuenta.red(), cuenta.id(), hash);
        // La persona respondió NO al aviso («si no fuiste tú, responde NO»): se desvincula y no se pide nada más.
        if (c.path("revocado").asBoolean(false)) {
            if (existente.isEmpty()) return new Vinculo(null, true, null);
            revocarVinculo(existente.get(), "La persona respondió NO al aviso de vínculo en la red.", ACTOR);
            return new Vinculo(existente.get().id(), false, null);
        }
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
        Instant verificado = Instant.parse(c.path("verificado_en").asString()).truncatedTo(ChronoUnit.MICROS);
        // Quien se vincula pudo no haber pasado nunca por una regla (siguió una invitación del bot): la ficha de red se crea aquí.
        Contacto contacto = existente.orElseGet(() -> {
            String usuario = c.path("usuario").isString() ? recortar(c.path("usuario").asString(), 100) : null;
            Contacto nuevo = new Contacto(UUID.randomUUID(), cuenta.red(), cuenta.id(), hash, usuario, null, null, null,
                    List.of(), null, null, null, null, verificado, verificado);
            repositorio.insertar(nuevo);
            return nuevo;
        });
        if (contacto.telefono() != null && contacto.revocadoEn() == null) {
            if (contacto.telefono().equals(telefono)) return new Vinculo(contacto.id(), true, repositorio.unidaA(contacto.id()).orElse(null));
            throw new ErroresRedes.Conflicto("contacto_ya_vinculado",
                    "Ese contacto ya está vinculado a otro teléfono; para cambiarlo hay que revocar el vínculo con un motivo.");
        }
        // Si ese teléfono ya tiene otra ficha de red (la misma persona vino por otra cuenta o red), esta se le UNE:
        // sin borrar nada y pudiendo deshacerse. Nunca se une por nombre ni por un dato sin verificar: solo llega
        // aquí con el código de un solo uso que la persona escribió desde ese WhatsApp y confirmó.
        UUID uneA = repositorio.contactoVinculadoA(telefono).map(Contacto::id).filter(id -> !id.equals(contacto.id())).orElse(null);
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
        if (uneA != null) {
            repositorio.unir(n.id(), uneA, reloj.instant().truncatedTo(ChronoUnit.MICROS));
            Map<String, Object> union = new LinkedHashMap<>();
            union.put("unida_a", uneA.toString());
            union.put("telefono", Telefonos.enmascarar(telefono));
            union.put("etiquetas", n.etiquetas());
            auditoria.registrar(ACTOR, Acciones.RED_CONTACTO_UNIDO, "CONTACTO_RED", n.id(),
                    "El mismo teléfono verificado por código de un solo uso", json.writeValueAsString(union));
        }
        return new Vinculo(n.id(), false, uneA);
    }

    /** Revoca el vínculo con un motivo; no borra el rastro. */
    @Transactional
    public void revocar(UUID contactoId, String motivo) {
        Contacto c = repositorio.contacto(contactoId).orElseThrow(() -> new RecursoNoEncontradoException("Ese contacto ya no existe."));
        if (motivo == null || motivo.strip().length() < 5) {
            throw new ErroresRedes.Invalido("motivo", "Cuenta por qué se revoca (al menos 5 letras).");
        }
        revocarVinculo(c, motivo.strip(), "consola");
    }

    private void revocarVinculo(Contacto c, String motivo, String actor) {
        if (c.telefono() == null || c.revocadoEn() != null) return;
        Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MICROS);
        repositorio.actualizar(new Contacto(c.id(), c.red(), c.cuentaId(), c.idExternoHash(), c.usuario(), c.campanaId(), c.reglaId(),
                c.publicacionExterna(), c.etiquetas(), null, c.metodoVinculo(), c.vinculadoEn(), ahora, c.primeraVez(),
                c.ultimaVez()), motivo);
        // Sin vínculo no hay unión: las fichas que estaban unidas a esta (o esta a otra) se sueltan.
        repositorio.soltarUniones(c.id());
        auditoria.registrar(actor, Acciones.RED_VINCULO_REVOCADO, "CONTACTO_RED", c.id(), motivo,
                json.writeValueAsString(Map.of("red", c.red())));
    }

    /** Deshace la unión de una ficha de red a otra; no se pierde ni se mezcla nada más. */
    @Transactional
    public void deshacerUnion(UUID contactoId, String actor) {
        Contacto c = repositorio.contacto(contactoId).orElseThrow(() -> new RecursoNoEncontradoException("Ese contacto ya no existe."));
        UUID a = repositorio.unidaA(c.id()).orElse(null);
        if (a == null) return;
        repositorio.unir(c.id(), null, null);
        auditoria.registrar(actor, Acciones.RED_CONTACTO_UNION_DESHECHA, "CONTACTO_RED", c.id(), null,
                json.writeValueAsString(Map.of("era_de", a.toString())));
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

    /** Lo que el portero llama SALTADA o VENCIDA, la consola lo llama OMITIDA; NA no es una pierna. */
    static String pierna(String p) {
        return switch (p) {
            case "PENDIENTE", "ENVIADA", "INCIERTA", "FALLIDA" -> p;
            case "SALTADA", "VENCIDA" -> "OMITIDA";
            default -> null;
        };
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
