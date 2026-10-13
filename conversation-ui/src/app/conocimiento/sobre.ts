import { newId } from '../id';
import { ApplyResult, IntegrationEnvelope, KnowledgeType, Publication } from '../types';

/**
 * Publicación de conocimiento (T034). El servicio exige un sobre de integración cuyo
 * `payload_hash` sea el SHA-256 del JSON canónico de Python
 * (`json.dumps(sort_keys=True, separators=(",", ":"), ensure_ascii=False)`), y cuya
 * Idempotency-Key sea el `event_id`. Reintentar con el mismo sobre nunca crea otra revisión.
 */

export const TIPO_PUBLICACION = 'conocimiento.publicado';
export const FUENTE_CONSOLA = 'consola';

/** JSON canónico igual al de `dominio.modelos.digest`: claves ordenadas y sin espacios. */
export function canonicalJson(value: unknown): string {
  if (value === null || typeof value !== 'object') {
    if (typeof value === 'number' && !Number.isInteger(value)) {
      // Python y JavaScript escriben distinto algunos decimales; el formulario sólo usa enteros.
      throw new Error('El JSON canónico de la consola no admite decimales');
    }
    return JSON.stringify(value);
  }
  if (Array.isArray(value)) return `[${value.map((item) => canonicalJson(item)).join(',')}]`;
  const record = value as Record<string, unknown>;
  const keys = Object.keys(record).filter((key) => record[key] !== undefined).sort(compareCodePoints);
  return `{${keys.map((key) => `${JSON.stringify(key)}:${canonicalJson(record[key])}`).join(',')}}`;
}

/** Python ordena claves por punto de código; `sort()` de JS compara unidades UTF-16. */
function compareCodePoints(a: string, b: string): number {
  const left = Array.from(a);
  const right = Array.from(b);
  for (let i = 0; i < Math.min(left.length, right.length); i++) {
    const diff = left[i]!.codePointAt(0)! - right[i]!.codePointAt(0)!;
    if (diff) return diff;
  }
  return left.length - right.length;
}

async function sha256(text: string): Promise<Uint8Array> {
  return new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text)));
}

function hex(bytes: Uint8Array): string {
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('');
}

export async function payloadHash(payload: unknown): Promise<string> {
  return hex(await sha256(canonicalJson(payload)));
}

/**
 * Identificador estable de la entrada: el servicio marca CONFLICTO si la misma
 * (ámbito, fuente, entrada) llega con otro entity_id. Como no hay endpoint para consultarlo,
 * se deriva del nombre con forma UUIDv7 (versión y variante fijas), siempre el mismo.
 */
export async function entityIdFor(ambito: string, source: string, externalEntity: string): Promise<string> {
  const bytes = (await sha256(['publicacion', ambito, source, externalEntity].join('|'))).slice(0, 16);
  bytes[6] = (bytes[6]! & 0x0f) | 0x70;
  bytes[8] = (bytes[8]! & 0x3f) | 0x80;
  const id = hex(bytes);
  return `${id.slice(0, 8)}-${id.slice(8, 12)}-${id.slice(12, 16)}-${id.slice(16, 20)}-${id.slice(20)}`;
}

export interface KnowledgeForm {
  ambito: string;
  source: string;
  externalEntity: string;
  revision: number | null;
  type: KnowledgeType;
  palabras: string;
  respuesta: string;
  datos: string;
  validUntil: string;
  retired: boolean;
  approvedBy: string;
}

export function emptyKnowledgeForm(ambito = '', approvedBy = ''): KnowledgeForm {
  return { ambito, source: FUENTE_CONSOLA, externalEntity: '', revision: 1, type: 'FAQ', palabras: '', respuesta: '',
    datos: '', validUntil: '', retired: false, approvedBy };
}

export function splitWords(text: string): string[] {
  const seen = new Set<string>();
  for (const part of text.split(/[,;\n]/)) {
    const word = part.trim();
    if (word) seen.add(word);
  }
  return [...seen];
}

/** «clave: valor» por línea; los datos se guardan como texto para que el hash sea exacto. */
export function parseFacts(text: string): Record<string, string> | null {
  const facts: Record<string, string> = {};
  for (const line of text.split('\n')) {
    if (!line.trim()) continue;
    const at = line.indexOf(':');
    if (at <= 0) return null;
    const key = line.slice(0, at).trim();
    const value = line.slice(at + 1).trim();
    if (!key || !value) return null;
    facts[key] = value;
  }
  return facts;
}

