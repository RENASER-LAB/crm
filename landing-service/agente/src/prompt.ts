/** Prompt de usuario de la sesión de diseño: el brief sin rutas del usuario, los medios, las referencias y la tarea. */
import fs from 'node:fs';
import path from 'node:path';
import type { Preparado } from './brief.ts';
import type { Medio } from './medios.ts';
import type { FichaMolde, Referencia } from './referencias.ts';
import type { Parecido } from './parecido.ts';
import { MAX_REVISIONES } from './permisos.ts';
import { fontFace, type FuenteMolde } from './fuentes.ts';
import { leerJson, rutas } from './rutas.ts';
import { lineasAnimaciones } from './animaciones.ts';
import { seccionFotosMolde } from './fotos-molde.ts';

export interface DatosPrompt {
  prep: Preparado;
  medios: Medio[];
  referencias: Referencia[];
  /** Fuentes del molde ya descargadas a fuentes/ (o la sugerencia si no están en Google Fonts). */
  fuentesMolde?: FuenteMolde[];
  /** tema.css del último evento diseñado, para no repetirlo (no se usa cuando hay molde). */
  temaAnterior: string | null;
  /** Hay un evento de ejemplo en el sitio para mirar el uso del kit (solo si no hay un evento parecido). */
  hayEjemplo: boolean;
  /** Hoja de contactos con todas las fotos (trabajo/<id>/hoja-fotos.jpg). */
  hojaFotos?: string | null;
  /** El evento anterior más parecido; `copiados` si se copió su diseño como punto de partida. */
  parecido?: (Parecido & { copiados?: string[] }) | null;
  /** Un intento anterior se cortó y dejó archivos en la carpeta del evento. */
  retomando?: boolean;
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
  if (d.retomando && !d.cambios) {
    L.push('## Intento anterior: sigue desde ahí', '',
      `Un intento anterior se cortó (sin saldo, por un tope o porque se reinició el servidor). Lo que alcanzó a escribir sigue en ${r.evento}/.`,
      'Lee esos archivos, termina lo que falte y revisa. No empieces de cero ni rehagas lo que ya está bien.', '');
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
  for (const m of d.medios) L.push(`- ${m.nombre}: ${m.grupo === 'ponente' ? `foto de ${m.ponente}` : m.grupo === 'grupal' ? 'foto del público / de un evento' : m.grupo === 'ia' ? (m.molde ? `foto de ${m.ponente} creada con IA al estilo del molde (imagen ${m.molde.indice} del molde${m.molde.transparente ? ', fondo transparente' : ''}; nunca en la galería)` : 'foto creada con IA (nunca en la galería)') : `video (póster ${m.poster})`}, ${m.orientacion}, ${m.ancho}×${m.alto}`);
  const fotosMarca = marca.ponentes.filter(p => b.ponentes.includes(p.id)).flatMap(p => p.fotos.map(f => `${f} (${p.nombre})`));
  if (fotosMarca.length) L.push(...fotosMarca.map(f => `- De la marca: ${f}`));
  if (b.medios.videos_vimeo.length) L.push(...b.medios.videos_vimeo.map(v => `- Video de Vimeo: ${v} (con VideoExterno)`));
  if (d.hojaFotos) L.push(`- **Hoja de contactos** con todas las fotos y el nombre que va en \`<Imagen src>\`: ${d.hojaFotos}. Mírala una vez en vez de abrir cada foto; abre una suelta solo si necesitas ver un detalle.`);
  L.push('');
  const molde = d.referencias.find(x => x.modo === 'modelo' && x.fichaMolde) ?? null;
  if (molde) {
    L.push(...seccionMolde(molde, d.fuentesMolde ?? [], b.evento, r.trabajo), '');
    let ficha: Partial<FichaMolde> | null = null;
    try { ficha = leerJson<FichaMolde>(molde.fichaMolde!); } catch { /* sin ficha */ }
    L.push(...seccionFotosMolde(d.medios, ficha));
  }
  L.push('## Referencias', '');
  // Con molde, las de la marca sobran: el molde manda la forma y DESIGN.md ya resume la marca.
  const deMarcaOmitidas = molde ? d.referencias.filter(x => x.deMarca).length : 0;
  if (deMarcaOmitidas) L.push('- Las páginas de la marca ya están resumidas en DESIGN.md: con molde no hace falta mirarlas.');
  for (const ref of d.referencias.filter(x => x !== molde && !(molde && x.deMarca))) {
    L.push(`- ${ref.deMarca ? 'De la marca' : ref.propia ? 'Propia (dominio de Renaser)' : 'De un tercero: solo estilo, nada de sus textos ni imágenes'}${ref.url ? `: ${ref.url}` : ''}${molde ? ' (solo inspiración: el molde manda)' : ''}`,
      `  - Capturas: ${ref.capturas.join(', ')}`, ...(ref.ficha ? [`  - Ficha: ${ref.ficha}`] : []));
  }
  if (!d.referencias.some(x => !x.deMarca)) L.push('- No hay links de referencia: haz un diseño propio sobre la base de la marca.');
  if (!molde && d.referencias.some(x => x.deMarca)) L.push('- De las páginas de la marca, mira como mucho un mosaico de cada una: DESIGN.md ya las resume.');
  L.push('');
  if (d.temaAnterior && !molde) L.push(`Tema del último evento, para **no repetirlo**: ${d.temaAnterior}`, '');
  const p = d.parecido;
  if (p?.copiados?.length) {
    L.push(`## Punto de partida: el diseño de "${p.evento}" (mismo molde)`, '',
      `Ese evento se hizo con el mismo molde y pasó la revisión. Su diseño ya está copiado en ${r.evento}/ (${p.copiados.length} archivos: ${p.copiados.slice(0, 12).join(', ')}${p.copiados.length > 12 ? '…' : ''}).`,
      '- **Adáptalo, no lo rehagas:** reescribe los textos para esta campaña, deja solo las secciones de este brief (agrega las que falten con la forma del molde) y cambia las fotos por las de este evento.',
      '- Los datos ya salen del kit con el `evento.json` nuevo. Si compila con un error de una foto que no existe, cámbiala por una de la hoja de contactos.', '');
  } else if (p) {
    L.push(`Evento anterior parecido, para ver cómo se usa el kit${p.comunes.length ? ` en ${p.comunes.map(s => NOMBRES[s] ?? s).join(', ')}` : ''} (su diseño **no**: el tuyo va distinto): ${path.join(r.eventos, p.evento)}. Abre solo las secciones que necesites.`, '');
  } else if (d.hayEjemplo) L.push(`Ejemplo del uso del kit (no del diseño): ${path.join(r.eventos, 'ejemplo')}`, '');
  L.push('## Cómo terminar', '',
    `1. \`npm run exportar -- ${b.evento}\` y corrige hasta que compile.`,
    `2. \`npm run revisar -- ${b.evento}\`: el resultado queda en ${path.join(r.trabajo, 'revision.json')} y las capturas en ${path.join(r.trabajo, 'capturas')}.`,
    `3. Mira como mucho 3 capturas por ronda: ${molde ? 'comparacion-movil.jpg y comparacion-escritorio.jpg' : 'landing-movil-1.jpg y landing-escritorio-1.jpg'}, más las de una página con un control que falla. Corrige y vuelve a revisar. Como mucho 1 ronda de mejora visual después del primer pase sin errores (la revisión se puede correr ${MAX_REVISIONES} veces en total).`,
    '4. Cierra con un resumen de 3 a 6 líneas.');
  return L.join('\n');
}


/** La sección del molde: qué es, dónde están sus capturas, su ficha resumida y sus fuentes. */
export function seccionMolde(molde: Referencia, fuentes: FuenteMolde[], id: string, dirTrabajo: string): string[] {
  const L: string[] = [];
  let f: Partial<FichaMolde> = {};
  try { f = leerJson<FichaMolde>(molde.fichaMolde!); } catch { /* sin ficha: quedan las capturas */ }
  L.push('## Molde: la página tiene que parecerse a esta', '',
    `La persona eligió **${molde.url}** como molde ("Que se parezca a esta"). Aquí **no** aplica la regla de diseño nuevo ni la de no repetir el último evento: replica su forma y cambia solo el contenido (ver "Cuando hay un molde" en tus instrucciones).`,
    `${molde.propia ? 'Es una página de Renaser: puedes retomar sus frases.' : 'Es de un tercero: nunca sus textos, logos ni imágenes, ni enlaces a sus archivos.'}`, '',
    `- Capturas pantalla por pantalla (mosaicos): ${molde.capturas.join(', ')}`,
    ...(molde.pantallas ? [`- Primeras pantallas sueltas: ${[...molde.pantallas.movil, ...molde.pantallas.escritorio].join(', ')}`] : []),
    `- Ficha completa: ${molde.fichaMolde}`);
  if (f.secciones?.length) {
    L.push('', `Secciones del molde en orden (escritorio, ${f.alto_total ?? '?'} px de alto):`);
    f.secciones.forEach((s, i) => L.push(`${i + 1}. ${s.tipo}${s.titulo ? ` — «${s.titulo}»` : ''} · ${s.alto} px · fondo ${s.fondo} · ${s.columnas} col. · ${s.imagenes} imagen(es) · texto ${s.alineacion}`));
  }
  if (f.escala) {
    L.push('', 'Escala tipográfica del molde (escritorio):');
    for (const [k, v] of Object.entries(f.escala)) if (v) L.push(`- ${k}: ${v.familia} ${v.tamano} / peso ${v.peso} / interlineado ${v.interlineado} / espaciado ${v.espaciado}${v.mayusculas ? ' / MAYÚSCULAS' : ''}`);
  }
  if (f.colores_fondo?.length) L.push('', `Fondos dominantes (por superficie): ${f.colores_fondo.join(' · ')}`);
  if (f.colores_texto?.length) L.push(`Colores de texto: ${f.colores_texto.join(' · ')}`);
  if (f.radios?.length) L.push(`Radios: ${f.radios.join(' · ')}`);
  if (f.tinte_fotos?.length) L.push(`Tratamiento de fotos (filtros / mezcla): ${f.tinte_fotos.join(' · ')}`);
  if (f.botones?.length) L.push(`Botones: ${f.botones.map(b => `«${b.texto}» fondo ${b.fondo}, texto ${b.color}, radio ${b.radio}, relleno ${b.relleno}, ${b.borde}`).join(' | ')}`);
  L.push('', 'Fuentes del molde:');
  if (!fuentes.length) L.push('- No se identificó una fuente propia: usa la que se ve en las capturas, con una de Google Fonts ya alojada en el evento si la hay, o una pila del sistema.');
  for (const fu of fuentes) {
    if (fu.enGoogle) L.push(`- "${fu.familia}": ya está descargada en el evento. Pega esto al inicio de tema.css:`, '```css', ...fontFace(fu), '```');
    else L.push(`- "${fu.familia}" no está en Google Fonts (no se puede alojar). Usa la más parecida: ${fu.sugerencia}. Si necesitas que se descargue, dilo en tu resumen.`);
  }
  if (f.animaciones) L.push(...lineasAnimaciones(f.animaciones, f.secciones ?? []));
  L.push('', `En cada revisión se arman ${path.join(dirTrabajo, 'capturas', 'comparacion-movil.jpg')} y comparacion-escritorio.jpg (arriba el molde, abajo tu página). Míralos y acerca el resultado al molde antes de terminar.`);
  return L;
}
