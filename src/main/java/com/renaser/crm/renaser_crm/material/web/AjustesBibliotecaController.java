package com.renaser.crm.renaser_crm.material.web;

import com.renaser.crm.renaser_crm.material.aplicacion.AjustesDeBiblioteca;
import com.renaser.crm.renaser_crm.material.aplicacion.RepositorioDeMaterial.Ajustes;
import com.renaser.crm.renaser_crm.material.dominio.TipoDeMaterial;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Los topes de tamaño y la línea antes de enviar de la biblioteca de una marca (spec 040, FR-02 y FR-09). */
@RestController
@RequestMapping("/api/admin/marcas/{marcaId}/biblioteca/ajustes")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class AjustesBibliotecaController {

    private static final String ACTOR = "CONSOLA";

    private final AjustesDeBiblioteca ajustes;

    public AjustesBibliotecaController(AjustesDeBiblioteca ajustes) {
        this.ajustes = ajustes;
    }

    public record AjustesRequest(Integer maxImagenMb, Integer maxAudioMb, Integer maxVideoMb, Integer maxPdfMb, String textoEnvio) {
    }

    public record AjustesResponse(int maxImagenMb, int maxAudioMb, int maxVideoMb, int maxPdfMb, String textoEnvio,
                                  Map<String, Integer> techos) {
        static AjustesResponse de(Ajustes a) {
            Map<String, Integer> techos = new LinkedHashMap<>();
            for (TipoDeMaterial t : TipoDeMaterial.values()) if (t.tieneArchivo()) techos.put(t.name(), t.techoMb());
            return new AjustesResponse(a.maxImagenMb(), a.maxAudioMb(), a.maxVideoMb(), a.maxPdfMb(), a.textoEnvio(), techos);
        }
    }

    @GetMapping
    public AjustesResponse ver(@PathVariable UUID marcaId) {
        return AjustesResponse.de(ajustes.de(marcaId));
    }

    /** Lo que no llega queda en el valor que ya tenía (o en el techo si nunca se cambió). */
    @PutMapping
    public AjustesResponse cambiar(@PathVariable UUID marcaId, @RequestBody AjustesRequest c) {
        Ajustes actual = ajustes.de(marcaId);
        Ajustes nuevos = new Ajustes(c.maxImagenMb() == null ? actual.maxImagenMb() : c.maxImagenMb(),
                c.maxAudioMb() == null ? actual.maxAudioMb() : c.maxAudioMb(),
                c.maxVideoMb() == null ? actual.maxVideoMb() : c.maxVideoMb(),
                c.maxPdfMb() == null ? actual.maxPdfMb() : c.maxPdfMb(),
                c.textoEnvio() == null ? actual.textoEnvio() : c.textoEnvio());
        return AjustesResponse.de(ajustes.cambiar(marcaId, nuevos, ACTOR));
    }
}
