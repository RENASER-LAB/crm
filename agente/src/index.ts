/**
 * generar(): del brief a las páginas del evento, revisadas y exportadas. Lo usa el panel y la CLI.
 * Recorrido: validar → medios → referencias → diseñar (Agent SDK o simulado) → revisar → exportar con Pixel real.
 */
import fs from 'node:fs';
import path from 'node:path';
import type { Brief, Etapa, Generar, Informe, OpcionesGenerar } from '@rn/contratos';
import { ErrorBrief, escribirDatos, prepararBrief } from './brief.ts';
import { prepararMedios, type Medio } from './medios.ts';
import { capturarReferencias, referenciasDeMarca, type Referencia } from './referencias.ts';
import { descargarFuentesMolde, familiasDelMolde, type FuenteMolde } from './fuentes.ts';
import { disenar, type ResultadoDiseno } from './disenar.ts';
import { simularDiseno } from './simular.ts';
import { buscarTemaAnterior, promptUsuario } from './prompt.ts';
import { revisar } from './revisar/revisar.ts';
import { exportar } from './exportar.ts';
import { guardarVersion, versionActual } from './versiones.ts';
import { escribirJson, leerJson, rutas } from './rutas.ts';
import { tokensVacios } from './costo.ts';

export interface OpcionesGenerarAgente extends OpcionesGenerar {
  /** No llama al modelo: copia el ejemplo o escribe una landing mínima. */
  simular?: boolean;
  /** Carpeta contra la que se resuelven las rutas relativas de los medios del brief (por defecto, la raíz). */
  baseMedios?: string;
  /** PUBLIC_REGISTRO_URL de la exportación final. */
  registroUrl?: string;
  /** Para pruebas: reemplaza la sesión de diseño. */
  disenador?: (prompt: string, id: string) => Promise<ResultadoDiseno>;
}

export const PRESUPUESTO_POR_DEFECTO = Number(process.env.PRESUPUESTO_USD) || 6;

const MENSAJES: Record<Etapa, string> = {
  validando: 'Revisando los datos del evento', medios: 'Preparando tus fotos', referencias: 'Mirando tus referencias',
  disenando: 'Diseñando las páginas', revisando: 'Revisando que todo funcione', exportando: 'Preparando el HTML',
  listo: 'Listo', fallo: 'Algo falló',
};

