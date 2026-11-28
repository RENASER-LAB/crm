package com.renaser.crm.renaser_crm.material.aplicacion;

import com.renaser.crm.renaser_crm.material.aplicacion.RepositorioDeMaterial.Ajustes;
import com.renaser.crm.renaser_crm.material.dominio.TipoDeMaterial;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Los topes de tamaño por tipo de una marca (hacia abajo de los techos de WhatsApp, FR-02) y la línea que dice el bot antes de enviar una
 * pieza (FR-09). Sin fila, una marca usa los techos y el bot, su línea neutra.
 */
@Service
public class AjustesDeBiblioteca {

    public static final int TEXTO_ENVIO_MAXIMO = 200;

    private final RepositorioDeMaterial repositorio;
    private final ConsultaDeMarcas marcas;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public AjustesDeBiblioteca(RepositorioDeMaterial repositorio, ConsultaDeMarcas marcas, AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.marcas = marcas;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional(readOnly = true)
    public Ajustes de(UUID marcaId) {
        marcas.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
        return repositorio.ajustes(marcaId).orElseGet(Ajustes::techos);
    }

    @Transactional
    public Ajustes cambiar(UUID marcaId, Ajustes nuevos, String actor) {
        var marca = marcas.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
        if (marca.archivada()) {
            throw new RechazoConCodigoException(409, "marca_archivada", "La marca está archivada: restáurala para cambiar la biblioteca.");
        }
        for (TipoDeMaterial tipo : TipoDeMaterial.values()) {
            if (!tipo.tieneArchivo()) continue;
            int tope = nuevos.topeMb(tipo);
            if (tope < 1 || tope > tipo.techoMb()) {
                throw new RechazoConCodigoException(422, "ajustes_invalidos", "El tope de " + tipo.queEs() + " va de 1 a "
                        + tipo.techoMb() + " MB: es lo que WhatsApp admite.");
            }
        }
        String texto = nuevos.textoEnvio() == null || nuevos.textoEnvio().isBlank() ? null : nuevos.textoEnvio().strip();
        if (texto != null && texto.codePointCount(0, texto.length()) > TEXTO_ENVIO_MAXIMO) {
            throw new RechazoConCodigoException(422, "ajustes_invalidos", "La línea antes de enviar tiene hasta " + TEXTO_ENVIO_MAXIMO
                    + " caracteres.");
        }
        Ajustes guardados = new Ajustes(nuevos.maxImagenMb(), nuevos.maxAudioMb(), nuevos.maxVideoMb(), nuevos.maxPdfMb(), texto);
        repositorio.guardarAjustes(marcaId, guardados, reloj.instant());
        auditoria.registrar(actor, Acciones.BIBLIOTECA_AJUSTES_ACTUALIZADOS, "marca", marcaId, null,
                "imagen=" + guardados.maxImagenMb() + "; audio=" + guardados.maxAudioMb() + "; video=" + guardados.maxVideoMb()
                        + "; pdf=" + guardados.maxPdfMb() + "; linea=" + (texto == null ? "neutra" : "propia"));
        return guardados;
    }
}