/** Problemas visibles antes de enviar; lista vacía = se puede publicar. */
export function knowledgeProblems(form: KnowledgeForm, now: number): string[] {
  const problems: string[] = [];
  if (!form.ambito.trim()) problems.push('Elige el ámbito de la publicación.');
  if (!form.source.trim()) problems.push('Indica la fuente.');
  if (!form.externalEntity.trim()) problems.push('Indica el identificador de la entrada.');
  if (!form.revision || !Number.isInteger(form.revision) || form.revision < 1) problems.push('La revisión debe ser un número entero desde 1.');
  if (!form.respuesta.trim()) problems.push('Escribe la respuesta que usará el asistente.');
  if (Array.from(form.respuesta.trim()).length > 4096) problems.push('La respuesta no puede pasar de 4096 caracteres.');
  if (splitWords(form.palabras).length > 100) problems.push('Usa como máximo 100 palabras clave.');
  if (parseFacts(form.datos) === null) problems.push('Cada dato debe ir en una línea con la forma «clave: valor».');
  if (!form.approvedBy.trim()) problems.push('Indica tu usuario para registrar la aprobación.');
  if (form.validUntil) {
    const until = Date.parse(form.validUntil);
    if (Number.isNaN(until)) problems.push('La fecha de vigencia no es válida.');
    else if (until <= now) problems.push('La vigencia debe terminar en el futuro.');
  } else if (form.type !== 'FAQ' && !form.retired) {
    problems.push('Eventos y campañas necesitan una fecha de fin de vigencia.');
  }
  return problems;
}

/** Arma la publicación y su sobre. `publishedAt` es el instante de aprobación. */
export async function buildEnvelope(form: KnowledgeForm, publishedAt: number, eventId = newId(publishedAt)): Promise<IntegrationEnvelope> {
  const ambito = form.ambito.trim();
  const source = form.source.trim();
  const externalEntity = form.externalEntity.trim();
  const revision = form.revision!;
  const payload: Publication = {
    source, external_entity: externalEntity, revision,
    published_at: new Date(publishedAt).toISOString(),
    valid_until: form.validUntil ? new Date(form.validUntil).toISOString() : null,
    retired: form.retired,
    content: { type: form.type, palabras: splitWords(form.palabras), respuesta: form.respuesta.trim(), facts: parseFacts(form.datos) ?? {} },
    approved_by: form.approvedBy.trim(),
  };
  return {
    schema_version: 1, event_id: eventId, type: TIPO_PUBLICACION, origin: source,
    occurred_at: payload.published_at, ambito, entity_type: 'publicacion',
    entity_id: await entityIdFor(ambito, source, externalEntity), entity_version: revision,
    correlation_id: newId(publishedAt), payload, payload_hash: await payloadHash(payload),
  };
}

export type Tone = 'ok' | 'warn' | 'error';
export interface ResultView { tone: Tone; title: string; detail: string }

export function describeResult(result: ApplyResult): ResultView {
  const revision = `revisión ${result.revision}`;
  if (result.estado === 'APLICADO') {
    return result.reason === 'duplicado'
      ? { tone: 'ok', title: 'Ya estaba publicada', detail: `La ${revision} ya se había aplicado con este mismo contenido. No se creó otra.` }
      : { tone: 'ok', title: 'Publicada', detail: `El asistente usará la ${revision} desde ahora.` };
  }
  if (result.estado === 'RECHAZADO') {
    if (result.reason === 'publicacion_retirada') return { tone: 'error', title: 'Rechazada: la entrada fue retirada',
      detail: `Una revisión posterior retiró esta entrada; la ${revision} no puede volver a activarla. Publica una revisión mayor si debe volver.` };
    if (result.reason === 'revision_anterior') return { tone: 'error', title: 'Rechazada: hay una revisión más nueva',
      detail: `La ${revision} es anterior a la vigente y no la reemplaza. Usa un número de revisión mayor.` };
    return { tone: 'error', title: 'Rechazada', detail: `El servicio no aplicó la ${revision}${result.reason ? ` (${result.reason})` : ''}.` };
  }
  if (result.estado === 'CONFLICTO') {
    if (result.reason === 'revision_distinta') return { tone: 'warn', title: 'Conflicto: esa revisión ya existe',
      detail: `La ${revision} ya está publicada con otro contenido. Revisa el texto vigente y usa una revisión mayor.` };
    if (result.reason === 'entidad_distinta') return { tone: 'warn', title: 'Conflicto: la entrada pertenece a otro registro',
      detail: 'Esa fuente e identificador ya los usa otra entidad. Usa otro identificador o la fuente original.' };
    return { tone: 'warn', title: 'Conflicto', detail: `La ${revision} necesita revisión${result.reason ? ` (${result.reason})` : ''}.` };
  }
  return { tone: 'warn', title: 'Requiere intervención', detail: `La ${revision} quedó a la espera de una persona${result.reason ? ` (${result.reason})` : ''}.` };
}
