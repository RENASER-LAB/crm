import { HttpClient, HttpErrorResponse, HttpHeaders, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import type { Alta, AltaCreada, Borrador, Pieza, Preparacion } from '../api/models';
import { nombreDeDescarga } from '../../shared/descarga';

export type { Alta, AltaCreada, Borrador, Pieza, Preparacion };

/**
 * Campañas de un evento, sus variantes (una landing cada una) y las versiones del HTML:
 * `/api/admin/eventos/{id}/campanas`, `/api/admin/campanas`, `/api/admin/variantes` y
 * `/api/admin/hallazgos`. El contrato es `specs/001-campanas-landing-html/contracts/campanas-api.yaml`.
 *
 * Evento → Campaña (opcionalmente atada a un día) → Variante («Hero negro», «Verde») → Versión
 * (cada HTML subido, inmutable). Una versión se revisa contra el evento, una persona resuelve o
 * descarta lo que no cuadra, confirma a qué día va cada opción del selector y la aprueba. El CRM
 * entrega entonces el **HTML final**: el de diseño con el registro ya conectado.
 *
 * Todo va detrás de la clave del panel (la pone el interceptor): la vista previa y el HTML final se
 * piden con `HttpClient` y nunca con un enlace directo.
 */

export type EstadoCampana = 'ACTIVA' | 'ARCHIVADA';
export type EstadoRevision = 'EN_CURSO' | 'SIN_HALLAZGOS' | 'CON_HALLAZGOS' | 'NO_DISPONIBLE' | 'DESACTUALIZADA';
export type Severidad = 'BLOQUEANTE' | 'AVISO';
export type EstadoHallazgo = 'ABIERTO' | 'DESCARTADO' | 'RESUELTO';
export type MotivoBloqueo =
  | 'SIN_VERSION'
  | 'REVISION_EN_CURSO'
  | 'REVISION_DESACTUALIZADA'
  | 'HALLAZGOS_ABIERTOS'
  | 'MAPEO_INCOMPLETO'
  | 'FALTA_CONFIRMACION_MANUAL'
  | 'ARCHIVADA'
  | 'MEDICION_PENDIENTE'
  | 'DIRECCION_PENDIENTE'
  | 'DOMINIO_NO_HABILITADO';

// ------------------------------------------------------------------ los seis pasos (spec 033)

export type EstadoPasos = 'ARCHIVADA' | 'PREPARANDO' | 'APROBADA' | 'PUBLICADA';
export type ClavePaso = 'PAGINA' | 'REVISION' | 'MEDICION' | 'DIRECCION' | 'APROBAR' | 'COMPROBAR';
export type EstadoPaso = 'HECHO' | 'ACTUAL' | 'BLOQUEADO';
export type ClaveComprobacion = 'ABRIO' | 'META' | 'PRUEBA';

export interface PasoLanding {
  n: number;
  clave: ClavePaso;
  /** «Página», «Revisión», «Medición», «Dirección» (subida) o «Link» (generador), «Aprobar», «Comprobar». */
  titulo: string;
  estado: EstadoPaso;
  /** Lo hecho dice qué se hizo; lo bloqueado, «Después del paso N». */
  nota: string;
}

export interface DireccionLanding {
  /** `OTRA_WEB`: la página vive en Systeme.io; `LINK_DEL_CRM`: la sirve el CRM en su link. */
  modo: 'OTRA_WEB' | 'LINK_DEL_CRM' | null;
  direccion: string | null;
  dominio: string | null;
  /** Si el dominio está en `renaser.cors.origenes`; `null` si no hay dominio. */
  habilitado: boolean | null;
  link: string | null;
}

export interface Comprobacion {
  clave: ClaveComprobacion;
  ok: boolean;
  titulo: string;
  detalle: string;
}

/** `GET /api/admin/variantes/{id}/pasos`: en qué paso va la landing, decidido en el servidor. */
export interface Pasos {
  varianteId: string;
  origen: 'SUBIDA' | 'GENERADOR' | null;
  estado: EstadoPasos;
  /** «Paso 4 de 6», «Aprobada · falta comprobar», «Publicada» o «Archivada». */
  etiqueta: string;
  pasoActual: number;
  pasos: PasoLanding[];
  direccion: DireccionLanding;
  comprobaciones: Comprobacion[];
  publicadaAntes: boolean;
  publicadaEn: string | null;
  aprobadaEn: string | null;
}

/** El enlace de «Abrir la página para probar»: la dirección con la marca de prueba, válido 24 horas. */
export interface EnlacePrueba {
  url: string;
  venceEn: string;
}

export interface VarianteResumen {
  id: string;
  nombre: string;
  codigo: string;
  estado: EstadoCampana;
  /** Estado derivado para la consola (tabla de `data-model.md`). */
  etiqueta: string;
  versionVigente: number | null;
  versionAprobada: number | null;
  hallazgosAbiertos: number;
  saludoWa: string | null;
  /** Su «Ruta URL» (V43), ya normalizada. */
  rutaUrl?: string | null;
  /** `https://<subdominio de landings>/<ruta>`: el link de los anuncios, si hay ruta y subdominio. */
  enlacePropio?: string | null;
  /** La cuenta de Meta desde la que se anuncia esta landing y su marca, que puede ser otra que la del evento (spec 029). */
  cuenta?: { id: string; red: string; usuario: string; marcaId: string | null; marca: string | null } | null;
}

/**
 * Un día de una campaña: su fecha, su horario y su sede. Vive en el evento (es un `DiaEvento`) pero
 * lo crea y lo edita la campaña. Sede vacía = vale el lugar por defecto del evento.
 */
export interface DiaCampana {
  id: string;
  fecha: string;
  inicio: string;
  fin: string;
  sede: string | null;
  direccion: string | null;
  mapsUrl: string | null;
  /** Enlace de la sesión en línea (spec 039): es del día, como la sede; solo Virtual o Mixta. */
  enlaceVirtual?: string | null;
  /** Nombres de las otras campañas que usan este mismo día (el enlace y la sede son del día). */
  compartidoCon?: string[];
  inscritos: number;
}

/** Un día tal como se manda al guardar: con `id` se actualiza, sin `id` se crea. */
export interface DiaCampanaGuardar {
  id?: string;
  fecha: string;
  inicio: string;
  fin: string;
  sede?: string | null;
  direccion?: string | null;
  mapsUrl?: string | null;
  /** Solo viaja con Virtual o Mixta; vacío (`null`) lo borra. */
  enlaceVirtual?: string | null;
}

export type Modalidad = 'PRESENCIAL' | 'VIRTUAL' | 'MIXTA';
export type Acceso = 'GRATIS' | 'PAGO';
/** Cómo se cobra una campaña de pago (specs/018): un enlace de afuera, o cada persona su orden del CRM. */
export type ModoCobro = 'ENLACE_EXTERNO' | 'CRM';

/**
 * Cuándo, dónde y cuánto de una campaña (V37, specs/011): se escribe una vez en la campaña y de ahí lo leen sus
 * landings, su flyer y el bot. Opcional porque un backend de antes no lo manda.
 */
export interface CondicionesCampana {
  ciudad?: string | null;
  cupos?: number | null;
  modalidad?: Modalidad;
  acceso?: Acceso;
  precio?: number | null;
  moneda?: string | null;
  enlacePago?: string | null;
  modoCobro?: ModoCobro;
  /** Al confirmarse el pago, la persona queda como cliente de la marca (spec 040, C8). Ausente: el CRM decide por defecto. */
  marcarClienteAlPagar?: boolean;
  comoLlegar?: string | null;
  /** Solo si cambia para esta campaña; `null` = el del evento. */
  quienDirige?: string | null;
  /** `"HH:mm"`; `null` = 30 min antes del inicio. */
  horaRegistro?: string | null;
}

export interface Campana extends CondicionesCampana {
  id: string;
  eventoId: string;
  /** Concurrencia optimista: se manda como `expectedVersion` al guardar. */
  version?: number;
  /** De antes de que las campañas tuvieran fechas propias: un día del evento. */
  diaEventoId: string | null;
  /** Sus fechas, cada una con su horario y su sede. Opcional: un backend viejo no lo manda. */
  dias?: DiaCampana[];
  nombre: string;
  codigo: string;
  estado: EstadoCampana;
  /**
   * Si es `false`, el bot no inscribe en este evento por el chat: «Inscribirme» contesta que por ahí no
   * hay inscripción abierta y pide el nombre (`SIN_INSCRIPCION` de `conversation-service`).
   */
  inscripcionWhatsappDelEvento: boolean;
  saludoWa: string | null;
  variantes: VarianteResumen[];
}

/**
 * Cuerpo de crear/editar. Al editar, los `dias` con `id` se actualizan, los que no tienen se crean
 * y los que faltan se quitan (409 si tienen inscritos). Sin `dias`, no se tocan.
 */
export interface CampanaGuardar {
  nombre: string;
  diaEventoId?: string | null;
  saludoWa?: string | null;
  dias?: DiaCampanaGuardar[];
}

/** `PUT /api/admin/campanas/{id}` desde la spec 011: lo de siempre, los datos nuevos y la versión leída. */
export interface CampanaEditar extends CampanaGuardar, CondicionesCampana {
  expectedVersion: number;
}

export interface VersionHtml {
  numero: number;
  bytes: number;
  sha256: string;
  subidoPor: string;
  subidoEn: string;
  /** Un sitio del generador de landings (specs/010) y no un HTML suelto. */
  sitio?: boolean;
  /** Solo si es sitio: dónde se ve esa versión sin registrar a nadie. */
  url?: string | null;
}

export interface Hallazgo {
  id: string;
  tipo: string;
  severidad: Severidad;
  origen: 'DETERMINISTA' | 'IA';
  fragmento: string;
  esperado: string;
  sugerencia: string;
  estado: EstadoHallazgo;
  motivoDescarte: string | null;
  /** Se arregla cambiando el texto del fragmento (botón «Arreglar»). Ausente en un CRM anterior. */
  arreglable?: boolean;
  /** Textos listos para el arreglo, p. ej. uno por día del evento. Vacío: se escribe a mano. */
  propuestas?: PropuestaArreglo[];
}

export interface PropuestaArreglo {
  texto: string;
  /** Para qué es: «Miércoles 30/09», o «Sugerencia». */
  etiqueta: string;
}

export interface ResultadoArreglo {
  /** La versión que quedó vigente: la nueva, o la misma si nada se encontró en el HTML. */
  version: number;
  sinCambios: boolean;
  aplicados: string[];
  /** Hallazgos cuyo texto no está tal cual en el HTML (p. ej. partido por etiquetas). */
  noEncontrados: string[];
}

export interface Revision {
  estado: EstadoRevision;
  version: number;
  motor: string;
  error: string | null;
  hallazgos: Hallazgo[];
}

export interface OpcionMapeo {
  etiqueta: string;
  diaEventoId: string | null;
  confirmado: boolean;
  confianza: number | null;
}

export interface DiaEventoCampana {
  id: string;
  fecha: string;
  inicio: string;
}

export interface VarianteDetalle extends VarianteResumen {
  campanaId: string;
  /** Su enlace en el dominio del CRM (`/l/<código>/`); vale siempre, aunque tenga «Ruta URL». */
  enlace?: string;
  /** El dominio donde se abre su ruta (`eventos.escuelarenaser.com`): el elegido o el principal; sin configurar, no viene. */
  dominioLandings?: string | null;
  /** Los dominios conectados que puede elegir, el principal primero. */
  dominiosLandings?: string[];
  sinCambios?: boolean;
  endpointRegistro?: string;
  versiones: VersionHtml[];
  revision: Revision | null;
  /** Las opciones del `<select id="session">` de la versión vigente. */
  opciones: string[];
  mapeo: OpcionMapeo[];
  diasEvento: DiaEventoCampana[];
  /** La sección «Medición en Meta y en el CRM» (specs/025). Ausente en un CRM anterior. */
  medicion?: Medicion | null;
}

/** «Cuándo cuenta» una etapa: no disponible (con el motivo) si la página no lo puede cumplir. */
export interface OpcionDisparador {
  valor: string;
  etiqueta: string;
  disponible: boolean;
  motivo?: string | null;
}

/** Una etapa con el nombre que tendrá en Meta y si ya tiene datos (para avisar al cambiarle el nombre). */
export interface EtapaMedicion {
  nombre: string;
  disparador: string;
  orden: number;
  evento: string;
  conDatos?: boolean;
}

/** Dónde está publicada la landing, según la última visita que llegó con «entró». */
export interface PublicadaEn {
  dominio: string;
  ruta: string;
  pixeles: string[];
  ultimaVisita: string;
}

/** Lo que informó el generador al publicar (specs/025): no se edita en el CRM. */
export interface MedicionGenerador {
  pixelId?: string | null;
  modo: 'real' | 'prueba';
  prefijo?: string | null;
  etapas: EtapaMedicion[];
}

/** La medición de una landing (specs/025). */
export interface Medicion {
  tipo: 'SUBIDA' | 'GENERADOR';
  /** Subida: ya tiene medición guardada (si no, lo que se ve es lo propuesto). Generador: informó su Pixel al publicar. */
  configurada: boolean;
  pixelesDelHtml: string[];
  eventosEstandar: string[];
  pixelId?: string | null;
  /** El Pixel viene en la página y queda fijo. */
  pixelDelHtml: boolean;
  pixelNombre?: string | null;
  prefijo?: string | null;
  etapas: EtapaMedicion[];
  disparadores: OpcionDisparador[];
  secciones: { id: string; titulo?: string | null }[];
  enlaces?: { whatsapp: number; pago: number; registro: number } | null;
  publicada?: PublicadaEn | null;
  revision?: number | null;
  version?: number | null;
  generador?: MedicionGenerador | null;
}

export interface MedicionGuardar {
  pixelId: string | null;
  prefijo: string;
  etapas: { nombre: string; disparador: string }[];
}

/** Los Pixel que ve la cuenta de Meta del CRM. `estado`: OK o el motivo (SIN_TOKEN, SIN_ACCESO, NO_RESPONDE). */
export interface PixelesMeta {
  estado: string;
  pixeles: { id: string; nombre?: string | null }[];
}

export interface Aprobacion {
  varianteId: string;
  version: number;
  endpointRegistro: string;
  /** null si es un sitio del generador: no se descarga, se publica. */
  descarga: string | null;
  corsRecordatorio: string | null;
  /** Solo si es un sitio del generador (specs/010): /l/<código>/, el link para los anuncios. */
  urlPublica?: string | null;
}

export interface Embudo {
  registros: number;
  pidioEntrada: number;
  confirmados: number;
  asistieron: number;
}

export interface EmbudoCampana {
  total: Embudo;
  porVariante: (Embudo & { varianteId: string; nombre: string })[];
  bot?: { entradas: number; inscritosPorChat: number };
}

/** Una etapa del recorrido en la landing y cuántas visitas llegaron (specs/010, etapas del embudo del kit). */
export interface EtapaContada {
  evento: string;
  nombre: string;
  orden: number;
  disparador: string;
  personas: number;
  /** Cuántas veces la registró Meta (specs/025). Ausente: Meta no la informó o no se compara. */
  meta?: number | null;
  /**
   * Solo en el total de la campaña, si junta etapas del mismo nombre de varias landings: sus nombres en Meta
   * (`evento` es el primero).
   */
  eventos?: string[] | null;
  /** Solo en el total: ninguna landing de esta etapa tiene visitas en el CRM (solo la midió Meta); su 0 no es una caída. */
  sinVisitas?: boolean | null;
  /**
   * Solo en el total (QA F-06): las visitas en el CRM de las landings de la fila que se comparan con Meta (Pixel leído,
   * sin modo de prueba ni publicada antes de guardar su Pixel), la base de «Meta recibió N %». Ausente: ninguna se compara.
   */
  personasComparables?: number | null;
  /**
   * Solo en el total (QA F-05): la fila no se compara con la anterior (no la configuran las mismas landings con visitas o
   * su orden se contradice entre landings). No muestra caída ni puede ser «Aquí se va más gente».
   */
  sinCaida?: boolean | null;
}

export interface TramoRecorrido {
  visitas: number;
  etapas: EtapaContada[];
}

/**
 * Cómo se compara una landing con Meta (specs/025): OK, SIN_MEDICION, SIN_PIXEL, PRUEBA (del generador en modo de
 * prueba), ANTES (del generador, publicada antes de guardar su Pixel) o el de la lectura de su Pixel
 * (SIN_LEER, SIN_TOKEN, SIN_ACCESO, NO_RESPONDE).
 */
export interface MetaVariante {
  tipo: 'SUBIDA' | 'GENERADOR';
  estado: string;
  pixelId?: string | null;
  pixelNombre?: string | null;
}

/** La franja de Meta de la campaña: el estado (el peor de sus Pixel), cuándo se actualizó y desde cuándo hay datos. */
export interface MetaCampana {
  estado: string;
  pixelNombre?: string | null;
  actualizadoEn?: string | null;
  intentadoEn?: string | null;
  desde?: string | null;
  proximaLectura?: string | null;
  cadaMinutos: number;
  pixeles: { id: string; nombre?: string | null; estado: string; actualizadoEn?: string | null; desde?: string | null }[];
}

export interface RecorridoCampana extends TramoRecorrido {
  porVariante: (TramoRecorrido & {
    varianteId: string;
    nombre: string;
    versionAprobada: number | null;
    porVersion: (TramoRecorrido & { version: number })[];
    meta?: MetaVariante | null;
  })[];
  /** Lo que registró Meta (specs/025). Ausente en un CRM anterior. */
  meta?: MetaCampana | null;
}

/** Resultado de subir un HTML: versión nueva o «ese ya es el vigente». */
export interface Subida {
  sinCambios: boolean;
  detalle: VarianteDetalle | null;
}

/** Un 409 de aprobar trae la lista de lo que falta. */
export class AprobacionBloqueada extends Error {
  constructor(readonly motivos: MotivoBloqueo[]) {
    super('aprobación bloqueada');
  }
}

export const TAMANO_MAXIMO = 5 * 1024 * 1024;

/** Lo que no vale de un formulario, campo por campo (422 `campos`): `campana.ciudad` → «Escribe la ciudad…». */
export class CamposInvalidos extends Error {
  constructor(
    readonly campos: Record<string, string>,
    mensaje: string,
  ) {
    super(mensaje);
  }
}

/** Un 409 con su código (`version_obsoleta`, `dia_ocupado`, `faltan_piezas`…) y un mensaje que se enseña tal cual. */
export class Conflicto extends Error {
  constructor(
    readonly codigo: string,
    mensaje: string,
    readonly pendientes: string[] = [],
  ) {
    super(mensaje);
  }
}

/** Una clave para `Idempotency-Key`: la misma en los reintentos de una misma acción. */
export function nuevaClave(): string {
  return crypto.randomUUID();
}

function conClave(clave: string): { headers: HttpHeaders } {
  return { headers: new HttpHeaders({ 'Idempotency-Key': clave }) };
}

/** Traduce el 422 con `campos` y el 409 con `codigo` a errores que la pantalla entiende; lo demás, tal cual. */
export function traducirError(e: unknown): unknown {
  if (!(e instanceof HttpErrorResponse)) return e;
  let cuerpo: unknown = e.error;
  if (typeof cuerpo === 'string') {
    try {
      cuerpo = JSON.parse(cuerpo);
    } catch {
      cuerpo = null;
    }
  }
  const c = (cuerpo ?? {}) as { detail?: unknown; campos?: unknown; codigo?: unknown; pendientes?: unknown };
  const detalle = typeof c.detail === 'string' ? c.detail : '';
  if (e.status === 422 && c.campos && typeof c.campos === 'object') {
    return new CamposInvalidos(c.campos as Record<string, string>, detalle || 'Revisa los campos marcados.');
  }
  if (e.status === 409 && typeof c.codigo === 'string') {
    const pendientes = Array.isArray(c.pendientes) ? c.pendientes.filter((x): x is string => typeof x === 'string') : [];
    return new Conflicto(c.codigo, detalle || 'Ese cambio choca con otro.', pendientes);
  }
  return e;
}

async function traducido<T>(p: Promise<T>): Promise<T> {
  try {
    return await p;
  } catch (e) {
    throw traducirError(e);
  }
}

@Injectable({ providedIn: 'root' })
export class CampanasApi {
  private readonly http = inject(HttpClient);

  // ------------------------------------------------------------------ campañas

  listar(eventoId: string): Promise<Campana[]> {
    return firstValueFrom(this.http.get<Campana[]>(`/api/admin/eventos/${eventoId}/campanas`));
  }

  crear(eventoId: string, c: CampanaGuardar): Promise<Campana> {
    return firstValueFrom(this.http.post<Campana>(`/api/admin/eventos/${eventoId}/campanas`, c));
  }

  campana(id: string): Promise<Campana> {
    return firstValueFrom(this.http.get<Campana>(`/api/admin/campanas/${id}`));
  }

  /** Con `expectedVersion`: 409 `version_obsoleta` (`Conflicto`) si otra persona guardó antes. */
  editar(id: string, c: CampanaEditar): Promise<Campana> {
    return traducido(firstValueFrom(this.http.put<Campana>(`/api/admin/campanas/${id}`, c)));
  }

  // ------------------------------------------------------------------ alta y lista para publicar (specs/011)

  /**
   * Evento (o uno que ya existe) + campaña + primera landing en un paso. La misma `clave` en un reintento
   * devuelve lo ya creado; 422 → `CamposInvalidos`, 409 → `Conflicto`.
   */
  alta(cuerpo: Alta, clave: string): Promise<AltaCreada> {
    return traducido(firstValueFrom(this.http.post<AltaCreada>('/api/admin/altas', cuerpo, conClave(clave))));
  }

  preparacion(campanaId: string): Promise<Preparacion> {
    return firstValueFrom(this.http.get<Preparacion>(`/api/admin/campanas/${campanaId}/preparacion`));
  }

  /** «Aprobar y publicar» (`true`) o «No publicar todavía» (`false`). 409 `faltan_piezas` → `Conflicto`. */
  publicar(campanaId: string, publicarAhora: boolean, clave: string): Promise<Preparacion> {
    return traducido(
      firstValueFrom(
        this.http.post<Preparacion>(`/api/admin/campanas/${campanaId}/publicar`, { publicarAhora }, conClave(clave)),
      ),
    );
  }

  reintentarBorrador(campanaId: string, borradorId: string): Promise<Borrador> {
    return traducido(
      firstValueFrom(this.http.post<Borrador>(`/api/admin/campanas/${campanaId}/borradores/${borradorId}/reintentar`, null)),
    );
  }

  archivar(id: string): Promise<void> {
    return firstValueFrom(this.http.post<void>(`/api/admin/campanas/${id}/archivar`, null));
  }

  embudo(id: string): Promise<EmbudoCampana> {
    return firstValueFrom(this.http.get<EmbudoCampana>(`/api/admin/campanas/${id}/embudo`));
  }

  /** Hasta dónde llega la gente en las landings del generador de la campaña, antes de registrarse. */
  /** «Actualizar ahora» (specs/025): lee de Meta los Pixel de la campaña y devuelve el recorrido con sus cifras. */
  actualizarMeta(id: string): Promise<RecorridoCampana> {
    return firstValueFrom(this.http.post<RecorridoCampana>(`/api/admin/campanas/${id}/meta/actualizar`, null));
  }

  /** Guarda la medición de una landing subida; 422 con cada campo en llano (CamposInvalidos). */
  guardarMedicion(id: string, m: MedicionGuardar): Promise<VarianteDetalle> {
    return traducido(firstValueFrom(this.http.put<VarianteDetalle>(`/api/admin/variantes/${id}/medicion`, m)));
  }

  /** Los Pixel que ve la cuenta de Meta del CRM, para el selector. */
  pixelesMeta(): Promise<PixelesMeta> {
    return firstValueFrom(this.http.get<PixelesMeta>('/api/admin/meta/pixeles'));
  }

  recorrido(id: string): Promise<RecorridoCampana> {
    return firstValueFrom(this.http.get<RecorridoCampana>(`/api/admin/campanas/${id}/recorrido`));
  }

  // ------------------------------------------------------------------ variantes

  /**
   * «Otra landing para otro anuncio»: el nombre es opcional («Landing N») y, si no se dice lo contrario, la IA
   * prepara su borrador. La misma `clave` en un reintento devuelve la misma landing.
   */
  crearVariante(
    campanaId: string,
    v: { nombre?: string | null; saludoWa?: string | null; prepararConIA?: boolean; redCuentaId?: string | null },
    clave: string = nuevaClave(),
  ): Promise<VarianteDetalle> {
    return traducido(
      firstValueFrom(
        this.http.post<VarianteDetalle>(
          `/api/admin/campanas/${campanaId}/variantes`,
          { prepararConIA: false, ...v },
          conClave(clave),
        ),
      ),
    );
  }

  variante(id: string): Promise<VarianteDetalle> {
    return firstValueFrom(this.http.get<VarianteDetalle>(`/api/admin/variantes/${id}`));
  }

  /** Al guardar la frase puede volver `avisos` (choca con otra campaña); un backend viejo responde vacío. */
  editarVariante(id: string, v: { nombre?: string; saludoWa?: string | null }): Promise<{ avisos?: string[] } | null | void> {
    return firstValueFrom(this.http.put<{ avisos?: string[] } | null>(`/api/admin/variantes/${id}`, v));
  }

  /** «Ruta URL» de la landing: el CRM la normaliza. Vacía la quita. 409 `ruta_ocupada` si es de otra landing. */
  /** `dominio`: uno de `dominiosLandings`; sin él, conserva el que tenía (o el principal). */
  fijarRutaUrl(id: string, rutaUrl: string | null, dominio?: string | null): Promise<VarianteDetalle> {
    const cuerpo = dominio ? { rutaUrl, dominio } : { rutaUrl };
    return traducido(firstValueFrom(this.http.put<VarianteDetalle>(`/api/admin/variantes/${id}/ruta-url`, cuerpo)));
  }

  /** Los seis pasos de la landing (spec 033). Un backend sin pasos responde 404: la pantalla sigue como antes. */
  pasos(id: string): Promise<Pasos> {
    return firstValueFrom(this.http.get<Pasos>(`/api/admin/variantes/${id}/pasos`));
  }

  /** Paso 4 de una subida: la dirección completa en Systeme.io. `null` la quita. 422 si no es una https válida. */
  fijarDireccion(id: string, direccion: string | null): Promise<Pasos> {
    return firstValueFrom(this.http.put<Pasos>(`/api/admin/variantes/${id}/direccion`, { direccion }));
  }

  /** Paso 6: la dirección con la marca de prueba (24 h). 409 si la landing no está aprobada. */
  enlacePrueba(id: string): Promise<EnlacePrueba> {
    return firstValueFrom(this.http.post<EnlacePrueba>(`/api/admin/variantes/${id}/pasos/enlace-prueba`, null));
  }

  /** Paso 6: «Ya lo vi en Meta». Idempotente. */
  marcarMetaVisto(id: string): Promise<Pasos> {
    return firstValueFrom(this.http.post<Pasos>(`/api/admin/variantes/${id}/pasos/meta-visto`, null));
  }

  /** Paso 6 de un link del CRM: el CRM abre el link. 409 «No pudimos abrir el link…» si no respondió. */
  comprobarLink(id: string): Promise<Pasos> {
    return firstValueFrom(this.http.post<Pasos>(`/api/admin/variantes/${id}/pasos/comprobar-link`, null));
  }

  archivarVariante(id: string): Promise<void> {
    return firstValueFrom(this.http.post<void>(`/api/admin/variantes/${id}/archivar`, null));
  }

  duplicar(id: string, destino: { campanaId: string; nombre: string }): Promise<VarianteDetalle> {
    return firstValueFrom(this.http.post<VarianteDetalle>(`/api/admin/variantes/${id}/duplicar`, destino));
  }

  /** 201: versión nueva. 200: el mismo HTML que el vigente (`sinCambios`). */
  async subirVersion(id: string, archivo: File): Promise<Subida> {
    const cuerpo = new FormData();
    cuerpo.append('archivo', archivo, archivo.name);
    const r = await firstValueFrom(
      this.http.post<VarianteDetalle | null>(`/api/admin/variantes/${id}/versiones`, cuerpo, { observe: 'response' }),
    );
    const detalle = r.body && typeof r.body === 'object' && 'id' in r.body ? r.body : null;
    return { sinCambios: r.status === 200 || !!r.body?.sinCambios, detalle };
  }

  /**
   * El HTML montado en modo vista previa. Llega como `text/plain` a propósito: nunca se pinta en el
   * origen de la consola, solo dentro del iframe aislado.
   */
  vistaPrevia(id: string, numero: number): Promise<string> {
    return firstValueFrom(this.http.get(`/api/admin/variantes/${id}/versiones/${numero}/vista-previa`, { responseType: 'text' }));
  }

  relanzarRevision(id: string): Promise<void> {
    return firstValueFrom(this.http.post<void>(`/api/admin/variantes/${id}/revisiones`, null));
  }

  /** Cambia en el HTML el texto de cada hallazgo y sube el resultado como versión nueva. */
  arreglar(varianteId: string, cambios: { hallazgoId: string; por: string }[]): Promise<{ resultado: ResultadoArreglo }> {
    return firstValueFrom(
      this.http.post<{ resultado: ResultadoArreglo }>(`/api/admin/variantes/${varianteId}/arreglos`, { cambios }),
    );
  }

  descartarHallazgo(id: string, motivo: string): Promise<void> {
    return firstValueFrom(this.http.post<void>(`/api/admin/hallazgos/${id}/descartar`, { motivo }));
  }

  guardarMapeo(id: string, opciones: OpcionMapeo[]): Promise<void> {
    return firstValueFrom(this.http.put<void>(`/api/admin/variantes/${id}/mapeo`, { opciones }));
  }

  /** Lanza `AprobacionBloqueada` con los motivos si el servidor responde 409. */
  async aprobar(id: string, confirmoRevisionManual: boolean): Promise<Aprobacion> {
    try {
      return await firstValueFrom(this.http.post<Aprobacion>(`/api/admin/variantes/${id}/aprobar`, { confirmoRevisionManual }));
    } catch (e) {
      const motivos = motivosDe409(e);
      if (motivos) throw new AprobacionBloqueada(motivos);
      throw e;
    }
  }

  /**
   * El HTML final de la versión aprobada, con el nombre que manda el servidor. Llega listo para pegar en el bloque de
   * código de Systeme.io (`?formato=fragmento`: sin `<!doctype>`, `<html>`, `<head>` ni `<body>`, que el bloque
   * rechaza con «El código no es válido»). La vista previa sigue siendo el documento completo.
   */
  async htmlFinal(id: string): Promise<{ blob: Blob; nombre: string }> {
    const r: HttpResponse<Blob> = await firstValueFrom(
      this.http.get(`/api/admin/variantes/${id}/html-final`, {
        params: { formato: 'fragmento' }, responseType: 'blob', observe: 'response',
      }),
    );
    const nombre = nombreDeDescarga(r.headers.get('Content-Disposition')) ?? `landing-${id}.html`;
    return { blob: r.body ?? new Blob([], { type: 'text/html' }), nombre };
  }
}

// ------------------------------------------------------------------ utilidades puras

export { nombreDeDescarga };

function motivosDe409(e: unknown): MotivoBloqueo[] | null {
  if (!(e instanceof HttpErrorResponse) || e.status !== 409) return null;
  let cuerpo: unknown = e.error;
  if (typeof cuerpo === 'string') {
    try {
      cuerpo = JSON.parse(cuerpo);
    } catch {
      cuerpo = null;
    }
  }
  const motivos = (cuerpo as { motivos?: unknown } | null)?.motivos;
  return Array.isArray(motivos) ? (motivos.filter((m) => typeof m === 'string') as MotivoBloqueo[]) : [];
}

/** Cada motivo del 409 dicho como lo entiende alguien de marketing, con lo que tiene que hacer. */
export const MOTIVOS_LLANOS: Record<MotivoBloqueo, string> = {
  SIN_VERSION: 'Todavía no se subió ninguna página a esta landing.',
  REVISION_EN_CURSO: 'La revisión sigue en marcha. Espera unos segundos a que termine.',
  REVISION_DESACTUALIZADA:
    'Las fechas, horas o la sede del evento cambiaron después de revisar. Pulsa «Relanzar revisión».',
  HALLAZGOS_ABIERTOS:
    'Quedan incongruencias que bloquean. Sube la página corregida o descarta cada una explicando por qué.',
  MAPEO_INCOMPLETO: 'Falta confirmar a qué fecha va cada opción del formulario.',
  FALTA_CONFIRMACION_MANUAL:
    'La revisión con IA no estuvo disponible: marca «Revisé las fechas a mano» después de comprobarlas.',
  ARCHIVADA: 'La landing está archivada: no se puede aprobar.',
  MEDICION_PENDIENTE: 'Falta la medición: elige el Pixel y las etapas en el paso 3.',
  DIRECCION_PENDIENTE: 'Falta decir dónde va a estar la página (la dirección o el link del paso 4).',
  DOMINIO_NO_HABILITADO:
    'El dominio de la dirección todavía no puede inscribir. Pídele al equipo técnico que lo habilite.',
};

export function motivoLlano(m: string): string {
  return MOTIVOS_LLANOS[m as MotivoBloqueo] ?? `No se puede aprobar todavía (${m}).`;
}

/** Nombre de cada tipo de hallazgo para la consola. */
export const TIPOS_HALLAZGO: Record<string, string> = {
  DIA_SEMANA_INCORRECTO: 'El día de la semana no corresponde a la fecha',
  FECHA_FUERA_DEL_EVENTO: 'Una fecha que no es del evento',
  ANIO_INCORRECTO: 'El año no es el del evento',
  MES_INCORRECTO: 'El mes no es el del evento',
  HORA_DISTINTA: 'La hora no coincide con la del evento',
  SEDE_DISTINTA: 'La sede no coincide con la del evento',
  FORMULARIO_INCOMPLETO: 'Al formulario le falta un campo',
  DIA_DE_CAMPANA_AUSENTE: 'La landing no menciona el día de su campaña',
  OFRECE_OTROS_DIAS: 'El selector ofrece otros días del evento',
  CONTACTO_EN_IMAGEN: 'La imagen lleva un teléfono, un enlace o un QR',
  OTRO: 'Otra incongruencia',
};

export function tipoLegible(tipo: string): string {
  return TIPOS_HALLAZGO[tipo] ?? tipo;
}

export const ESTADOS_REVISION: Record<EstadoRevision, string> = {
  EN_CURSO: 'Revisando…',
  SIN_HALLAZGOS: 'Sin incongruencias',
  CON_HALLAZGOS: 'Con hallazgos',
  NO_DISPONIBLE: 'Revisión sin IA',
  DESACTUALIZADA: 'Revisión desactualizada',
};

export type Tono = 'neutro' | 'info' | 'aviso' | 'mal' | 'ok';

/**
 * El tono del chip de estado de una variante. El servidor manda el texto (`etiqueta`); aquí solo
 * se decide el color, por el principio del texto, sin tildes ni mayúsculas (vale también si llega
 * como código: `CON_HALLAZGOS`).
 */
export function tonoDeEtiqueta(etiqueta: string | null | undefined): Tono {
  const t = (etiqueta ?? '')
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .toLowerCase()
    .replace(/_/g, ' ');
  if (t.startsWith('publicada')) return t.includes('sin aprobar') ? 'info' : 'ok';
  if (t.startsWith('aprobada')) return t.includes('sin aprobar') ? 'aviso' : t.includes('falta comprobar') ? 'info' : 'ok';
  if (/^paso \d+ de \d+/.test(t)) return 'aviso';
  if (t.startsWith('lista')) return 'info';
  if (t.startsWith('con hallazgos')) return 'mal';
  if (t.startsWith('revision desactualizada') || t.startsWith('mapeo pendiente') || t.startsWith('faltan las fechas')) return 'aviso';
  if (t.startsWith('en revision')) return 'info';
  return 'neutro';
}

/**
 * El estado de la variante como lo muestra la consola (tabla de `data-model.md`). El servidor ya
 * lo manda en `etiqueta`; esto lo calcula igual a partir del detalle, por si falta.
 */
export function estadoDerivado(v: VarianteDetalle): string {
  if (v.estado === 'ARCHIVADA') return 'Archivada';
  if (v.versionAprobada !== null && v.versionAprobada === v.versionVigente) return `Aprobada v${v.versionAprobada}`;
  if (v.versionAprobada !== null && v.versionVigente !== null && v.versionVigente > v.versionAprobada) {
    return `Aprobada v${v.versionAprobada} · v${v.versionVigente} sin aprobar`;
  }
  if (v.versionVigente === null) return 'Sin página';
  const r = v.revision;
  if (r?.estado === 'EN_CURSO') return 'En revisión';
  if (r?.estado === 'DESACTUALIZADA') return 'Revisión desactualizada';
  if (bloqueantesAbiertos(r).length) return 'Con hallazgos';
  if (v.opciones.length && !mapeoCompleto(v)) return 'Faltan las fechas del formulario';
  return 'Lista para aprobar';
}

export function bloqueantesAbiertos(r: Revision | null | undefined): Hallazgo[] {
  return (r?.hallazgos ?? []).filter((h) => h.severidad === 'BLOQUEANTE' && h.estado === 'ABIERTO');
}

/** Cada opción del selector tiene un día del evento confirmado. */
export function mapeoCompleto(v: Pick<VarianteDetalle, 'opciones' | 'mapeo' | 'diasEvento'>): boolean {
  const dias = new Set(v.diasEvento.map((d) => d.id));
  return v.opciones.every((o) => {
    const m = v.mapeo.find((x) => x.etiqueta === o);
    return !!m && m.confirmado && !!m.diaEventoId && dias.has(m.diaEventoId);
  });
}

/**
 * Lo que impide aprobar, calculado en la consola para deshabilitar el botón antes de pulsarlo.
 * El servidor lo vuelve a comprobar (409): esto solo evita el viaje.
 *
 * `diaCampana`: el día al que está atada la campaña; sin selector y sin día no hay a dónde
 * registrar, y eso cuenta como mapeo incompleto.
 */
export function motivosPendientes(
  v: VarianteDetalle,
  diaCampana: string | null,
  confirmoManual: boolean,
): MotivoBloqueo[] {
  const motivos: MotivoBloqueo[] = [];
  if (v.estado === 'ARCHIVADA') motivos.push('ARCHIVADA');
  if (v.versionVigente === null) return [...motivos, 'SIN_VERSION'];
  const r = v.revision;
  if (!r || r.estado === 'EN_CURSO') motivos.push('REVISION_EN_CURSO');
  if (r?.estado === 'DESACTUALIZADA') motivos.push('REVISION_DESACTUALIZADA');
  if (bloqueantesAbiertos(r).length) motivos.push('HALLAZGOS_ABIERTOS');
  if (v.opciones.length ? !mapeoCompleto(v) : !diaCampana) motivos.push('MAPEO_INCOMPLETO');
  if (r?.estado === 'NO_DISPONIBLE' && !confirmoManual) motivos.push('FALTA_CONFIRMACION_MANUAL');
  return motivos;
}

/** Motivo de descarte: 5–500 caracteres, como exige el servidor. `null` si vale. */
export function errorDeMotivo(motivo: string): string | null {
  const t = motivo.trim();
  if (t.length < 5) return 'Explica en al menos 5 caracteres por qué lo descartas.';
  if (t.length > 500) return 'El motivo va hasta 500 caracteres.';
  return null;
}

/** Antes de subir: lo que el servidor rechazaría con 413 o 415, dicho antes y en claro. */
export function errorDeArchivo(archivo: Pick<File, 'name' | 'size'>): string | null {
  if (!/\.html?$/i.test(archivo.name)) return `«${archivo.name}» no es una página web. Sube el archivo de la landing que entregó diseño.`;
  if (archivo.size === 0) return `«${archivo.name}» está vacío.`;
  if (archivo.size > TAMANO_MAXIMO) {
    return `«${archivo.name}» pesa ${(archivo.size / 1024 / 1024).toFixed(1)} MB; el máximo es 5 MB.`;
  }
  return null;
}

/** Etiquetas que delatan HTML, las mismas con las que el servidor acepta un fragmento sin `<html>` ni `<body>`. */
const PARECE_HTML = /<(html|body|div|section|form|main|style|header|footer|article|p|h[1-6]|span|a|img|script|link|meta)\b/i;

/** Antes de subir el código pegado (el bloque HTML de Systeme.io): lo mismo que con un archivo, en claro. */
export function errorDeCodigo(codigo: string): string | null {
  if (!codigo.trim()) return 'Pega el código de la página.';
  const bytes = new Blob([codigo]).size;
  if (bytes > TAMANO_MAXIMO) return `El código pesa ${(bytes / 1024 / 1024).toFixed(1)} MB; el máximo es 5 MB.`;
  if (!PARECE_HTML.test(codigo)) {
    return 'Eso no parece el código de una página: copia el bloque de código completo, con sus <style>, <div> y <script>.';
  }
  return null;
}

/**
 * Lo que el montaje del CRM añade antes de `</body>` (MontadorLanding): el guion de registro, con sus estilos,
 * y el de medición. Es lo único del montaje que no se puede repetir: lo demás (marcas `data-*`, viewport,
 * documento completo) el montaje lo respeta si ya está.
 */
const GUION_REGISTRO = /(?:<style>[^<]*<\/style>\s*)?<script>\s*var RenaserRegistro\s*=[\s\S]*?<\/script>\n?/g;
const GUION_MEDICION = /<script\b[^>]*\bsrc="[^"]*\/l\/[^"/]+\/medicion\.js\?v=[^"]*"[^>]*><\/script>\n?/g;