export async function generar(entrada: Brief, opciones: OpcionesGenerarAgente = {}): Promise<Informe> {
  const o = opciones;
  let etapa: Etapa = 'validando';
  const avance = (e: Etapa, extra?: string) => { etapa = e; o.alEtapa?.(e, extra ?? MENSAJES[e]); };
  const id = (entrada as { evento?: string })?.evento ?? 'sin-id';
  const r = rutas(id);
  const avisos: string[] = [];
  let diseno: ResultadoDiseno = { ok: false, mensaje: '', turnos: 0, revisiones: 0, tokens: tokensVacios(), costo_usd: 0, costo_sdk_usd: 0, skillCargada: false, denegaciones: [], resumen: '' };
  let version = versionActual(id);
  const informe = (estado: 'listo' | 'fallo', mensaje: string, extra: Partial<Informe> = {}): Informe => {
    const inf: Informe = {
      evento: id, version, estado, mensaje, controles: [], avisos, rondas: diseno.revisiones,
      tokens: diseno.tokens, costo_usd: diseno.costo_usd, capturas: [], salida: r.salida, zip: r.zip,
      ...(estado === 'fallo' ? { etapa_fallo: etapa } : {}), ...extra,
    };
    if (/^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(id)) escribirJson(path.join(r.trabajo, 'informe.json'), { ...inf, diseno: { turnos: diseno.turnos, skill: diseno.skillCargada, denegaciones: diseno.denegaciones, resumen: diseno.resumen, costo_sdk_usd: diseno.costo_sdk_usd } });
    avance(estado, mensaje);
    return inf;
  };
  const cancelado = () => o.signal?.aborted;

  try {
    avance('validando');
    const prep = prepararBrief(entrada, { esCambio: !!o.cambios });
    let versionAnterior: string | undefined;
    if (o.cambios) { const v = guardarVersion(id); versionAnterior = v.carpeta; version = v.numero + 1; }
    avisos.push(...prep.avisos);
    escribirDatos(prep);
    escribirJson(path.join(r.trabajo, 'brief.json'), prep.brief);
    escribirJson(path.join(r.trabajo, 'secciones.json'), prep.secciones);
    if (cancelado()) return informe('fallo', 'Se canceló.');

    avance('medios');
    const medios: Medio[] = await prepararMedios(prep.brief, path.join(r.evento, 'medios'), o.baseMedios ?? r.raiz, avisos);
    escribirJson(path.join(r.trabajo, 'medios.json'), medios);
    if (cancelado()) return informe('fallo', 'Se canceló.');

    avance('referencias');
    const dirRefs = path.join(r.trabajo, 'referencias');
    const previas = o.cambios && fs.existsSync(path.join(dirRefs, 'referencias.json')) ? leerJson<Referencia[]>(path.join(dirRefs, 'referencias.json')) : null;
    const referencias = previas ?? [
      ...referenciasDeMarca(prep.brief.campana),
      ...await capturarReferencias(prep.brief.referencias, dirRefs, prep.marca.dominios_propios, avisos, o.signal),
    ];
    escribirJson(path.join(dirRefs, 'referencias.json'), referencias);
    // El molde ("Que se parezca a esta"): sus fuentes las baja el código, porque el agente no tiene red.
    const molde = referencias.find(x => x.modo === 'modelo' && x.fichaMolde) ?? null;
    if (prep.brief.referencias.some(x => x.modo === 'modelo') && !molde) avisos.push('No se pudo capturar la página molde: el diseño se hizo solo con la base de la marca.');
    let fuentesMolde: FuenteMolde[] = [];
    const fFuentes = path.join(dirRefs, 'fuentes.json');
    if (molde) {
      fuentesMolde = o.cambios && fs.existsSync(fFuentes) ? leerJson<FuenteMolde[]>(fFuentes)
        : await descargarFuentesMolde(familiasDelMolde(leerJson(molde.fichaMolde!)), r.evento).catch(() => []);
      escribirJson(fFuentes, fuentesMolde);
      for (const fu of fuentesMolde.filter(x => !x.enGoogle)) avisos.push(`La fuente del molde "${fu.familia}" no está en Google Fonts: se sugirió ${fu.sugerencia}.`);
    }
    if (cancelado()) return informe('fallo', 'Se canceló.');

    avance('disenando');
    const prompt = promptUsuario({
      prep, medios, referencias, fuentesMolde, temaAnterior: buscarTemaAnterior(id),
      hayEjemplo: fs.existsSync(path.join(r.eventos, 'ejemplo/landing/Landing.astro')) && id !== 'ejemplo',
      cambios: o.cambios, pagina: o.pagina, versionAnterior,
    });
    fs.writeFileSync(path.join(r.trabajo, 'prompt.md'), prompt);
    diseno = o.disenador ? await o.disenador(prompt, id)
      : o.simular ? simularDiseno(prep)
      : await disenar({ id, prompt, presupuestoUsd: o.presupuestoUsd ?? PRESUPUESTO_POR_DEFECTO, signal: o.signal, alProgreso: t => o.alEtapa?.('disenando', t) });
    if (!diseno.skillCargada && !o.simular && !o.disenador) avisos.push('La skill de diseño no se cargó en la sesión.');
    if (!diseno.ok) return informe('fallo', diseno.mensaje);

    avance('revisando');
    const rev = await revisar(id, { registrar: t => o.alEtapa?.('revisando', t) });
    avisos.push(...rev.avisos);
    const extra = { controles: rev.controles, capturas: rev.capturas };
    if (!rev.ok) {
      const malos = rev.controles.filter(c => c.bloquea && !c.ok).map(c => c.nombre.toLowerCase());
      return informe('fallo', `Las páginas no pasaron la revisión: ${malos.join(', ')}.`, extra);
    }
    rev.controles.filter(c => !c.bloquea && !c.ok).forEach(c => avisos.push(`${c.nombre}: ${c.detalle ?? 'revisar'}`));

    avance('exportando');
    const ex = await exportar(id, { pixel: 'real', registroUrl: o.registroUrl ?? process.env.RN_REGISTRO_URL, signal: o.signal });
    if (!ex.ok) return informe('fallo', 'No se pudo preparar el HTML final.', extra);
    if (!fs.existsSync(ex.zip)) avisos.push('La exportación no dejó el .zip.');
    return informe('listo', `Listo: ${Object.keys(prep.secciones).length} landing(s)${prep.cuestionario ? ', cuestionario' : ''} y gracias.`, extra);
  } catch (e) {
    if (e instanceof ErrorBrief) { avisos.push(...e.errores); return informe('fallo', `Hay que corregir el brief: ${e.errores.join('; ')}`); }
    return informe('fallo', cancelado() ? 'Se canceló.' : `Error inesperado: ${(e as Error).message.split('\n')[0]}`);
  }
}

/** generar cumple la interfaz que usa el panel (contratos/src/generar.ts). */
export const generarContrato: Generar = generar;

export { revisar } from './revisar/revisar.ts';
export { decidir } from './permisos.ts';
export { costoUsd, PRECIOS } from './costo.ts';
