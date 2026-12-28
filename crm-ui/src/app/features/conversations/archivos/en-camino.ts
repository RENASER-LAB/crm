import type { DatosDeArchivo } from '../../../core/conversaciones/archivos-api';
import type { MensajeBandeja } from '../../../core/conversaciones/bandeja-api';

/**
 * Un archivo que se mandó a un chat y el hilo todavía no trae (spec 053). Vive en la sesión de ese chat desde que se pulsa enviar: pasar a otro
 * no lo mueve de sitio ni lo detiene.
 *
 * `espera` y `subiendo`: todavía se puede cancelar. `mandando`: ya está subido y sale por la misma cola que los textos (`envio.ts`), con sus mismas
 * garantías. `fallo`: no salió; se dice por qué y se puede reintentar.
 */
export interface ArchivoEnCamino {
  readonly datos: DatosDeArchivo;
  /** El texto que lo acompaña. */
  readonly leyenda: string;
  /** Nulo si ya está en el CRM y solo falta mandarlo. */
  readonly contenido: Blob | null;
  /** El último mensaje que se veía al mandarlo. */
  readonly desde: number;
  /** La clave con la que sale: la misma mientras no se sepa que el bot lo rechazó. */
  readonly clave: string;
  readonly estado: 'espera' | 'subiendo' | 'mandando' | 'fallo';
  /** De 0 a 1. */
  readonly avance: number;
  readonly motivo: string | null;
}

/** Cómo se nombra en la lista y para quien usa lector de pantalla. */
export function etiquetaDeArchivo(d: Pick<DatosDeArchivo, 'clase' | 'nota_de_voz' | 'nombre'>): string {
  switch (d.clase) {
    case 'image':
      return 'Foto';
    case 'video':
      return 'Video';
    case 'audio':
      return d.nota_de_voz ? 'Nota de voz' : 'Audio';
    case 'sticker':
      return 'Sticker';
    default:
      return d.nombre;
  }
}

/** El identificador del archivo que lleva un mensaje mandado desde el CRM. */
export function archivoDe(m: Pick<MensajeBandeja, 'content'>): string | null {
  const id = m.content['type'] === 'media' ? m.content['archivo_id'] : null;
  return typeof id === 'string' ? id : null;
}

/** El mismo mensaje que traerá el hilo, para que la burbuja no cambie al llegar. */
export function comoMensaje(a: ArchivoEnCamino, sinConfirmar: boolean, ahora: number): MensajeBandeja {
  const d = a.datos;
  return {
    message_id: d.archivo_id, sequence: Number.MAX_SAFE_INTEGER, direction: 'SALIENTE', source: 'MANUAL', occurred_at: new Date(ahora).toISOString(),
    execution: a.estado === 'fallo' ? 'RECHAZADO' : sinConfirmar ? 'INCIERTO' : 'PENDIENTE', delivery: null,
    content: {
      type: 'media', kind: d.clase, archivo_id: d.archivo_id, ...(a.leyenda ? { caption: a.leyenda } : {}), ...(d.nota_de_voz ? { voice: true } : {}),
      ...(a.estado === 'espera' || a.estado === 'subiendo' ? { subiendo: true } : {}),
      ...(d.clase === 'document' ? { filename: d.nombre } : {}),
      archivo: { nombre: d.nombre, tipo: d.tipo, bytes: d.bytes, ancho: d.ancho ?? null, alto: d.alto ?? null, segundos: d.segundos ?? null },
    },
  };
}

/** Los datos con que se subió, sacados del mensaje: para volver a mandarlo sin elegirlo otra vez. */
export function datosDe(m: MensajeBandeja): DatosDeArchivo | null {
  const id = archivoDe(m);
  const a = m.content['archivo'] as { nombre?: string; tipo?: string; bytes?: number; ancho?: number | null; alto?: number | null; segundos?: number | null } | undefined;
  if (!id || !a?.tipo) return null;
  return {
    archivo_id: id, clase: m.content['kind'] as DatosDeArchivo['clase'], tipo: a.tipo, nombre: a.nombre ?? '', bytes: a.bytes ?? 0, nota_de_voz: m.content['voice'] === true,
    ancho: a.ancho ?? undefined, alto: a.alto ?? undefined, segundos: a.segundos ?? undefined,
  };
}
