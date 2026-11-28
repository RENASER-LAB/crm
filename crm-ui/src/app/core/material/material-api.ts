import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { textoDeError } from '../../shared/error-http';

/**
 * Biblioteca de material de una marca (spec 040, C6): `/api/admin/marcas/{id}/material` y `…/biblioteca/ajustes`.
 * Una pieza es un archivo (imagen, video, audio, PDF) o un enlace; no se borra, se desactiva.
 */
export type TipoMaterial = 'IMAGEN' | 'VIDEO' | 'AUDIO' | 'PDF' | 'ENLACE';

export interface Material {
  id: string;
  tipo: TipoMaterial;
  nombre: string;
  descripcion: string | null;
  palabras: string[];
  mime?: string | null;
  bytes?: number | null;
  archivoNombre?: string | null;
  enlaceUrl?: string | null;
  activo: boolean;
}

export interface PaginaMaterial {
  items: Material[];
  total: number;
  tamano?: number;
}

export interface AjustesBiblioteca {
  maxImagenMb: number;
  maxAudioMb: number;
  maxVideoMb: number;
  maxPdfMb: number;
  /** La línea que sale antes de enviar la pieza. */
  textoEnvio: string | null;
}

export interface FiltroMaterial {
  tipo: TipoMaterial | '';
  estado: 'activas' | 'inactivas' | 'todas';
  q: string;
  pagina: number;
}

export interface DatosMaterial {
  tipo: TipoMaterial;
  nombre: string;
  descripcion: string;
  palabras: string[];
  /** Solo para `ENLACE`. */
  enlaceUrl?: string;
  archivo?: File | null;
}

/** Los techos de WhatsApp: el tope de una marca solo puede bajar de aquí (FR-02). */
export const TECHOS_MB: Record<'imagen' | 'audio' | 'video' | 'pdf', number> = { imagen: 5, audio: 16, video: 16, pdf: 100 };
export const LIMITES_MATERIAL = { nombre: 120, descripcion: 300, palabras: 20, palabraMin: 2, palabraMax: 40, textoEnvio: 200, enlace: 500 } as const;

export const ETIQUETA_TIPO: Record<TipoMaterial, string> = { IMAGEN: 'Imagen', VIDEO: 'Video', AUDIO: 'Audio', PDF: 'PDF', ENLACE: 'Enlace' };

const MIMES: Record<Exclude<TipoMaterial, 'ENLACE'>, readonly string[]> = {
  IMAGEN: ['image/jpeg', 'image/png'],
  VIDEO: ['video/mp4', 'video/3gpp'],
  AUDIO: ['audio/ogg', 'audio/mpeg', 'audio/mp4', 'audio/aac', 'audio/amr'],
  PDF: ['application/pdf'],
};

/** Qué tipo de pieza es un archivo, por su formato; `null` si WhatsApp no lo admite. */
export function tipoDeArchivo(archivo: Pick<File, 'type'>): TipoMaterial | null {
  for (const [tipo, mimes] of Object.entries(MIMES)) if (mimes.includes(archivo.type)) return tipo as TipoMaterial;
  return null;
}

export function topeMb(tipo: TipoMaterial, a: AjustesBiblioteca): number {
  switch (tipo) {
    case 'IMAGEN': return a.maxImagenMb;
    case 'AUDIO': return a.maxAudioMb;
    case 'VIDEO': return a.maxVideoMb;
    default: return a.maxPdfMb;
  }
}

/** Lo que impide subir un archivo, antes de molestar al servidor; el texto va en llano. */
export function errorDeArchivo(archivo: Pick<File, 'type' | 'size'>, tope: AjustesBiblioteca): string | null {
  const tipo = tipoDeArchivo(archivo);
  if (!tipo) return 'Ese formato no se puede enviar por WhatsApp. Sube una imagen (JPG o PNG), un video (MP4), un audio o un PDF.';
  const mb = topeMb(tipo, tope);
  if (archivo.size > mb * 1024 * 1024) return `Ese archivo pesa más de ${mb} MB, el tope de esta marca para ${ETIQUETA_TIPO[tipo].toLowerCase()}.`;
  return null;
}