/**
 * La página final que el CRM entregó y se pegó en Systeme.io, vuelta a subir: sin el registro ni la medición que
 * añadió el CRM, que la página final vuelve a poner. Subida tal cual, quedarían dos guiones de registro.
 */
export function sinCodigoDelCrm(html: string): { html: string; quitado: boolean } {
  const limpio = html.replace(GUION_REGISTRO, '').replace(GUION_MEDICION, '');
  return { html: limpio, quitado: limpio !== html };
}

/** Errores del servidor al subir, en claro. */
export function errorDeSubida(e: unknown): string | null {
  if (!(e instanceof HttpErrorResponse)) return null;
  if (e.status === 413) return 'El archivo pasa de 5 MB. Pide a diseño una versión más ligera (imágenes más pequeñas).';
  if (e.status === 415) return 'Ese archivo no parece una página web: pide a diseño el archivo de la landing.';
  if (e.status === 502) return 'El almacén de archivos no respondió. No cambió nada: inténtalo en un minuto.';
  return null;
}

/** 1536 → «1,5 kB»; 900 000 → «879 kB»; 1 200 000 → «1,1 MB». */
export function tamanoLegible(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) {
    const kb = bytes / 1024;
    return `${kb < 10 ? kb.toFixed(1).replace('.', ',') : Math.round(kb)} kB`;
  }
  return `${(bytes / 1024 / 1024).toFixed(1).replace('.', ',')} MB`;
}

