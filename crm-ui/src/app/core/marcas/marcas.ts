import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/**
 * Marcas y cuentas de Meta: `/api/admin/marcas` y `/api/admin/cuentas-meta` (specs/029, fase 1).
 *
 * Una marca nunca se elimina: se archiva. Las cuentas se cargan solas del portafolio de Meta y llegan «Sin asignar».
 * Ninguna respuesta lleva el token del portafolio.
 */

export interface Marca {
  id: string;
  nombre: string;
  slug: string;
  iniciales: string;
  color: string;
  archivada: boolean;
  archivadaEn?: string | null;
  /** Cuentas de Meta asignadas a la marca. */
  cuentas: number;
  /** Eventos (activos y archivados) que organiza (spec 029, fase 2). Ausente en un CRM sin la fase 2. */
  eventos?: number;
  /** Cómo habla la marca (≤2000). Es lo que el agente de sus números toma como voz. */
  voz?: string | null;
  /** Si la marca tiene logo subido: se pide en `urlLogo(id)`. */
  tieneLogo?: boolean;
  /** Spec 044: si el bot pide testimonios a quienes cuentan un cambio (nace apagado) y los minutos del publicador de grupos (30 y 60). */
  pedirTestimonios?: boolean;
  minutosRecordatorio?: number;
  minutosAviso?: number;
}

/** Los registros de una marca por la cuenta de Meta que trajo a la gente (spec 029, reglas 16 y 17). */
export interface AtribucionMarca {
  marcaId: string;
  marca: string;
  totalRegistros: number;
  /** Registros sin cuenta registrada: el enlace general o un registro directo. */
  sinCuenta: number;
  porCuenta: { cuentaId: string; red: string; usuario: string; marcaId: string | null; marca: string | null; deOtraMarca: boolean; registros: number }[];
  porMarca: { marcaId: string | null; marca: string; esLaOrganizadora: boolean; registros: number }[];
}

export interface MarcaEntrada {
  nombre: string;
  iniciales?: string;
  color?: string;
  voz?: string | null;
}

export const LIMITE_VOZ = 2000;
export const LIMITE_LOGO_BYTES = 5 * 1024 * 1024;
export const TIPOS_LOGO = ['image/png', 'image/jpeg'] as const;

/** Lo que impide subir un logo, antes de molestar al servidor. */
export function errorDeLogo(archivo: Pick<File, 'type' | 'size'>): string | null {
  if (!(TIPOS_LOGO as readonly string[]).includes(archivo.type)) return 'El logo debe ser PNG o JPG.';
  if (archivo.size > LIMITE_LOGO_BYTES) return 'El logo pesa más de 5 MB.';
  return null;
}

export type TipoCuenta = 'facebook' | 'instagram' | 'whatsapp' | 'anuncios';

export interface CuentaMeta {
  tipo: TipoCuenta;
  id: string;
  idExterno?: string | null;
  nombre: string;
  usuario?: string | null;
  marcaId?: string | null;
  marcaNombre?: string | null;
  sinAsignar: boolean;
  estado: string;
  compartida: boolean;
  dueno?: string | null;
}

export interface BordeMeta {
  borde: string;
  ruta: string;
  estado: 'COMPLETA' | 'PERMISO_FALTANTE' | 'LIMITE' | 'EN_ESPERA' | 'CLAVE_INVALIDA' | 'ERROR';
  permisoFaltante?: string | null;
  esperaHasta?: string | null;
  mensaje?: string | null;
  encontrados: number;
}

export interface SincronizacionMeta {
  en: string;
  nuevas: number;
  porReconectar: number;
  bordes: BordeMeta[];
  permisosFaltantes: string[];
  numerosSinConectar: { nombre: string; numero: string }[];
  botDisponible: boolean;
}

export interface CuentasMeta {
  sincronizacionHabilitada: boolean;
  whatsappDisponible: boolean;
  cuentas: CuentaMeta[];
  ultimaSincronizacion?: SincronizacionMeta | null;
  permisosFaltantes: string[];
}

@Injectable({ providedIn: 'root' })
export class MarcasApi {
  private readonly http = inject(HttpClient);

  listar(): Promise<Marca[]> {
    return firstValueFrom(this.http.get<Marca[]>('/api/admin/marcas'));
  }

  detalle(id: string): Promise<Marca> {
    return firstValueFrom(this.http.get<Marca>(`/api/admin/marcas/${id}`));
  }

  crear(marca: MarcaEntrada): Promise<Marca> {
    return firstValueFrom(this.http.post<Marca>('/api/admin/marcas', marca));
  }

  editar(id: string, marca: MarcaEntrada): Promise<Marca> {
    return firstValueFrom(this.http.put<Marca>(`/api/admin/marcas/${id}`, marca));
  }

  archivar(id: string): Promise<Marca> {
    return firstValueFrom(this.http.post<Marca>(`/api/admin/marcas/${id}/archivar`, {}));
  }

  restaurar(id: string): Promise<Marca> {
    return firstValueFrom(this.http.post<Marca>(`/api/admin/marcas/${id}/restaurar`, {}));
  }

