package com.renaser.crm.renaser_crm.material.aplicacion;

import com.renaser.crm.renaser_crm.material.dominio.Material;
import com.renaser.crm.renaser_crm.material.dominio.TipoDeMaterial;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lo que el módulo necesita de la base. Lo implementa {@code infraestructura.MaterialJdbc}. */
public interface RepositorioDeMaterial {

    /** Los topes de una marca en MB y la línea antes de enviar; una marca sin fila usa los techos de WhatsApp. */
    record Ajustes(int maxImagenMb, int maxAudioMb, int maxVideoMb, int maxPdfMb, String textoEnvio) {

        public static Ajustes techos() {
            return new Ajustes(TipoDeMaterial.IMAGEN.techoMb(), TipoDeMaterial.AUDIO.techoMb(), TipoDeMaterial.VIDEO.techoMb(),
                    TipoDeMaterial.PDF.techoMb(), null);
        }

        public int topeMb(TipoDeMaterial tipo) {
            return switch (tipo) {
                case IMAGEN -> maxImagenMb;
                case AUDIO -> maxAudioMb;
                case VIDEO -> maxVideoMb;
                case PDF -> maxPdfMb;
                case ENLACE -> 0;
            };
        }
    }

    /** Todas las piezas de la marca (la lista es corta: la búsqueda por texto y la paginación se hacen en memoria). */
    List<Material> deLaMarca(UUID marcaId, TipoDeMaterial tipo, Boolean activo);

    Optional<Material> material(UUID id);

    void insertar(Material material);

    void actualizar(Material material);

    void cambiarActivo(UUID id, boolean activo, Instant ahora);

    Optional<Ajustes> ajustes(UUID marcaId);

    void guardarAjustes(UUID marcaId, Ajustes ajustes, Instant ahora);
}
