/** Prompt de usuario de la sesión de diseño: el brief sin rutas del usuario, los medios, las referencias y la tarea. */
import fs from 'node:fs';
import path from 'node:path';
import type { Preparado } from './brief.ts';
import type { Medio } from './medios.ts';
import type { Referencia } from './referencias.ts';
import { rutas } from './rutas.ts';

export interface DatosPrompt {
  prep: Preparado;
  medios: Medio[];
  referencias: Referencia[];
  /** tema.css del último evento diseñado, para no repetirlo. */
  temaAnterior: string | null;
  /** Hay un evento de ejemplo en el sitio para mirar el uso del kit. */
  hayEjemplo: boolean;
  cambios?: string;
  pagina?: string;
  /** Pedido de cambios: carpeta con la versión anterior. */
  versionAnterior?: string;
}

const NOMBRES: Record<string, string> = {
  portada: 'Portada', problema: 'El problema', para_quien: 'Para quién es', metodo: 'Qué vas a vivir', ponentes: 'Quién lo dirige',
  galeria: 'Galería', video: 'Video', cifras: 'Cifras', testimonios: 'Testimonios', planes: 'Entradas y precios', ubicacion: 'Ubicación',
  preguntas: 'Preguntas frecuentes', registro: 'Registro', whatsapp_flotante: 'Botón de WhatsApp flotante', cuenta_regresiva: 'Cuenta regresiva',
};

/** El tema.css más reciente de otro evento (sin contar el ejemplo). */
export function buscarTemaAnterior(id: string): string | null {
  const dir = rutas(id).eventos;
  if (!fs.existsSync(dir)) return null;
  const temas = fs.readdirSync(dir).filter(d => d !== id && d !== 'ejemplo' && !d.startsWith('_'))
    .map(d => path.join(dir, d, 'tema.css')).filter(f => fs.existsSync(f))
    .sort((a, b) => fs.statSync(b).mtimeMs - fs.statSync(a).mtimeMs);
  return temas[0] ?? null;
}

export function promptUsuario(d: DatosPrompt): string {
  const { brief: b, evento, cuestionario, secciones, avisos, marca } = d.prep;
  const r = rutas(b.evento);
  const ponentes = b.ponentes.map(id => marca.ponentes.find(p => p.id === id)).filter(Boolean)
    .map(p => `${p!.nombre} (${p!.cargo || 'sin cargo'})`).join(', ');
  const L: string[] = [];
  L.push(`# Evento: ${b.evento}`, '');
  if (d.cambios) {
    L.push('## Pedido de cambios', '',
      `La persona pidió: «${d.cambios.trim()}»${d.pagina ? ` (página: ${d.pagina})` : ' (todas las páginas)'}.`,
      'Cambia solo lo pedido y conserva el resto del diseño. Mira primero las capturas actuales en',
      `${path.join(r.trabajo, 'capturas')} y la versión anterior en ${d.versionAnterior ?? '(no hay)'}.`, '');
  }
  L.push('## Datos del evento (ya están en evento.json: muéstralos solo con el kit)', '',
    `- Campaña: ${b.campana}`,
    `- Sesiones: ${b.sesiones.map(s => `${s.ciudad}, ${s.lugar}, ${s.fecha} ${s.hora_inicio}–${s.hora_fin}`).join(' / ')}`,
    `- Acceso: ${b.acceso.tipo === 'pagado' ? 'de pago' : 'gratuito'}${b.acceso.cupos ? `, ${b.acceso.cupos} cupos` : ''}`,
    `- Ponentes: ${ponentes}`,
    `- Registro: ${evento.registro.modo === 'corto' ? 'formulario corto dentro de la landing' : `cuestionario por pasos en /registro/ (${cuestionario?.pasos.length ?? 0} pasos, ${evento.registro.filtro ? 'con filtro: es una postulación' : 'sin filtro: solo para conocerlos'})`}`,
    `- Entradas: ${b.planes.length ? b.planes.map(p => `${p.nombre} (id "${p.id}")`).join(', ') : 'no hay'}`,
    `- Grupo de WhatsApp después del registro: ${b.gracias.grupo_whatsapp ? 'sí' : 'no'}`,
    `- Indicaciones de la persona: ${b.indicaciones.trim() || '(ninguna)'}`, '');
  L.push('## Páginas y secciones', '');
  for (const [pag, secs] of Object.entries(secciones)) {
    L.push(`- ${pag === 'landing' ? 'Landing principal (landing/Landing.astro, va en /)' : `Variante "${pag}" (${pag}/Landing.astro, va en /${pag}/)`}: ${secs.map(s => `${NOMBRES[s]} [${s}]`).join(', ')}`);
  }
  if (evento.registro.modo === 'cuestionario') L.push('- Cuestionario: registro/Cabecera.astro (el motor y las preguntas son del kit).');
  L.push('- Gracias: gracias/Gracias.astro solo si quieres algo distinto a la del kit.', '');
  if (avisos.length) L.push('Secciones que se quitaron por falta de datos (no las agregues):', ...avisos.map(a => `- ${a}`), '');
  L.push('## Medios del evento (en medios/; úsalos con el componente Imagen)', '');
  if (!d.medios.length) L.push('- No se subieron fotos ni videos para este evento.');
  for (const m of d.medios) L.push(`- ${m.nombre}: ${m.grupo === 'ponente' ? `foto de ${m.ponente}` : m.grupo === 'grupal' ? 'foto del público / de un evento' : m.grupo === 'ia' ? 'foto creada con IA (nunca en la galería)' : `video (póster ${m.poster})`}, ${m.orientacion}, ${m.ancho}×${m.alto}`);
  const fotosMarca = marca.ponentes.filter(p => b.ponentes.includes(p.id)).flatMap(p => p.fotos.map(f => `${f} (${p.nombre})`));
  if (fotosMarca.length) L.push(...fotosMarca.map(f => `- De la marca: ${f}`));
  if (b.medios.videos_vimeo.length) L.push(...b.medios.videos_vimeo.map(v => `- Video de Vimeo: ${v} (con VideoExterno)`));
  L.push('');
  L.push('## Referencias', '');
  for (const ref of d.referencias) {
    L.push(`- ${ref.deMarca ? 'De la marca' : ref.propia ? 'Propia (dominio de Renaser)' : 'De un tercero: solo estilo, nada de sus textos ni imágenes'}${ref.url ? `: ${ref.url}` : ''}`,
      `  - Capturas: ${ref.capturas.join(', ')}`, ...(ref.ficha ? [`  - Ficha: ${ref.ficha}`] : []));
  }
  if (!d.referencias.some(x => !x.deMarca)) L.push('- No hay links de referencia: haz un diseño propio sobre la base de la marca.');
  L.push('');
  if (d.temaAnterior) L.push(`Tema del último evento, para **no repetirlo**: ${d.temaAnterior}`, '');
  if (d.hayEjemplo) L.push(`Ejemplo del uso del kit (no del diseño): ${path.join(r.eventos, 'ejemplo')}`, '');
  L.push('## Cómo terminar', '',
    `1. \`npm run exportar -- ${b.evento}\` y corrige hasta que compile.`,
    `2. \`npm run revisar -- ${b.evento}\`: el resultado queda en ${path.join(r.trabajo, 'revision.json')} y las capturas en ${path.join(r.trabajo, 'capturas')}.`,
    '3. Mira las capturas de cada página, corrige y vuelve a revisar. Como mucho 2 rondas de mejora visual después del primer pase sin errores.',
    '4. Cierra con un resumen de 3 a 6 líneas.');
  return L.join('\n');
}
