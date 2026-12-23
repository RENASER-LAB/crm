import type { DatosDeArchivo } from '../../core/conversaciones/archivos-api';
import type { ContenidoEnvio, ConversacionBandejaApi, SolicitudEnvio } from '../../core/conversaciones/bandeja-api';

/** Lo que se mandó y todavía no se sabe si llegó, o que esperaba su turno detrás. */
export interface MensajeGuardado {
  readonly contenido: ContenidoEnvio;
  readonly texto: string;
  readonly desde: number;
  /** La clave con la que sale la primera vez: también si otra pestaña lo manda a la vez, el bot lo cuenta una sola vez. */
  readonly clave: string;
  /** Lo que ya se le pidió al bot. Sin ella, ese mensaje nunca salió de aquí. */
  readonly solicitud?: SolicitudEnvio;
  /** Si es un archivo ya subido, sus datos: para volver a enseñarlo. */
  readonly archivo?: DatosDeArchivo;
}
export interface EnvioGuardado {
  readonly chat: ConversacionBandejaApi;
  readonly cola: readonly MensajeGuardado[];
  /** Los archivos que no terminaron de subir: al recargar se pierden, y se dice cuáles eran. */
  readonly perdidos?: readonly string[];
}

/**
 * Lo que quedó saliendo de cada chat, al lado de los borradores (`borradores.ts`) y con su misma vida: aguanta recargar la página y se
 * borra al cerrar la pestaña o la sesión. Al volver no se manda nada: se enseña «No sabemos si llegó» y se comprueba con la misma clave.
 */
export const CLAVE_ENVIOS = 'crm.envios';

export function leerEnvios(almacen: () => Storage = () => sessionStorage): Record<string, EnvioGuardado> {
  try {
    const crudo: unknown = JSON.parse(almacen().getItem(CLAVE_ENVIOS) ?? '{}');
    if (!crudo || typeof crudo !== 'object' || Array.isArray(crudo)) return {};
    return Object.fromEntries(Object.entries(crudo as Record<string, Partial<EnvioGuardado> | null>).filter((e): e is [string, EnvioGuardado] => {
      const [id, v] = e;
      return v?.chat?.conversation_id === id && Array.isArray(v.cola) && (v.cola.length > 0 || !!v.perdidos?.length)
        && (!v.perdidos || (Array.isArray(v.perdidos) && v.perdidos.every((n) => typeof n === 'string')))
        && v.cola.every((m) => !!m?.contenido && typeof m.texto === 'string' && typeof m.clave === 'string' && (!m.solicitud || m.solicitud.conversation_id === id));
    }));
  } catch {
    return {};
  }
}

/** Los guardados con los de ese chat cambiados; sin ninguno, se quita. */
export function guardarEnvio(
  actuales: Record<string, EnvioGuardado>,
  id: string,
  envio: EnvioGuardado | null,
  almacen: () => Storage = () => sessionStorage,
): Record<string, EnvioGuardado> {
  const { [id]: _, ...resto } = actuales;
  const nuevos = envio?.cola.length || envio?.perdidos?.length ? { ...resto, [id]: envio } : resto;
  try {
    if (Object.keys(nuevos).length) almacen().setItem(CLAVE_ENVIOS, JSON.stringify(nuevos));
    else almacen().removeItem(CLAVE_ENVIOS);
  } catch {
    // Modo privado o sin espacio: valen mientras la página siga abierta.
  }
  return nuevos;
}