/** Descarga un blob con su nombre, sin abrirlo en el origen de la consola. */
export function guardarArchivo(blob: Blob, nombre: string): void {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = nombre;
  a.rel = 'noopener';
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

// ------------------------------------------------------------------ guía paso a paso

export type SeccionVariante = 'subir' | 'revision' | 'aprobar' | 'compartir';

export interface PasoGuia {
  n: 1 | 2 | 3 | 4;
  titulo: string;
  estado: 'hecho' | 'actual' | 'pendiente';
  seccion: SeccionVariante;
}

export interface Guia {
  pasos: PasoGuia[];
  /** Una sola instrucción, en lenguaje de marketing, para lo que toca ahora. */
  siguiente: { texto: string; boton: string; seccion: SeccionVariante; tono: Tono };
}

const PASOS: Omit<PasoGuia, 'estado'>[] = [
  { n: 1, titulo: 'Subir la página', seccion: 'subir' },
  { n: 2, titulo: 'Revisar fechas', seccion: 'revision' },
  { n: 3, titulo: 'Aprobar', seccion: 'aprobar' },
  { n: 4, titulo: 'Compartir', seccion: 'compartir' },
];

/**
 * En qué paso está la variante y qué hacer ahora. Es lo primero que se ve en la pantalla: con
 * cinco secciones a la vista, quien no es técnico no sabía por dónde seguir.
 */
/**
 * Lo mismo que hace el CRM con la «Ruta URL» (`DominioLandings.normalizar`), para mostrarla mientras se escribe:
 * «Sistema de Alto Rendimiento» → `sistema-de-alto-rendimiento`.
 */
export function normalizarRutaUrl(texto: string): string {
  return texto.trim().normalize('NFD').replace(/\p{M}+/gu, '').toLowerCase()
    .replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '');
}

