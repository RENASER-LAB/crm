import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Api } from '../../../core/api/api';
import { ApiConfiguration } from '../../../core/api/api-configuration';
import { apiAdminCampanasCampanaIdFlyerDescargasPost } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-descargas-post';
import { apiAdminCampanasCampanaIdFlyerDiasPut } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-dias-put';
import { apiAdminCampanasCampanaIdFlyerEnUsoPut } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-en-uso-put';
import { apiAdminCampanasCampanaIdFlyerFondoDelete } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-fondo-delete';
import { apiAdminCampanasCampanaIdFlyerFondoPost } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-fondo-post';
import { apiAdminCampanasCampanaIdFlyerFotoFocoPut } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-foto-foco-put';
import { apiAdminCampanasCampanaIdFlyerFotoPut } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-foto-put';
import { apiAdminCampanasCampanaIdFlyerGeneracionesPost } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-generaciones-post';
import { apiAdminCampanasCampanaIdFlyerGet } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-get';
import { apiAdminCampanasCampanaIdFlyerImagenPut } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-imagen-put';
import { apiAdminCampanasCampanaIdFlyerHallazgosHallazgoIdDescartePost } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-hallazgos-hallazgo-id-descarte-post';
import { apiAdminCampanasCampanaIdFlyerPonentePut } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-ponente-put';
import { apiAdminCampanasCampanaIdFlyerDetallesPut } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-detalles-put';
import { apiAdminCampanasCampanaIdFlyerChatGet } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-chat-get';
import { apiAdminCampanasCampanaIdFlyerChatPost } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-chat-post';
import { apiAdminCampanasCampanaIdFlyerVersionesManualPost } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-versiones-manual-post';
import { apiAdminCampanasCampanaIdFlyerVersionesVersionIdDisenoPost } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-versiones-version-id-diseno-post';
import { apiAdminCampanasCampanaIdFlyerVersionesVersionIdGet } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-versiones-version-id-get';
import { apiAdminCampanasCampanaIdFlyerVersionesVersionIdMaquetacionesFormatoPut } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-versiones-version-id-maquetaciones-formato-put';
import { apiAdminCampanasCampanaIdFlyerVersionesVersionIdValoracionPut } from '../../../core/api/fn/operations/api-admin-campanas-campana-id-flyer-versiones-version-id-valoracion-put';
import type {
  Angulo,
  BloquesMaquetacion,
  Contenido,
  Diseno,
  FlyerVista,
  Foco,
  Formato,
  Generacion,
  ImagenFlyer,
  Maquetacion,
  MensajeFlyer,
  Modalidad,
  RespuestaChat,
  VersionFlyer,
} from '../../../core/api/models';

/** Un `idPeticion` nuevo: uno por clic. Para reintentar el mismo clic, se reutiliza el mismo. */
export function nuevaPeticion(): string {
  return crypto.randomUUID();
}

/** Lo que se escribe a mano: con `versionBaseId` es una corrección; sin él, desde cero (FR-015, FR-016). */
export interface VersionAMano {
  angulo: Angulo;
  contenido: Contenido;
  versionBaseId?: string | null;
  fotoIdeal?: string | null;
  /** Quién la escribe: el nombre de Ajustes; sin él, el servidor firma «consola» (specs/005, T004). */
  actor?: string | null;
}

/**
 * El flyer de una campaña: las 13 rutas de `contracts/flyers-api.yaml` (specs/003, T016), sobre las
 * funciones que genera `ng-openapi-gen` en `core/api`. La clave del panel la pone el interceptor.
 *
 * - Las escrituras idempotentes (generar, escribir a mano, pedir un fondo, registrar una descarga)
 *   llevan un `idPeticion`. Si no se pasa, se crea uno nuevo; la pantalla crea uno por clic y lo
 *   reutiliza si reintenta, para que el servidor no repita el trabajo ni el costo (FR-033).
 * - La foto y el fondo se piden con `HttpClient` y `Accept: image/*`: el cliente generado obliga a
 *   elegir una variante por tipo (PNG, JPEG o WebP), y la imagen puede ser cualquiera de los tres.
 *   Llegan como `Blob`, y el navegador revalida con su ETag por su cuenta.
 * - Los errores llegan como `HttpErrorResponse`: cada pantalla decide qué dice ante un 409, un 422 o
 *   un 503.
 */