/** Lo que está mal en los datos de una pieza (vacío = se puede guardar). */
export function errorDeDatos(d: Pick<DatosMaterial, 'tipo' | 'nombre' | 'palabras' | 'enlaceUrl'>): string | null {
  if (!d.nombre.trim()) return 'Ponle un nombre a la pieza.';
  if (d.palabras.length > LIMITES_MATERIAL.palabras) return `Máximo ${LIMITES_MATERIAL.palabras} palabras clave.`;
  if (d.palabras.some((p) => p.length < LIMITES_MATERIAL.palabraMin || p.length > LIMITES_MATERIAL.palabraMax)) {
    return `Cada palabra clave lleva de ${LIMITES_MATERIAL.palabraMin} a ${LIMITES_MATERIAL.palabraMax} letras.`;
  }
  if (d.tipo === 'ENLACE' && !/^https:\/\/\S+$/i.test(d.enlaceUrl?.trim() ?? '')) return 'El enlace debe empezar con https://';
  return null;
}

export function pesoLegible(bytes?: number | null): string {
  if (bytes == null) return '';
  return bytes >= 1024 * 1024 ? `${(bytes / 1024 / 1024).toFixed(1)} MB` : `${Math.max(1, Math.round(bytes / 1024))} KB`;
}

const POR_CODIGO: Record<string, string> = {
  marca_archivada: 'La marca está archivada: restáurala para cambiar su material.',
  archivo_invalido: 'Ese archivo no sirve para WhatsApp. Revisa el formato y el peso.',
};
export const errorDeMaterial = (e: unknown): string => textoDeError(e, POR_CODIGO);

@Injectable({ providedIn: 'root' })
export class MaterialApi {
  private readonly http = inject(HttpClient);

  listar(marcaId: string, f: FiltroMaterial): Promise<PaginaMaterial> {
    let p = new HttpParams();
    if (f.tipo) p = p.set('tipo', f.tipo);
    if (f.estado !== 'todas') p = p.set('estado', f.estado === 'activas' ? 'ACTIVA' : 'INACTIVA');
    if (f.q.trim()) p = p.set('q', f.q.trim());
    if (f.pagina > 0) p = p.set('pagina', String(f.pagina));
    return firstValueFrom(this.http.get<PaginaMaterial>(`/api/admin/marcas/${marcaId}/material`, { params: p }));
  }

  /** Alta: un archivo va como multipart; un enlace, como JSON. */
  crear(marcaId: string, d: DatosMaterial): Promise<Material> {
    const ruta = `/api/admin/marcas/${marcaId}/material`;
    if (d.tipo === 'ENLACE') return firstValueFrom(this.http.post<Material>(ruta, this.cuerpoJson(d)));
    return firstValueFrom(this.http.post<Material>(ruta, this.cuerpoArchivo(d)));
  }

  /** Cambia los datos; con `archivo` reemplaza el archivo. */
  editar(marcaId: string, id: string, d: DatosMaterial): Promise<Material> {
    const ruta = `/api/admin/marcas/${marcaId}/material/${id}`;
    if (d.tipo === 'ENLACE') return firstValueFrom(this.http.put<Material>(ruta, this.cuerpoJson(d)));
    return firstValueFrom(this.http.put<Material>(ruta, this.cuerpoArchivo(d)));
  }

  desactivar(marcaId: string, id: string): Promise<Material> {
    return firstValueFrom(this.http.post<Material>(`/api/admin/marcas/${marcaId}/material/${id}/desactivar`, {}));
  }

  activar(marcaId: string, id: string): Promise<Material> {
    return firstValueFrom(this.http.post<Material>(`/api/admin/marcas/${marcaId}/material/${id}/activar`, {}));
  }

  /** Dirección de la vista previa (el CRM la sirve con su `Content-Type` y sin caché). */
  urlArchivo(marcaId: string, id: string): string {
    return `/api/admin/marcas/${marcaId}/material/${id}/archivo`;
  }

  ajustes(marcaId: string): Promise<AjustesBiblioteca> {
    return firstValueFrom(this.http.get<AjustesBiblioteca>(`/api/admin/marcas/${marcaId}/biblioteca/ajustes`));
  }

  guardarAjustes(marcaId: string, a: AjustesBiblioteca): Promise<AjustesBiblioteca> {
    return firstValueFrom(this.http.put<AjustesBiblioteca>(`/api/admin/marcas/${marcaId}/biblioteca/ajustes`, a));
  }

  private cuerpoJson(d: DatosMaterial) {
    return { tipo: d.tipo, nombre: d.nombre.trim(), descripcion: d.descripcion.trim() || null, palabras: d.palabras, enlaceUrl: d.enlaceUrl?.trim() };
  }

  private cuerpoArchivo(d: DatosMaterial): FormData {
    const f = new FormData();
    if (d.archivo) f.append('archivo', d.archivo);
    f.append('tipo', d.tipo);
    f.append('nombre', d.nombre.trim());
    f.append('descripcion', d.descripcion.trim());
    for (const p of d.palabras) f.append('palabras', p);
    return f;
  }
}