  /** Sube o reemplaza el logo (PNG o JPG, hasta 5 MB). Devuelve la marca ya con `tieneLogo`. */
  subirLogo(id: string, archivo: File): Promise<Marca> {
    const cuerpo = new FormData();
    cuerpo.append('archivo', archivo);
    return firstValueFrom(this.http.post<Marca>(`/api/admin/marcas/${id}/logo`, cuerpo));
  }

  quitarLogo(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`/api/admin/marcas/${id}/logo`));
  }

  /** Dirección de la imagen. `version` (p. ej. la revisión) evita que el navegador muestre el logo viejo. */
  urlLogo(id: string, version?: string | number): string {
    return `/api/admin/marcas/${id}/logo${version === undefined ? '' : `?v=${encodeURIComponent(String(version))}`}`;
  }

  atribucion(id: string, desde?: string, hasta?: string): Promise<AtribucionMarca> {
    const q = new URLSearchParams();
    if (desde) q.set('desde', desde);
    if (hasta) q.set('hasta', hasta);
    const texto = q.toString();
    return firstValueFrom(this.http.get<AtribucionMarca>(`/api/admin/marcas/${id}/atribucion${texto ? '?' + texto : ''}`));
  }

  cuentas(): Promise<CuentasMeta> {
    return firstValueFrom(this.http.get<CuentasMeta>('/api/admin/cuentas-meta'));
  }

  sincronizar(): Promise<SincronizacionMeta> {
    return firstValueFrom(this.http.post<SincronizacionMeta>('/api/admin/cuentas-meta/sincronizar', {}));
  }

  asignar(tipo: TipoCuenta, id: string, marcaId: string | null): Promise<void> {
    return firstValueFrom(this.http.put<void>(`/api/admin/cuentas-meta/${tipo}/${id}/marca`, { marcaId }));
  }
}

const TIPOS: Record<TipoCuenta, string> = {
  facebook: 'Página de Facebook',
  instagram: 'Instagram',
  whatsapp: 'WhatsApp',
  anuncios: 'Cuenta de anuncios',
};

export function etiquetaTipo(tipo: TipoCuenta): string {
  return TIPOS[tipo] ?? tipo;
}

const ESTADOS: Record<string, string> = {
  ACTIVA: 'Activa',
  PAUSADA: 'Pausada',
  LIMITADA: 'Limitada',
  REQUIERE_RECONEXION: 'Por reconectar',
  SIN_ACCESO: 'Sin acceso',
  CONECTADO: 'Conectado',
  POR_CONECTAR: 'Por conectar',
};

export function etiquetaEstado(estado: string): string {
  return ESTADOS[estado] ?? estado;
}

/** Una cuenta que perdió permisos o ya no aparece en Meta: la consola la marca en rojo. */
export function estadoConProblema(estado: string): boolean {
  return estado === 'REQUIERE_RECONEXION' || estado === 'SIN_ACCESO';
}

const PERMISOS: Record<string, string> = {
  business_management: 'ver el portafolio comercial y sus cuentas de WhatsApp',
  pages_show_list: 'ver las páginas de Facebook',
  pages_read_engagement: 'leer las páginas de Facebook',
  instagram_basic: 'ver las cuentas de Instagram',
  ads_read: 'ver las cuentas de anuncios',
};

/** «Falta el permiso ads_read (ver las cuentas de anuncios) en la app de Meta.» */
export function avisoDePermisos(permisos: string[]): string | null {
  if (!permisos.length) return null;
  const lista = permisos.map((p) => (PERMISOS[p] ? `${p} (${PERMISOS[p]})` : p));
  const cierre = 'Pídelo en la revisión de la app; mientras tanto, esas cuentas se cargan a mano desde Redes.';
  return permisos.length === 1
    ? `Falta el permiso ${lista[0]} en la app de Meta. ${cierre}`
    : `Faltan los permisos ${lista.join(', ')} en la app de Meta. ${cierre.replace('Pídelo', 'Pídelos')}`;
}

const POR_CODIGO: Record<string, string> = {
  archivo_invalido: 'Ese archivo no sirve: sube una imagen PNG o JPG de hasta 5 MB.',
  marca_archivada: 'La marca está archivada: restáurala para cambiarla.',
};

/** El texto de un error del CRM, en llano: usa el `message` del rechazo y, si no hay, uno general. */
export function mensajeDeError(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    const cuerpo = e.error as { message?: unknown; detail?: unknown } | null;
    const codigo = (e.error as { code?: unknown } | null)?.code;
    if (typeof codigo === 'string' && POR_CODIGO[codigo]) return POR_CODIGO[codigo];
    if (typeof cuerpo?.message === 'string' && cuerpo.message) return cuerpo.message;
    if (typeof cuerpo?.detail === 'string' && cuerpo.detail) return cuerpo.detail;
    if (e.status === 404) return 'Las marcas no están encendidas en este servidor.';
  }
  return 'No se pudo completar. Revisa la conexión y vuelve a intentarlo.';
}
