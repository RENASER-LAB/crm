/**
 * Etapas del recorrido en el panel (contratos/src/embudo.ts): qué tiene la landing armada para que cada etapa se
 * dispare (las secciones data-seccion y el botón de WhatsApp, del HTML de salida/<evento>/; los pasos del
 * cuestionario; si hay link de pago) y lo que se puede elegir como disparador, con su nombre para la gente.
 */
import path from 'node:path';
import { promises as fs } from 'node:fs';
import { Cuestionario, Evento, MAX_NOMBRE_EVENTO, disparadoresPosibles, embudoDelEvento, etiquetaDisparador, faltaParaDisparar, tienePago, type Embudo, type LandingParaEtapas, type Marca } from '@rn/contratos';
import { leerJSON, type Rutas } from './rutas.ts';

async function htmlDe(dir: string): Promise<string[]> {
  const entradas = await fs.readdir(dir, { withFileTypes: true }).catch(() => []);
  const html: string[] = [];
  for (const e of entradas) {
    const p = path.join(dir, e.name);
    if (e.isDirectory() && e.name !== '_astro') html.push(...await htmlDe(p));
    else if (e.isFile() && e.name.endsWith('.html')) html.push(await fs.readFile(p, 'utf8'));
  }
  return html;
}

/** Lo que tiene la landing de este evento. Sin HTML armado, las secciones y el WhatsApp quedan sin saber (null). */
export async function landingDe(r: Rutas, id: string, e: Evento): Promise<LandingParaEtapas> {
  const html = await htmlDe(path.join(r.salida, id));
  const cuest = e.registro.modo === 'cuestionario' ? Cuestionario.safeParse(await leerJSON(path.join(r.eventos, id, 'registro', 'cuestionario.json'))) : null;
  const secciones = html.length ? [...new Set(html.flatMap(h => [...h.matchAll(/data-seccion="([a-z0-9_-]+)"/g)].map(m => m[1]!)))] : null;
  return {
    secciones,
    pasos: cuest?.success ? cuest.data.pasos.length : 0,
    filtro: e.registro.modo === 'cuestionario' && e.registro.filtro,
    conPago: tienePago(e),
    whatsapp: html.length ? html.some(h => /data-kit="whatsapp"|data-rn-contacto/.test(h)) : null,
  };
}

export interface Disparador { valor: string; etiqueta: string; grupo: string; falta: string | null }

/**
 * Los disparadores para elegir y, para cada uno, por qué no se dispararía (null = se dispara). Van también los
 * de `ademas` (las etapas que ya tiene el evento o la marca) aunque esta landing no los tenga, para avisarlo.
 */
export function disparadores(l: LandingParaEtapas | null, ademas: Embudo = []): Disparador[] {
  const lista: Disparador[] = disparadoresPosibles(l).map(d => ({ ...d, falta: l ? faltaParaDisparar(d.valor, l) : null }));
  for (const { disparador } of ademas) {
    if (!lista.some(d => d.valor === disparador)) lista.push({ valor: disparador, etiqueta: etiquetaDisparador(disparador), grupo: 'No está en esta landing', falta: l ? faltaParaDisparar(disparador, l) : null });
  }
  return lista;
}

/**
 * Con las etapas nuevas de la marca, las que en algún evento armado pasarían de 50 caracteres en el Pixel (su
 * prefijo + el nombre): ese evento ya no compilaría. Los eventos con etapas propias no cambian.
 */
export async function etapasLargasCon(r: Rutas, marca: Marca): Promise<string[]> {
  const ids = await fs.readdir(r.eventos).catch(() => []);
  const errores: string[] = [];
  for (const id of ids) {
    const e = Evento.safeParse(await leerJSON(path.join(r.eventos, id, 'evento.json')));
    if (!e.success || e.data.seguimiento.embudo) continue;
    for (const x of embudoDelEvento(e.data, marca)) {
      if (x.evento.length > MAX_NOMBRE_EVENTO) errores.push(`En ${id}, «${x.nombre}» va al Pixel como ${x.evento}, que pasa de ${MAX_NOMBRE_EVENTO} caracteres: acorta el nombre`);
    }
  }
  return errores;
}
