package com.renaser.crm.renaser_crm.ticketing;

import com.renaser.crm.renaser_crm.shared.RenaserProperties;
import com.renaser.crm.renaser_crm.shared.ports.TicketClaims;
import com.renaser.crm.renaser_crm.shared.ports.TicketSigner;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Firma Ed25519 con el proveedor del JDK ({@code Signature.getInstance("Ed25519")}), sin librerías
 * externas.
 *
 * <p>Formato exacto de {@code contracts/ticket-format.md}:
 * {@code base64url(payload) + "." + base64url(firma)}, con el payload
 * {@code {"v":1,"t":…,"a":…,"d":…,"e":…}} serializado a mano para garantizar orden de claves y
 * cero espacios (el escáner de P3 firma/verifica sobre esos bytes exactos).
 *
 * <p><b>Nunca</b> entra el nombre ni el teléfono: el token solo lleva identificadores.
 *
 * <p>Claves: {@code TICKET_PRIVATE_KEY} / {@code TICKET_PUBLIC_KEY} en base64. Si faltan y el
 * perfil es {@code dev} o {@code test}, se genera un par y se persiste en
 * {@code .keys/dev-ed25519.json} para que la clave pública que ya copió P3 siga valiendo tras un
 * reinicio.
 */
@Component
public class Ed25519TicketSigner implements TicketSigner {

    private static final Logger log = LoggerFactory.getLogger(Ed25519TicketSigner.class);
    private static final String ALGORITMO = "Ed25519";
    private static final int VERSION = 1;

    private static final Base64.Encoder URL = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder URL_DEC = Base64.getUrlDecoder();

    private final PrivateKey privada;
    private final PublicKey publica;
    private final String publicaBase64;
    private final ObjectMapper json = new ObjectMapper();

    public Ed25519TicketSigner(RenaserProperties propiedades, Environment entorno) {
        RenaserProperties.Ticket config = propiedades.ticket();
        ParClaves par = config.tieneClaves()
                ? new ParClaves(config.privateKey(), config.publicKey())
                : generarOLeerDeDisco(config.devKeyFile(), entorno);
        try {
            KeyFactory fabrica = KeyFactory.getInstance(ALGORITMO);
            this.privada = fabrica.generatePrivate(
                    new PKCS8EncodedKeySpec(Base64.getDecoder().decode(par.privada())));
            this.publica = fabrica.generatePublic(
                    new X509EncodedKeySpec(Base64.getDecoder().decode(par.publica())));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Claves Ed25519 inválidas: " + e.getMessage(), e);
        }
        this.publicaBase64 = par.publica();
        log.info("TicketSigner Ed25519 listo. Clave pública: {}", publicaBase64);
    }

    @Override
    public String sign(UUID asistenteId, UUID diaEventoId, Instant exp) {
        return sign(UUID.randomUUID(), asistenteId, diaEventoId, exp);
    }

    @Override
    public String sign(UUID ticketId, UUID asistenteId, UUID diaEventoId, Instant exp) {
        byte[] payload = payload(ticketId, asistenteId, diaEventoId, exp);
        return URL.encodeToString(payload) + "." + URL.encodeToString(firmar(payload));
    }

    @Override
    public Optional<TicketClaims> verify(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        int punto = token.indexOf('.');
        if (punto <= 0 || punto == token.length() - 1 || token.indexOf('.', punto + 1) >= 0) {
            return Optional.empty();
        }
        byte[] payload;
        byte[] firma;
        try {
            payload = URL_DEC.decode(token.substring(0, punto));
            firma = URL_DEC.decode(token.substring(punto + 1));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        if (!verificar(payload, firma)) {
            return Optional.empty();
        }
        try {
            JsonNode nodo = json.readTree(payload);
            return Optional.of(new TicketClaims(
                    nodo.path("v").asInt(VERSION),
                    UUID.fromString(nodo.path("t").asText()),
                    UUID.fromString(nodo.path("a").asText()),
                    UUID.fromString(nodo.path("d").asText()),
                    Instant.ofEpochSecond(nodo.path("e").asLong())));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    @Override
    public String publicKeyBase64() {
        return publicaBase64;
    }

    private byte[] payload(UUID ticketId, UUID asistenteId, UUID diaEventoId, Instant exp) {
        String texto = "{\"v\":" + VERSION
                + ",\"t\":\"" + ticketId + "\""
                + ",\"a\":\"" + asistenteId + "\""
                + ",\"d\":\"" + diaEventoId + "\""
                + ",\"e\":" + exp.getEpochSecond() + "}";
        return texto.getBytes(StandardCharsets.UTF_8);
    }

    private byte[] firmar(byte[] payload) {
        try {
            Signature firma = Signature.getInstance(ALGORITMO);
            firma.initSign(privada);
            firma.update(payload);
            return firma.sign();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo firmar el ticket", e);
        }
    }

    private boolean verificar(byte[] payload, byte[] firma) {
        try {
            Signature verificador = Signature.getInstance(ALGORITMO);
            verificador.initVerify(publica);
            verificador.update(payload);
            return verificador.verify(firma);
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    private ParClaves generarOLeerDeDisco(String ruta, Environment entorno) {
        List<String> perfiles = List.of(entorno.getActiveProfiles());
        if (!perfiles.contains("dev") && !perfiles.contains("test")) {
            throw new IllegalStateException(
                    "Faltan TICKET_PRIVATE_KEY/TICKET_PUBLIC_KEY. Solo se generan solas en dev o test.");
        }
        Path archivo = Path.of(ruta);
        if (Files.isReadable(archivo)) {
            try {
                Map<?, ?> guardado = json.readValue(Files.readString(archivo), Map.class);
                Object privada = guardado.get("privateKey");
                Object publica = guardado.get("publicKey");
                if (privada != null && publica != null) {
                    log.info("Claves Ed25519 de desarrollo leídas de {}", archivo.toAbsolutePath());
                    return new ParClaves(String.valueOf(privada), String.valueOf(publica));
                }
            } catch (IOException | RuntimeException e) {
                log.warn("No se pudo leer {}: se genera un par nuevo", archivo, e);
            }
        }
        ParClaves par = generar();
        try {
            if (archivo.getParent() != null) {
                Files.createDirectories(archivo.getParent());
            }
            Files.writeString(archivo, "{\"privateKey\":\"" + par.privada()
                    + "\",\"publicKey\":\"" + par.publica() + "\"}\n");
            log.info("Par Ed25519 de desarrollo generado y guardado en {}", archivo.toAbsolutePath());
        } catch (IOException e) {
            log.warn("No se pudo persistir {}: la clave pública cambiará al reiniciar", archivo, e);
        }
        return par;
    }

    private ParClaves generar() {
        try {
            KeyPair par = KeyPairGenerator.getInstance(ALGORITMO).generateKeyPair();
            return new ParClaves(
                    Base64.getEncoder().encodeToString(par.getPrivate().getEncoded()),
                    Base64.getEncoder().encodeToString(par.getPublic().getEncoded()));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("El JDK no ofrece Ed25519", e);
        }
    }

    private record ParClaves(String privada, String publica) {
    }
}
