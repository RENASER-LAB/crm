/* Estado del panel en el navegador. El borrador se guarda solo; los archivos viven en memoria. */
import { guardar, leer, uuid } from './util.js';

/** Las mismas secciones que contratos/src/brief.ts, con su explicación. */
export const SECCIONES = [
  { id: 'portada', n: 'Portada', d: 'Siempre va', fija: true },
  { id: 'problema', n: 'El problema', d: 'El dolor que resuelve el evento' },
  { id: 'para_quien', n: 'Para quién es', d: '"Es para ti si… / No es para ti si…"' },
  { id: 'metodo', n: 'Qué vas a vivir', d: 'Los pasos o beneficios' },
  { id: 'ponentes', n: 'Quién lo dirige', d: 'El ponente, con su foto', req: 'ponentes' },
  { id: 'galeria', n: 'Galería', d: 'Fotos de eventos pasados', req: 'galeria' },
  { id: 'video', n: 'Video', d: 'El video principal', req: 'video' },
  { id: 'cifras', n: 'Cifras', d: '"+12 años…", solo si están aprobadas', req: 'cifras' },
  { id: 'testimonios', n: 'Testimonios', d: 'Solo si están aprobados', req: 'testimonios' },
  { id: 'planes', n: 'Entradas y precios', d: 'Abre el editor de entradas', req: 'planes' },
  { id: 'ubicacion', n: 'Ubicación', d: 'Con mapa' },
  { id: 'preguntas', n: 'Preguntas frecuentes', d: '' },
  { id: 'whatsapp_flotante', n: 'Botón de WhatsApp flotante', d: '' },
  { id: 'cuenta_regresiva', n: 'Cuenta regresiva', d: '' },
  { id: 'registro', n: 'Registro', d: 'Siempre va', fija: true },
];
export const TIPOS = { nombre: 'Nombre', email: 'Correo', whatsapp: 'WhatsApp', texto_corto: 'Texto corto', texto_largo: 'Texto largo', opcion_unica: 'Elegir una', opcion_multiple: 'Elegir varias', sesion: 'Elegir fecha', consentimiento: 'Casilla de autorización', palabra_clave: 'Palabra de confirmación' };
export const ETAPAS = [['validando', 'Revisando los datos'], ['medios', 'Revisando tus fotos'], ['referencias', 'Mirando tus referencias'], ['disenando', 'Diseñando las páginas'], ['revisando', 'Revisando que todo funcione'], ['exportando', 'Preparando el HTML']];

export const sesionVacia = (ciudad = 'Arequipa') => ({ fecha: '', hora_inicio: '', hora_fin: '', hora_registro: '', ciudad, lugar: '', direccion: '' });
export const cuestionarioDeCero = () => ({ version: 1, titulo: 'Solicita tu acceso', intro: { etiqueta: '', texto: '' }, puntaje_minimo: null, consentimiento_datos: true,
  pasos: [{ titulo: 'Tus datos', preguntas: [{ id: 'nombre', tipo: 'nombre', etiqueta: 'Nombre completo', requerida: true }, { id: 'telefono', tipo: 'whatsapp', etiqueta: 'Tu número de WhatsApp', requerida: true }] }] });

/** Referencias: un link suelto (borradores viejos) es "Solo inspiración". */
export const normalizarReferencias = refs => (refs ?? []).map(r => typeof r === 'string' ? { url: r, modo: 'inspiracion' } : { url: r.url, modo: r.modo === 'modelo' ? 'modelo' : 'inspiracion' });
export function normalizarBorrador(b) { return Object.assign(b, { referencias: normalizarReferencias(b.referencias) }); }

export function nuevoBorrador() {
  return {
    borrador_id: uuid(), campana: '', sesiones: [sesionVacia()], acceso: 'gratuito', cupos: '', ponentes: [],
    modo: 'corto', filtro: true, corta: false, partida: null, cuestionario: null,
    referencias: [], ref: '', indicaciones: '', secciones: Object.fromEntries(SECCIONES.map(s => [s.id, s.id !== 'planes'])),
    planes: [{ nombre: 'Entrada General', precio: '', incluye: '', link_pago: '' }], grupo: '', pixel: '', prefijo: '', registro_url: '',
    vimeo: [], ia: [], previos: null,
  };
}

export const S = {
  vista: 'inicio', paso: leer('rn-paso', 1), errores: {}, erroresServidor: null,
  config: { simulado: false, claves: { anthropic: false, openai: false } },
  eventos: [], marca: null, plantillas: [],
  b: normalizarBorrador(leer('rn-borrador', null) ?? nuevoBorrador()),
  menu: null, confirmar: false, ia: null, armando: false, enviando: false,
  trabajo: null, detalle: null, tab: 'landing', escritorio: false, version: null, cambios: false, cambioPag: 'todas',
  editor: null, marcaEd: null, marcaErr: null, copiarDe: null,
};
/** Archivos elegidos en el paso 3: { ponentes: {id: [{file, url}]}, grupales: [...], videos: [...] } */
export const ARCH = { ponentes: {}, grupales: [], videos: [] };

export function persistir() { guardar('rn-borrador', S.b); guardar('rn-paso', S.paso); }
export function reiniciarBorrador() {
  for (const l of [...Object.values(ARCH.ponentes), ARCH.grupales, ARCH.videos]) l.forEach(a => URL.revokeObjectURL(a.url));
  ARCH.ponentes = {}; ARCH.grupales = []; ARCH.videos = [];
  S.b = nuevoBorrador(); S.paso = 1; S.errores = {}; S.erroresServidor = null; S.ia = null;
  completarConMarca(); persistir();
}
/** Valores por defecto que salen de la marca (primer ponente, Pixel por defecto). */
export function completarConMarca() {
  const m = S.marca; if (!m) return;
  if (!S.b.ponentes.length && m.ponentes[0]) S.b.ponentes = [m.ponentes[0].id];
  S.b.ponentes = S.b.ponentes.filter(id => m.ponentes.some(p => p.id === id));
  if (!S.b.ponentes.length && m.ponentes[0]) S.b.ponentes = [m.ponentes[0].id];
}
export const pixelPorDefecto = () => { const p = S.marca?.pixels ?? []; return (p.find(x => x.por_defecto) ?? p[0])?.id ?? ''; };
