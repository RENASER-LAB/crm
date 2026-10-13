/**
 * El generador real vive en agente/src/index.ts (otro paquete). Con RN_GENERADOR=agente-simulado usa
 * el agente sin llamar al modelo. Con RN_GENERADOR=simulado, o si el
 * agente no está, se usa un simulador que recorre las etapas y deja páginas de muestra en salida/,
 * para desarrollar y probar el panel sin gastar.
 */
import path from 'node:path';
import { promises as fs } from 'node:fs';
import { pathToFileURL } from 'node:url';
import { Marca, seccionesPosibles, type Brief, type Generar, type Informe, type Etapa } from '@rn/contratos';
import { leerJSON, type Rutas } from './rutas.ts';
import { comprimir } from './zip.ts';

export async function obtenerGenerador(r: Rutas, log: (m: string) => void = console.log, msSimulador = 700): Promise<{ generar: Generar; simulado: boolean }> {
  if (process.env.RN_GENERADOR !== 'simulado') {
    const entrada = path.join(r.raiz, 'agente', 'src', 'index.ts');
    try {
      const mod = await import(pathToFileURL(entrada).href);
      if (typeof mod.generar === 'function') {
        // RN_GENERADOR=agente-simulado: el recorrido real del agente (medios, referencias, revisión,
        // exportación) pero sin llamar al modelo. Sirve para probar todo de punta a punta sin gastar.
        if (process.env.RN_GENERADOR === 'agente-simulado')
          return { generar: ((b, o) => mod.generar(b, { ...o, simular: true })) as Generar, simulado: true };
        return { generar: mod.generar as Generar, simulado: false };
      }
      log('agente/src/index.ts no exporta generar(): uso el simulador.');
    } catch (e) {
      log(`No pude cargar el agente (${(e as Error).message.split('\n')[0]}): uso el simulador.`);
    }
  }
  return { generar: simulador(r, msSimulador), simulado: true };
}

const esperar = (ms: number, signal?: AbortSignal) => new Promise<void>((ok, mal) => {
  const t = setTimeout(ok, ms);
  signal?.addEventListener('abort', () => { clearTimeout(t); mal(new Error('cancelado')); }, { once: true });
});

const esc = (s: string) => s.replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]!));
function paginaMuestra(b: Brief, titulo: string, cuerpo: string, version: number) {
  const s = b.sesiones[0];
  return `<!doctype html><html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>${esc(titulo)}</title>
<style>body{margin:0;font:16px/1.5 system-ui,sans-serif;background:#07101f;color:#eef4ff}main{max-width:720px;margin:0 auto;padding:40px 20px;display:grid;gap:16px;text-align:center}
.e{font-size:.75rem;letter-spacing:.25em;text-transform:uppercase;color:#4fb3ff}h1{font-size:clamp(2rem,7vw,3.6rem);line-height:1;margin:0;text-transform:uppercase}
.b{display:inline-block;padding:14px 26px;border-radius:99px;background:#4fb3ff;color:#03132b;font-weight:700;text-decoration:none}.m{color:#9fb3d6}.av{border:1px dashed #4fb3ff;border-radius:12px;padding:10px;font-size:.85rem;color:#9fb3d6}</style></head>
<body><main><p class="av">Página de muestra del simulador (versión ${version}). El agente real genera el diseño.</p>
<p class="e">Evento presencial · ${esc(s.ciudad)}</p><h1>${esc(b.campana)}</h1><p class="m">${esc(s.fecha)} · ${esc(s.hora_inicio)} · ${esc(s.lugar)}</p>${cuerpo}</main></body></html>`;
}

/** Simulador: mismas etapas y mismo Informe que el agente, sin llamar a ningún modelo. */
export function simulador(r: Rutas, ms = 700): Generar {
  return async (brief, opciones = {}) => {
    const etapas: [Etapa, string][] = [
      ['validando', 'Revisando los datos'], ['medios', 'Revisando tus fotos'], ['referencias', 'Mirando tus referencias'],
      ['disenando', opciones.cambios ? 'Aplicando tus cambios' : 'Diseñando las páginas'], ['revisando', 'Revisando que todo funcione'], ['exportando', 'Preparando el HTML'],
    ];
    for (const [e, m] of etapas) { opciones.alEtapa?.(e, m); await esperar(ms, opciones.signal); }
    const marca = Marca.parse(await leerJSON(r.marca));
    const { avisos } = seccionesPosibles(brief, marca);
    const previo = await leerJSON<{ version?: number }>(path.join(r.trabajo, brief.evento, 'informe.json'));
    const version = opciones.cambios ? (previo?.version ?? 1) + 1 : 1;
    const dir = path.join(r.salida, brief.evento);
    await fs.rm(dir, { recursive: true, force: true });
    const escribir = async (rel: string, html: string) => { const p = path.join(dir, rel, 'index.html'); await fs.mkdir(path.dirname(p), { recursive: true }); await fs.writeFile(p, html); };
    const cta = brief.registro.modo === 'cuestionario' ? '<a class="b" href="registro/">Quiero asistir</a>' : '<a class="b" href="gracias/">Reservar mi lugar</a>';
    for (const v of brief.variantes) await escribir(v === 'landing' ? '' : v, paginaMuestra(brief, brief.campana, cta.replace('href="', `href="${v === 'landing' ? '' : '../'}`), version));
    if (brief.registro.modo === 'cuestionario') await escribir('registro', paginaMuestra(brief, 'Registro', '<p class="m">Aquí va el cuestionario por pasos.</p><a class="b" href="../gracias/">Enviar</a>', version));
    await escribir('gracias', paginaMuestra(brief, 'Gracias', '<p class="m">Felicidades. Ya casi estás a bordo.</p>', version));
    const zip = path.join(r.salida, `${brief.evento}.zip`);
    await comprimir(dir, zip);
    const informe: Informe = {
      evento: brief.evento, version, estado: 'listo', mensaje: 'Listo (simulación: no se llamó a la IA).',
      controles: [
        { id: 'build', nombre: 'Se compila sin errores', bloquea: true, ok: true },
        { id: 'pixel', nombre: 'El Pixel y el registro funcionan de punta a punta', bloquea: true, ok: true },
        { id: 'movil', nombre: 'Se ve bien en celular, sin scroll horizontal', bloquea: true, ok: true },
        { id: 'peso', nombre: 'Peso de la página dentro del límite', bloquea: true, ok: true },
      ],
      avisos, rondas: 1, tokens: { entrada: 0, salida: 0, cache_lectura: 0, cache_escritura: 0 }, costo_usd: 0,
      capturas: [], salida: dir, zip,
    };
    await fs.mkdir(path.join(r.trabajo, brief.evento), { recursive: true });
    await fs.writeFile(path.join(r.trabajo, brief.evento, 'informe.json'), JSON.stringify(informe, null, 2));
    return informe;
  };
}
