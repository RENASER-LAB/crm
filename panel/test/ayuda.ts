import os from 'node:os';
import path from 'node:path';
import { promises as fs } from 'node:fs';
import { crearApp, type OpcionesApp } from '../src/app.ts';
import { rutasDesde } from '../src/rutas.ts';
import { simulador } from '../src/generador.ts';

export const MARCA_REAL = path.resolve(import.meta.dirname, '..', '..', 'marca', 'marca.json');

export const PLANTILLA = {
  version: 1, titulo: 'Solicita tu acceso', intro: { etiqueta: 'Registro oficial', texto: 'Es un filtro.' },
  pasos: [
    { titulo: 'Tus datos', preguntas: [{ id: 'nombre', tipo: 'nombre', etiqueta: 'Nombre completo' }, { id: 'telefono', tipo: 'whatsapp', etiqueta: 'Tu WhatsApp' }] },
    { titulo: 'Compromiso', preguntas: [{ id: 'imagen', tipo: 'opcion_unica', etiqueta: '¿Autorizas el uso de tu imagen?', opciones: [{ texto: 'Sí, autorizo' }, { texto: 'No autorizo', descalifica: true }] }] },
  ],
  puntaje_minimo: null, consentimiento_datos: true,
};

/** Repositorio de mentira en una carpeta temporal, con la marca real y una plantilla. */
export async function repoTemporal(marca?: (m: any) => void) {
  const raiz = await fs.mkdtemp(path.join(os.tmpdir(), 'rn-panel-'));
  // Se parte de la marca real pero sin el estado que el equipo va cambiando desde el panel (fotos
  // subidas, autorizaciones): las pruebas no deben depender de eso.
  const m = JSON.parse(await fs.readFile(MARCA_REAL, 'utf8'));
  for (const p of m.ponentes) { p.fotos = []; p.ia_autorizada = false; }
  marca?.(m);
  await fs.mkdir(path.join(raiz, 'marca', 'cuestionarios'), { recursive: true });
  await fs.writeFile(path.join(raiz, 'marca', 'marca.json'), JSON.stringify(m));
  await fs.writeFile(path.join(raiz, 'marca', 'cuestionarios', 'alquimia-filtro.json'), JSON.stringify(PLANTILLA));
  await fs.mkdir(path.join(raiz, 'sitio', 'src', 'eventos'), { recursive: true });
  return raiz;
}

export async function appDePrueba(raiz: string, extra: OpcionesApp = {}) {
  const exportaciones: { evento: string; registroUrl?: string | null }[] = [];
  const res = await crearApp({
    raiz, generar: simulador(rutasDesde(raiz), 2),
    exportar: async (evento, op) => { exportaciones.push({ evento, registroUrl: op?.registroUrl }); return { ok: true, salida: '' }; },
    claves: { anthropic: false, openai: null }, ...extra,
  });
  return { ...res, exportaciones };
}

/** Cuerpo multipart a mano, para fastify.inject. */
export function multipart(campos: Record<string, string | string[]>, archivos: { campo: string; nombre: string; datos: Buffer; tipo?: string }[] = []) {
  const limite = '----rnprueba' + Math.random().toString(16).slice(2);
  const partes: Buffer[] = [];
  for (const [k, v] of Object.entries(campos)) for (const x of ([] as string[]).concat(v)) partes.push(Buffer.from(`--${limite}\r\nContent-Disposition: form-data; name="${k}"\r\n\r\n${x}\r\n`));
  for (const a of archivos) partes.push(Buffer.from(`--${limite}\r\nContent-Disposition: form-data; name="${a.campo}"; filename="${a.nombre}"\r\nContent-Type: ${a.tipo ?? 'image/jpeg'}\r\n\r\n`), a.datos, Buffer.from('\r\n'));
  partes.push(Buffer.from(`--${limite}--\r\n`));
  return { payload: Buffer.concat(partes), headers: { 'content-type': `multipart/form-data; boundary=${limite}` } };
}

const futuro = (dias: number) => new Date(Date.now() + dias * 864e5).toISOString().slice(0, 10);
export const datosEvento = (extra: Record<string, unknown> = {}) => ({
  borrador_id: 'borrador-prueba-1',
  campana: 'Alquimia para Crear Riqueza',
  sesiones: [{ ciudad: 'Arequipa', lugar: 'Teatro Fénix', direccion: '', fecha: futuro(30), hora_inicio: '18:00', hora_fin: '21:00', hora_registro: '17:30' }],
  acceso: 'gratuito', cupos: 30, ponentes: ['kelin'], modo: 'cuestionario', filtro: true, corta: true,
  cuestionario: PLANTILLA, referencias: [], indicaciones: 'más sobrio',
  secciones: ['portada', 'problema', 'para_quien', 'cifras', 'galeria', 'registro'], planes: [],
  grupo_whatsapp: 'https://chat.whatsapp.com/abc', pixel_id: null, prefijo_eventos: 'Alquimia_Nov', registro_url: 'https://ejemplo.com/registros',
  videos_vimeo: [], ia: [], ...extra,
});