/** El link de los anuncios: el de la «Ruta URL» si lo hay; si no, `/l/<código>/` en el dominio del CRM. */
export function enlaceDelAnuncio(v: Pick<VarianteResumen, 'codigo' | 'enlacePropio'>, origen = location.origin): string {
  return v.enlacePropio || `${origen}/l/${v.codigo}/`;
}

/** La vigente es un sitio del generador de landings (specs/010). */
export const esSitio = (v: VarianteDetalle) => !!v.versiones.find((x) => x.numero === v.versionVigente)?.sitio;

export function guiaDe(v: VarianteDetalle, diaCampana: string | null): Guia {
  const r = v.revision;
  const bloqueos = bloqueantesAbiertos(r).length;
  let actual: 1 | 2 | 3 | 4;
  let siguiente: Guia['siguiente'];

  if (v.versionVigente === null) {
    actual = 1;
    siguiente = { texto: 'Sube la página que te pasó diseño: arrástrala al recuadro o tócalo para elegirla.',
      boton: 'Ir a subir', seccion: 'subir', tono: 'info' };
  } else if (!r || r.estado === 'EN_CURSO') {
    actual = 2;
    siguiente = { texto: 'Estamos revisando las fechas, horas y sede de la página contra la campaña. Tarda unos segundos.',
      boton: 'Ver la revisión', seccion: 'revision', tono: 'info' };
  } else if (r.estado === 'DESACTUALIZADA') {
    actual = 2;
    siguiente = { texto: 'Alguien cambió las fechas u horas de la campaña: vuelve a revisar la página antes de aprobar.',
      boton: 'Relanzar la revisión', seccion: 'revision', tono: 'aviso' };
  } else if (bloqueos > 0) {
    actual = 2;
    siguiente = { texto: `La página tiene ${bloqueos === 1 ? '1 error' : bloqueos + ' errores'} de fecha, hora o sede. `
        + 'Pide a diseño que lo corrija y súbelo otra vez, o descártalo explicando por qué está bien.',
      boton: 'Ver los errores', seccion: 'revision', tono: 'mal' };
  } else if (v.versionAprobada !== v.versionVigente) {
    actual = 3;
    // Un sitio del generador (specs/010) manda el día de cada sesión: no hay nada que mapear.
    const falta = esSitio(v) ? false : v.opciones.length ? !mapeoCompleto(v) : !diaCampana;
    siguiente = falta
      ? { texto: 'Confirma a qué día del evento va cada opción del formulario y aprueba.',
          boton: 'Confirmar y aprobar', seccion: 'aprobar', tono: 'aviso' }
      : { texto: esSitio(v) ? 'Todo cuadra con el evento. Aprueba esta versión para publicarla.'
            : 'Todo cuadra con el evento. Aprueba esta versión; la página final se copia al final, después de la medición.',
          boton: 'Aprobar', seccion: 'aprobar', tono: 'ok' };
  } else {
    actual = 4;
    siguiente = esSitio(v)
      ? { texto: `¡Publicada! Pon el link ${v.enlacePropio ?? `/l/${v.codigo}/`} en el anuncio y comparte el enlace de WhatsApp de esta landing.`,
          boton: 'Ver y compartir', seccion: 'compartir', tono: 'ok' }
      : { texto: '¡Aprobada! Revisa la medición (etapas y Pixel) y, al terminar, copia la página final para Systeme.io y '
            + 'comparte el enlace de WhatsApp de esta landing.',
          boton: 'Ir a la página final', seccion: 'compartir', tono: 'ok' };
  }

  return {
    pasos: PASOS.map((p) => ({
      ...p,
      estado: p.n < actual || (actual === 4 && p.n === 4) ? 'hecho' : p.n === actual ? 'actual' : 'pendiente',
    })),
    siguiente,
  };
}

/**
 * «RENASER_WEEK_V8_Hero_Final (1).html» → «RENASER WEEK V8 Hero Final (1)»: el nombre de la landing
 * cuando se sube con el atajo de la campaña, sin pedir nada más. Máximo 80 caracteres (V17).
 */
export function nombreDesdeArchivo(archivo: string): string {
  const limpio = archivo.replace(/\.html?$/i, '').replace(/[_]+/g, ' ').replace(/\s+/g, ' ').trim();
  return (limpio || 'Landing').slice(0, 80);
}
