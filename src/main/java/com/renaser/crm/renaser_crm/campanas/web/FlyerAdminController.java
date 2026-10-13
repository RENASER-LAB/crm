package com.renaser.crm.renaser_crm.campanas.web;

import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.AjustesFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ChatFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ConsultaFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.CorreccionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DescargasFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DescarteHallazgoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.FondoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.FotoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.GeneracionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.MaquetacionesFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.VersionesFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MaquetacionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MensajeFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;

/**
 * El flyer de una campaña ({@code contracts/flyers-api.yaml}, specs/003). Detrás de la clave del
 * panel, como toda {@code /api/admin*}, y con el mismo interruptor que las campañas: si el Caddyfile
 * del servidor no protege {@code /api/admin*}, esto no existe.
 */
@RestController
@RequestMapping("/api/admin/campanas/{campanaId}/flyer")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class FlyerAdminController {

    /** {@code idPeticion}: uno nuevo por clic; repetirlo devuelve las mismas versiones (R15). */
    public record Generar(UUID idPeticion) {
    }

    /** Lo que dejó una petición de generar: las versiones, las que fallaron y el aviso de FR-009. */
    public record GeneracionVista(List<ConsultaFlyer.VersionVista> versiones, List<GeneracionFlyer.Fallida> fallidas,
                                  boolean titularRepetido) {
    }

    /** {@code actor}: el nombre de Ajustes; sin él, se firma «consola». */
    public record Descartar(String motivo, String actor) {
    }

    public record Enfocar(Flyer.Foco foco) {
    }

    /** {@code null} vuelve a todos los días que no han terminado. */
    public record Dias(List<UUID> diaEventoIds) {
    }

    /** {@code null} o en blanco lo quita. */
    public record Ponente(String nombre) {
    }

    /** Los datos del diseño dorado; {@code null} quita cada uno (FR-039). */
    public record Detalles(String rolPonente, Integer cupos, Flyer.Modalidad modalidad) {
    }

    /** {@code idPeticion}: uno por clic en «Descargar»; repetirlo no registra otra descarga. */
    public record Descarga(UUID idPeticion, UUID versionId, DescargasFlyer.Formato formato) {
    }

    public record EnUso(UUID versionId) {
    }

    public record PedirFondo(UUID idPeticion, String escena) {
    }

    /** La imagen que usa el flyer (specs/005, FR-130). {@code actor}: el nombre de Ajustes; sin él, «consola». */
    public record ElegirImagen(Flyer.Imagen imagen, String actor) {
    }

    /**
     * Una versión a mano. {@code contenido} llega sin comprobar, como un borrador: los límites los
     * comprueba el servidor y responde 422 con cada campo que falla.
     */
    public record Manual(UUID idPeticion, UUID versionBaseId, VersionFlyer.Angulo angulo,
                         RedactorFlyer.Borrador contenido, String fotoIdeal, String actor) {
    }

    public record Valorar(VersionFlyer.Veredicto veredicto, String motivo) {
    }

    /** El mismo texto en otro diseño (specs/005, FR-108). {@code actor}: el nombre de Ajustes; sin él, «consola». */
    public record OtroDiseno(UUID idPeticion, VersionFlyer.Diseno diseno, String actor) {
    }

    /**
     * La maquetación de un formato (specs/005, R4): solo lo cambiado respecto del diseño.
     * {@code revision}: la que vio la consola, 0 si aún no hay fila. {@code bloques} {@code {}} y
     * {@code fondo} nulo la restablecen. {@code actor}: el nombre de Ajustes; sin él, «consola».
     */
    public record GuardarMaquetacion(UUID idPeticion, Integer revision, JsonNode bloques, String fondo, String actor) {
    }

    /**
     * Un mensaje del chat sobre la versión que se ve (T065). {@code idPeticion}: uno por envío;
     * repetirlo devuelve lo guardado. {@code actor}: el nombre de Ajustes; sin él, «consola».
     */
    public record Chat(UUID idPeticion, UUID versionId, String mensaje, String actor) {
    }

    /** El mensaje y la respuesta, la versión que creó el cambio (o {@code null}) y si quedó en uso. */
    public record ChatVista(List<ConsultaFlyer.MensajeVista> mensajes, ConsultaFlyer.VersionVista version,
                            boolean enUso) {
    }

    private final ConsultaFlyer consulta;
    private final GeneracionFlyer generacion;
    private final DescarteHallazgoFlyer descarte;
    private final FotoFlyer fotos;
    private final AjustesFlyer ajustes;
    private final DescargasFlyer descargas;
    private final VersionesFlyer versiones;
    private final CorreccionFlyer correccion;
    private final FondoFlyer fondos;
    private final ChatFlyer chat;
    private final MaquetacionesFlyer maquetaciones;

    public FlyerAdminController(ConsultaFlyer consulta, GeneracionFlyer generacion, DescarteHallazgoFlyer descarte,
                                FotoFlyer fotos, AjustesFlyer ajustes, DescargasFlyer descargas,
                                VersionesFlyer versiones, CorreccionFlyer correccion, FondoFlyer fondos,
                                ChatFlyer chat, MaquetacionesFlyer maquetaciones) {
        this.consulta = consulta;
        this.generacion = generacion;
        this.descarte = descarte;
        this.fotos = fotos;
        this.ajustes = ajustes;
        this.descargas = descargas;
        this.versiones = versiones;
        this.correccion = correccion;
        this.fondos = fondos;
        this.chat = chat;
        this.maquetaciones = maquetaciones;
    }

    /** Todo lo que la pantalla del flyer necesita para componer y avisar. 404 si la campaña no existe. */
    @GetMapping
    public ConsultaFlyer.FlyerVista ver(@PathVariable UUID campanaId) {
        return consulta.de(campanaId);
    }

    /**
     * Generar cuatro versiones con IA, cada una con su ángulo y su diseño (T056, T069, R15, R20): 201 si salió
     * alguna nueva, 200 si la petición se repitió; 409 si la campaña está archivada o ya se está
     * generando, 422 con lo que falta y 503 con el motivo si no salió ninguna.
     */
    @PostMapping("/generaciones")
    public ResponseEntity<GeneracionVista> generar(@PathVariable UUID campanaId, @RequestBody Generar peticion) {
        GeneracionFlyer.Generacion g = generacion.generar(campanaId, peticion.idPeticion());
        GeneracionVista vista = new GeneracionVista(
                g.versiones().stream().map(v -> consulta.version(campanaId, v.getId())).toList(),
                g.fallidas(), g.titularRepetido());
        return ResponseEntity.status(g.nueva() ? HttpStatus.CREATED : HttpStatus.OK).body(vista);
    }

    /**
     * Escribir o corregir una versión a mano: 201 la nueva, 200 si la petición se repitió; 422 con
     * cada campo que falla o si la corrección no cambia nada; 409 si la campaña está archivada.
     */
    @PostMapping("/versiones/manual")
    public ResponseEntity<ConsultaFlyer.VersionVista> manual(@PathVariable UUID campanaId, @RequestBody Manual peticion) {
        GeneracionFlyer.Generada g = correccion.crear(campanaId, peticion.idPeticion(), peticion.versionBaseId(),
                peticion.angulo(), peticion.contenido(), peticion.fotoIdeal(), peticion.actor());
        return ResponseEntity.status(g.nueva() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(consulta.version(campanaId, g.version().getId()));
    }

    /**
     * El mismo texto en otro diseño (specs/005, FR-108, R7): 201 la nueva, 200 si la petición se repitió;
     * 422 si el diseño es el de la base; 409 si la campaña está archivada; 404 si la versión no es suya.
     */
    @PostMapping("/versiones/{versionId}/diseno")
    public ResponseEntity<ConsultaFlyer.VersionVista> otroDiseno(@PathVariable UUID campanaId, @PathVariable UUID versionId,
                                                               @RequestBody OtroDiseno peticion) {
        GeneracionFlyer.Generada g = correccion.otroDiseno(campanaId, versionId, peticion.idPeticion(), peticion.diseno(),
                peticion.actor());
        return ResponseEntity.status(g.nueva() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(consulta.version(campanaId, g.version().getId()));
    }

    /**
     * Guardar la maquetación de una versión en un formato (specs/005, FR-110 a FR-115, FR-124, FR-126, R4),
     * sobre la misma versión: 200 con la que queda, también si la petición se repitió o no cambió nada;
     * 409 {@code application/problem+json} con {@code actual} si otra persona guardó desde que se abrió,
     * y 409 sin ella si la campaña está archivada; 404 si la versión no es suya; 422 con {@code fallas}.
     */
    @PutMapping("/versiones/{versionId}/maquetaciones/{formato}")
    public ConsultaFlyer.MaquetacionVista guardarMaquetacion(@PathVariable UUID campanaId, @PathVariable UUID versionId,
                                                            @PathVariable MaquetacionFlyer.Formato formato,
                                                            @RequestBody GuardarMaquetacion peticion) {
        return maquetaciones.guardar(campanaId, versionId, formato, peticion.idPeticion(), peticion.revision(),
                peticion.bloques(), peticion.fondo(), peticion.actor());
    }

    /** La conversación del chat con el agente, la más antigua primero (FR-042). 404 si la campaña no existe. */
    @GetMapping("/chat")
    public List<ConsultaFlyer.MensajeVista> conversacion(@PathVariable UUID campanaId) {
        return consulta.mensajes(campanaId, chat.conversacion(campanaId));
    }

    /**
     * Pedir un cambio de texto al agente sobre la versión que se ve (FR-040, FR-041): 201 con el
     * mensaje, la respuesta y la versión nueva si hubo cambio; 200 si la petición se repitió; 404 si
     * la versión no es de la campaña; 409 si está archivada; 422 con un mensaje vacío o largo; 503 si
     * el agente no respondió, sin guardar nada.
     */
    @PostMapping("/chat")
    public ResponseEntity<ChatVista> chatear(@PathVariable UUID campanaId, @RequestBody Chat peticion) {
        ChatFlyer.Pareja p = chat.enviar(campanaId, peticion.idPeticion(), peticion.versionId(), peticion.mensaje(),
                peticion.actor());
        List<MensajeFlyer> pareja = p.agente() == null ? List.of(p.persona()) : List.of(p.persona(), p.agente());
        ChatVista vista = new ChatVista(consulta.mensajes(campanaId, pareja),
                p.version() == null ? null : consulta.version(campanaId, p.version().getId()), p.enUso());
        return ResponseEntity.status(p.nueva() ? HttpStatus.CREATED : HttpStatus.OK).body(vista);
    }

    @GetMapping("/versiones/{versionId}")
    public ConsultaFlyer.VersionVista version(@PathVariable UUID campanaId, @PathVariable UUID versionId) {
        return consulta.version(campanaId, versionId);
    }

    /**
     * Valorar una versión: «sirve» o «no sirve», con motivo opcional. Marcar «no sirve» la que está
     * en uso la saca de uso. Devuelve la versión tal como queda.
     */
    @PutMapping("/versiones/{versionId}/valoracion")
    public ConsultaFlyer.VersionVista valorar(@PathVariable UUID campanaId, @PathVariable UUID versionId,
                                              @RequestBody Valorar peticion) {
        versiones.valorar(campanaId, versionId, peticion.veredicto(), peticion.motivo());
        return consulta.version(campanaId, versionId);
    }

    /** Elegir la versión en uso: 409 si tiene hallazgos abiertos, está marcada «no sirve» o la campaña está archivada. */
    @PutMapping("/en-uso")
    public ConsultaFlyer.FlyerVista ponerEnUso(@PathVariable UUID campanaId, @RequestBody EnUso peticion) {
        versiones.ponerEnUso(campanaId, peticion.versionId());
        return consulta.de(campanaId);
    }

    /** Descartar un hallazgo con motivo. Devuelve su versión tal como queda. */
    @PostMapping("/hallazgos/{hallazgoId}/descarte")
    public ConsultaFlyer.VersionVista descartar(@PathVariable UUID campanaId, @PathVariable UUID hallazgoId,
                                                @RequestBody Descartar peticion) {
        UUID versionId = descarte.descartar(campanaId, hallazgoId, peticion.motivo(), peticion.actor());
        return consulta.version(campanaId, versionId);
    }

    /**
     * Subir o reemplazar la foto: 413 si pasa de 7 MB, 415 si no es PNG, JPEG ni WebP (por su
     * contenido, no por su nombre) y 409 si la campaña está archivada. Tras un rechazo, la foto
     * anterior sigue igual.
     */
    @PutMapping(path = "/foto", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ConsultaFlyer.FlyerVista subirFoto(@PathVariable UUID campanaId, @RequestParam("archivo") MultipartFile archivo) {
        fotos.subir(campanaId, bytes(archivo));
        return consulta.de(campanaId);
    }

    /**
     * Los bytes de la foto, solo para la consola (FR-023): detrás de la clave del panel y nunca por
     * una URL pública. {@code private, no-cache} con su ETag: el navegador pregunta cada vez y, si es
     * la misma, recibe un 304 sin bytes; si se reemplazó, la nueva al momento.
     */
    @GetMapping("/foto")
    public ResponseEntity<byte[]> foto(@PathVariable UUID campanaId, WebRequest peticion) {
        FotoFlyer.Foto foto = fotos.leer(campanaId);
        String etag = "\"" + foto.etiqueta() + "\"";
        if (peticion.checkNotModified(etag)) {
            return null;
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(foto.tipo()))
                .cacheControl(CacheControl.noCache().cachePrivate())
                .eTag(etag)
                .header("X-Content-Type-Options", "nosniff")
                .body(foto.contenido());
    }

    /** Cambiar el encuadre sin volver a subir la foto. 409 si no hay foto o la campaña está archivada. */
    @PutMapping("/foto/foco")
    public ConsultaFlyer.FlyerVista enfocar(@PathVariable UUID campanaId, @RequestBody Enfocar peticion) {
        fotos.enfocar(campanaId, peticion.foco());
        return consulta.de(campanaId);
    }

    /**
     * Pedir un fondo con IA: 201 el nuevo, 200 si la petición se repitió; 422 con una escena fuera de
     * 10 a 500 caracteres; 409 si está archivada o ya se está generando otro; 503 si está apagado o falla.
     */
    @PostMapping("/fondo")
    public ResponseEntity<ConsultaFlyer.FlyerVista> pedirFondo(@PathVariable UUID campanaId, @RequestBody PedirFondo peticion) {
        FondoFlyer.Pedido p = fondos.pedir(campanaId, peticion.idPeticion(), peticion.escena());
        return ResponseEntity.status(p.nuevo() ? HttpStatus.CREATED : HttpStatus.OK).body(consulta.de(campanaId));
    }

    /** Quitar el fondo. 204 también si no había. */
    @DeleteMapping("/fondo")
    public ResponseEntity<Void> quitarFondo(@PathVariable UUID campanaId) {
        fondos.quitar(campanaId);
        return ResponseEntity.noContent().build();
    }

    /** Los bytes del fondo, solo para la consola, como la foto: privado, con ETag y 304. */
    @GetMapping("/fondo")
    public ResponseEntity<byte[]> fondo(@PathVariable UUID campanaId, WebRequest peticion) {
        FondoFlyer.Fondo fondo = fondos.leer(campanaId);
        String etag = "\"" + fondo.etiqueta() + "\"";
        if (peticion.checkNotModified(etag)) {
            return null;
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(fondo.tipo()))
                .cacheControl(CacheControl.noCache().cachePrivate())
                .eTag(etag)
                .header("X-Content-Type-Options", "nosniff")
                .body(fondo.contenido());
    }

    /**
     * Elegir la imagen que usa el flyer, la foto subida o la imagen con IA (specs/005, FR-130): 200 con el
     * flyer; 422 si falta o la elegida no existe; 409 si la campaña está archivada.
     */
    @PutMapping("/imagen")
    public ConsultaFlyer.FlyerVista elegirImagen(@PathVariable UUID campanaId, @RequestBody ElegirImagen peticion) {
        ajustes.elegirImagen(campanaId, peticion.imagen(), peticion.actor());
        return consulta.de(campanaId);
    }

    /**
     * Limitar los días que anuncia el flyer. Las versiones se vuelven a revisar contra los días
     * nuevos. 422 si la lista está vacía o algún día no es de la campaña; 409 si está archivada.
     */
    @PutMapping("/dias")
    public ConsultaFlyer.FlyerVista anunciarDias(@PathVariable UUID campanaId, @RequestBody Dias peticion) {
        ajustes.anunciarDias(campanaId, peticion.diaEventoIds());
        return consulta.de(campanaId);
    }

    /** El nombre de quien da la sesión. 422 si pasa de 60 caracteres o lleva un dato de contacto. */
    @PutMapping("/ponente")
    public ConsultaFlyer.FlyerVista cambiarPonente(@PathVariable UUID campanaId, @RequestBody Ponente peticion) {
        ajustes.cambiarPonente(campanaId, peticion.nombre());
        return consulta.de(campanaId);
    }

    /** Rol, cupos y modalidad (T057): 200 con el flyer; 422 si el rol lleva contacto o los cupos son menos de 1. */
    @PutMapping("/detalles")
    public ConsultaFlyer.FlyerVista cambiarDetalles(@PathVariable UUID campanaId, @RequestBody Detalles peticion) {
        ajustes.cambiarDetalles(campanaId, peticion.rolPonente(), peticion.cupos(), peticion.modalidad());
        return consulta.de(campanaId);
    }

    /**
     * Registrar una descarga, antes de componer el PNG. 204 si se puede; 409 si la versión tiene
     * hallazgos abiertos (también los que aparezcan al revisarla con los días de hoy) o si los días
     * no caben. La consola solo descarga con el 204.
     */
    @PostMapping("/descargas")
    public ResponseEntity<Void> registrarDescarga(@PathVariable UUID campanaId, @RequestBody Descarga peticion) {
        descargas.registrar(campanaId, peticion.idPeticion(), peticion.versionId(), peticion.formato());
        return ResponseEntity.noContent().build();
    }

    private static byte[] bytes(MultipartFile archivo) {
        try {
            return archivo.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer el archivo subido", e);
        }
    }
}