@Injectable({ providedIn: 'root' })
export class FlyerService {
  private readonly api = inject(Api);
  private readonly http = inject(HttpClient);
  private readonly config = inject(ApiConfiguration);

  ver(campanaId: string): Promise<FlyerVista> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerGet, { campanaId });
  }

  version(campanaId: string, versionId: string): Promise<VersionFlyer> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerVersionesVersionIdGet, {
      campanaId,
      versionId,
    });
  }

  /** Las cuatro versiones a la vez, cada una con su ángulo y su diseño (T056, T069). */
  generar(campanaId: string, idPeticion = nuevaPeticion()): Promise<Generacion> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerGeneracionesPost, {
      campanaId,
      body: { idPeticion },
    });
  }

  escribir(
    campanaId: string,
    version: VersionAMano,
    idPeticion = nuevaPeticion(),
  ): Promise<VersionFlyer> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerVersionesManualPost, {
      campanaId,
      body: {
        idPeticion,
        angulo: version.angulo,
        contenido: version.contenido,
        versionBaseId: version.versionBaseId ?? null,
        fotoIdeal: version.fotoIdeal ?? null,
        actor: version.actor ?? null,
      },
    });
  }

  /**
   * El mismo texto de una versión en otro diseño, sin IA (specs/005, FR-108, R7). Crea una versión
   * nueva hecha por una persona; la de partida no cambia. Responde 201 con la nueva, 200 si se repite
   * el `idPeticion`, 422 si el diseño es el mismo de la base y 409 si la campaña está archivada.
   *
   * @param actor el nombre de Ajustes; sin él, el servidor firma «consola»
   */
  otroDiseno(
    campanaId: string,
    versionId: string,
    diseno: Diseno,
    actor: string | null,
    idPeticion = nuevaPeticion(),
  ): Promise<VersionFlyer> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerVersionesVersionIdDisenoPost, {
      campanaId,
      versionId,
      body: { idPeticion, diseno, actor },
    });
  }

  /**
   * Guarda la maquetación de una versión en un formato (specs/005, R4, FR-113, FR-126): solo lo
   * cambiado respecto del diseño, sobre la misma versión y sin IA. `revision` es la que la consola
   * vio (0 si el formato aún no tiene fila). Responde 200 con la vigente; con la misma huella no sube
   * la revisión, y con un `idPeticion` repetido devuelve lo guardado sin volver a guardar. Un 409 con
   * `actual` es que otra persona guardó antes (`MaquetacionCambiada`); sin `actual`, que la campaña
   * está archivada. Un 422 trae `fallas`.
   *
   * @param actor el nombre de Ajustes; sin él, el servidor firma «consola»
   */
  guardarMaquetacion(
    campanaId: string,
    versionId: string,
    formato: Formato,
    maquetacion: { revision: number; bloques: BloquesMaquetacion; fondo: string | null },
    actor: string | null,
    idPeticion = nuevaPeticion(),
  ): Promise<Maquetacion> {
    return this.api.invoke(
      apiAdminCampanasCampanaIdFlyerVersionesVersionIdMaquetacionesFormatoPut,
      {
        campanaId,
        versionId,
        formato,
        body: {
          idPeticion,
          revision: maquetacion.revision,
          bloques: maquetacion.bloques,
          fondo: maquetacion.fondo,
          actor,
        },
      },
    );
  }

  valorar(
    campanaId: string,
    versionId: string,
    veredicto: 'SIRVE' | 'NO_SIRVE',
    motivo?: string | null,
  ): Promise<VersionFlyer> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerVersionesVersionIdValoracionPut, {
      campanaId,
      versionId,
      body: { veredicto, motivo: motivo ?? null },
    });
  }

  ponerEnUso(campanaId: string, versionId: string): Promise<FlyerVista> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerEnUsoPut, {
      campanaId,
      body: { versionId },
    });
  }

  /** @param actor el nombre de Ajustes; sin él, el servidor firma «consola» */
  descartar(
    campanaId: string,
    hallazgoId: string,
    motivo: string,
    actor?: string | null,
  ): Promise<VersionFlyer> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerHallazgosHallazgoIdDescartePost, {
      campanaId,
      hallazgoId,
      body: { motivo, actor: actor ?? null },
    });
  }

  /** @param diaEventoIds `null` vuelve a todos los días que no han terminado */
  anunciarDias(campanaId: string, diaEventoIds: string[] | null): Promise<FlyerVista> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerDiasPut, {
      campanaId,
      body: { diaEventoIds },
    });
  }

  /** @param nombre `null` o en blanco lo quita */
  cambiarPonente(campanaId: string, nombre: string | null): Promise<FlyerVista> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerPonentePut, {
      campanaId,
      body: { nombre },
    });
  }

  /** La conversación del chat con el agente, la más antigua primero (FR-042, T066). */
  chat(campanaId: string): Promise<MensajeFlyer[]> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerChatGet, { campanaId });
  }

  /**
   * Pedir un cambio de texto al agente sobre la versión que se ve (FR-040, T066). Reintentar el mismo
   * pedido reutiliza su `idPeticion`: el servidor devuelve lo guardado y no vuelve a llamar.
   */
  pedirCambio(
    campanaId: string,
    versionId: string,
    mensaje: string,
    actor: string | null,
    idPeticion = nuevaPeticion(),
  ): Promise<RespuestaChat> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerChatPost, {
      campanaId,
      body: { idPeticion, versionId, mensaje, actor },
    });
  }

  /**
   * El rol de quien da la sesión, los cupos y la modalidad (FR-039, T057). Los pintan el dorado, el
   * claro y el retrato; `null` quita cada dato.
   */
  detalles(
    campanaId: string,
    datos: { rolPonente: string | null; cupos: number | null; modalidad: Modalidad | null },
  ): Promise<FlyerVista> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerDetallesPut, { campanaId, body: datos });
  }

  subirFoto(campanaId: string, archivo: Blob): Promise<FlyerVista> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerFotoPut, { campanaId, body: { archivo } });
  }

  enfocar(campanaId: string, foco: Foco): Promise<FlyerVista> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerFotoFocoPut, {
      campanaId,
      body: { foco },
    });
  }

  foto(campanaId: string): Promise<Blob> {
    return this.imagen(campanaId, 'foto');
  }

  pedirFondo(campanaId: string, escena: string, idPeticion = nuevaPeticion()): Promise<FlyerVista> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerFondoPost, {
      campanaId,
      body: { idPeticion, escena },
    });
  }

  quitarFondo(campanaId: string): Promise<void> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerFondoDelete, { campanaId });
  }

  fondo(campanaId: string): Promise<Blob> {
    return this.imagen(campanaId, 'fondo');
  }

  /**
   * Elegir la imagen que usa el flyer, la foto subida o la imagen con IA (specs/005, FR-130, T043).
   *
   * @param actor el nombre de Ajustes; sin él, el servidor firma «consola»
   */
  elegirImagen(campanaId: string, imagen: ImagenFlyer, actor: string | null): Promise<FlyerVista> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerImagenPut, {
      campanaId,
      body: { imagen, actor },
    });
  }

  /** Antes de componer el PNG: solo se descarga si responde 204 (T033, T036). */
  registrarDescarga(
    campanaId: string,
    versionId: string,
    formato: Formato,
    idPeticion = nuevaPeticion(),
  ): Promise<void> {
    return this.api.invoke(apiAdminCampanasCampanaIdFlyerDescargasPost, {
      campanaId,
      body: { idPeticion, versionId, formato },
    });
  }

  private imagen(campanaId: string, cual: 'foto' | 'fondo'): Promise<Blob> {
    const url = `${this.config.rootUrl}/api/admin/campanas/${encodeURIComponent(campanaId)}/flyer/${cual}`;
    return firstValueFrom(
      this.http.get(url, { responseType: 'blob', headers: { Accept: 'image/*' } }),
    );
  }
}
