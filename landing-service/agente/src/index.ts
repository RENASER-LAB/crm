/**
 * generar(): del brief a las páginas del evento, revisadas y exportadas. Lo usa el panel y la CLI.
 * Recorrido: validar → medios → referencias → diseñar (Codex de OpenAI o simulado) → revisar → exportar con Pixel real.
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
import { hojaDeFotos, type FotoHoja } from './hoja.ts';
import { fotosDelMolde, type InformeFotosMolde, type MotorFotosMolde } from './fotos-molde.ts';
import { copiarDiseno, eventoParecido, type Parecido } from './parecido.ts';
import { revisar } from './revisar/revisar.ts';
import { exportar } from './exportar.ts';
import { guardarVersion, versionActual } from './versiones.ts';
import { escribirJson, leerJson, rutas } from './rutas.ts';
import { tokensVacios, type Tokens } from './costo.ts';
import { motorQaReal, motorQaSimulado, pasadaQa, qaVisualActivo, type InformeQa, type MotorQa } from './qa-visual.ts';

export interface OpcionesGenerarAgente extends OpcionesGenerar {
  /** No llama al modelo: copia el ejemplo o escribe una landing mínima. */
  simular?: boolean;
  /** Carpeta contra la que se resuelven las rutas relativas de los medios del brief (por defecto, la raíz). */
  baseMedios?: string;
  /** PUBLIC_REGISTRO_URL de la exportación final. */
  registroUrl?: string;
  /** Para pruebas: reemplaza la sesión de diseño. */
  disenador?: (prompt: string, id: string) => Promise<ResultadoDiseno>;
  /**
   * Fotos del ponente al estilo del molde (fotos-molde.ts): `false` las apaga; un motor reemplaza a Codex (pruebas).
   * Por defecto se crean con la suscripción de ChatGPT, salvo en `simular` (que no llama a modelos).
   */
  fotosMolde?: false | MotorFotosMolde;
  /**
   * QA visual al terminar (qa-visual.ts): `false` la apaga; un motor reemplaza a Codex (pruebas). Por defecto corre
   * con la suscripción de ChatGPT, salvo con RN_QA_VISUAL=0; en `simular` o con `disenador` el motor es simulado.
   */
  qaVisual?: false | MotorQa;
}

const sumarTokens = (a: Tokens, b: Tokens): Tokens => ({ entrada: a.entrada + b.entrada, salida: a.salida + b.salida, cache_lectura: a.cache_lectura + b.cache_lectura, cache_escritura: a.cache_escritura + b.cache_escritura });

export const PRESUPUESTO_POR_DEFECTO = Number(process.env.PRESUPUESTO_USD) || 2.5;

const MOTIVO_CORTE: Record<string, string> = {
  sin_saldo: 'se acabó el saldo de OpenAI', tope: 'se llegó al tope de pasos del diseño',
  saturado: 'OpenAI dejó de responder', clave: 'OpenAI rechazó la clave, la sesión de ChatGPT o el modelo',
};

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
  let parecido: (Parecido & { copiados?: string[] }) | null = null;
  let fotosMolde: InformeFotosMolde | null = null;
  let qaVisual: InformeQa | null = null;
  const informe = (estado: 'listo' | 'fallo', mensaje: string, extra: Partial<Informe> = {}): Informe => {
    const inf: Informe = {
      evento: id, version, estado, mensaje, controles: [], avisos, rondas: diseno.revisiones,
      tokens: diseno.tokens, costo_usd: diseno.costo_usd, capturas: [], salida: r.salida, zip: r.zip,
      ...(estado === 'fallo' ? { etapa_fallo: etapa } : {}), ...(diseno.causa ? { causa: diseno.causa } : {}), ...extra,
    };
    if (/^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(id)) escribirJson(path.join(r.trabajo, 'informe.json'), { ...inf, diseno: { turnos: diseno.turnos, skill: diseno.skillCargada, hilo: diseno.hilo ?? null, denegaciones: diseno.denegaciones, resumen: diseno.resumen, costo_sdk_usd: diseno.costo_sdk_usd, escrituras: diseno.escrituras ?? 0, partio_de: parecido ? { evento: parecido.evento, mismo_molde: parecido.mismoMolde, copiados: parecido.copiados?.length ?? 0 } : null }, fotos_molde: fotosMolde, qa_visual: qaVisual });
    avance(estado, mensaje);
    return inf;
  };
  const cancelado = () => o.signal?.aborted;

  try {
    avance('validando');
    const prep = prepararBrief(entrada, { esCambio: !!o.cambios, retomar: o.retomar });
    // Un intento anterior que se cortó dejó su avance: el agente sigue desde ahí.
    const retomando = !o.cambios && !!o.retomar && fs.existsSync(path.join(r.evento, 'landing/Landing.astro'));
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
      // Fotos del ponente con la composición de las fotos de personas del molde. Si no se puede, sigue con las reales.
      if (o.fotosMolde !== false && (!o.simular || o.fotosMolde)) {
        const fm = await fotosDelMolde({
          id, prep, molde, medios, avisos, soloReutilizar: !!o.cambios, signal: o.signal,
          ...(o.fotosMolde ? { motor: o.fotosMolde } : {}), alProgreso: t => o.alEtapa?.('referencias', t),
        });
        fotosMolde = fm.informe;
        if (fm.medios.length) { medios.push(...fm.medios); escribirJson(path.join(r.trabajo, 'medios.json'), medios); }
      }
    }
    if (cancelado()) return informe('fallo', 'Se canceló.');

    // Hoja de contactos: primero las fotos del molde (para que no queden fuera del tope), después el resto.
    const deTipo = (m: Medio) => (m.molde ? `IA · ${m.molde.rol === 'portada' ? 'portada' : 'quien dirige'} del molde` : m.grupo === 'ponente' ? `${m.ponente} · evento` : m.grupo === 'ia' ? 'IA · nunca en galería' : 'público');
    const fotosHoja: FotoHoja[] = [
      ...[...medios.filter(m => m.tipo === 'imagen' && m.molde), ...medios.filter(m => m.tipo === 'imagen' && !m.molde)].map(m => ({ archivo: path.join(r.evento, 'medios', m.nombre), nombre: m.nombre, detalle: deTipo(m) })),
      ...medios.filter(m => m.poster).map(m => ({ archivo: path.join(r.evento, 'medios', m.poster!), nombre: m.poster!, detalle: `póster de ${m.nombre}` })),
      ...prep.marca.ponentes.filter(p => prep.brief.ponentes.includes(p.id)).flatMap(p => p.fotos.map(f => ({ archivo: path.join(r.raiz, f), nombre: f, detalle: `${p.nombre.split(' ')[0]} · marca` }))),
    ];
    const hojaFotos = await hojaDeFotos(fotosHoja, path.join(r.trabajo, 'hoja-fotos.jpg')).catch(() => null);

    avance('disenando');
    // El evento anterior más parecido: con el mismo molde se copia su diseño y el agente solo lo adapta.
    if (!o.cambios) {
      parecido = eventoParecido(prep.brief, prep.secciones);
      if (parecido?.mismoMolde && !retomando) {
        parecido = { ...parecido, copiados: copiarDiseno(parecido.evento, prep.brief) };
        o.alEtapa?.('disenando', `Partiendo del diseño de ${parecido.evento} (mismo molde)`);
      }
    }
    const prompt = promptUsuario({
      prep, medios, referencias, fuentesMolde, temaAnterior: buscarTemaAnterior(id),
      hayEjemplo: fs.existsSync(path.join(r.eventos, 'ejemplo/landing/Landing.astro')) && id !== 'ejemplo',
      cambios: o.cambios, pagina: o.pagina, versionAnterior, hojaFotos, parecido, retomando,
    });
    fs.writeFileSync(path.join(r.trabajo, 'prompt.md'), prompt);
    diseno = o.disenador ? await o.disenador(prompt, id)
      : o.simular ? simularDiseno(prep)
      : await disenar({ id, prompt, presupuestoUsd: o.presupuestoUsd ?? PRESUPUESTO_POR_DEFECTO, signal: o.signal, alProgreso: t => o.alEtapa?.('disenando', t) });
    if (!diseno.skillCargada && !o.simular && !o.disenador) avisos.push('La skill de diseño no se cargó en la sesión.');
    // Si el diseño se cortó (saldo, tope) después de escribir algo, se revisa lo que alcanzó a hacer:
    // si pasa la revisión, se entrega con un aviso en vez de perder lo ya pagado.
    const rescate = !diseno.ok && !!diseno.causa && (diseno.escrituras ?? 0) > 0 && fs.existsSync(path.join(r.evento, 'landing/Landing.astro'));
    if (!diseno.ok && !rescate) return informe('fallo', diseno.mensaje);
    if (rescate) o.alEtapa?.('disenando', 'El diseño se cortó: reviso lo que alcanzó a hacer');

    avance('revisando');
    const revisarAhora = () => revisar(id, { registrar: t => o.alEtapa?.('revisando', t) });
    let rev = await revisarAhora();
    let extra = { controles: rev.controles, capturas: rev.capturas };
    if (!rev.ok) {
      avisos.push(...rev.avisos);
      const malos = rev.controles.filter(c => c.bloquea && !c.ok).map(c => c.nombre.toLowerCase());
      if (rescate) return informe('fallo', `${diseno.mensaje} Lo que alcanzó a hacer no pasó la revisión (${malos.join(', ')}).`, extra);
      return informe('fallo', `Las páginas no pasaron la revisión: ${malos.join(', ')}.`, extra);
    }
    // QA visual: una IA mira las capturas (celular y escritorio) y, si encuentra algo, el agente hace una ronda de
    // arreglos y se vuelve a revisar. Nunca hace fallar la generación por sí sola.
    if (o.qaVisual !== false && qaVisualActivo() && !cancelado()) {
      const motor = o.qaVisual || (o.simular || o.disenador ? motorQaSimulado : await motorQaReal());
      const qa = await pasadaQa({
        id, rev, motor, avisos, signal: o.signal, alProgreso: t => o.alEtapa?.('revisando', t), revisar: revisarAhora,
        corregir: p => o.disenador ? o.disenador(p, id)
          : o.simular ? Promise.resolve({ ok: true, mensaje: 'Arreglos simulados (sin modelo).', turnos: 0, revisiones: 0, escrituras: 0, tokens: tokensVacios(), costo_usd: 0, costo_sdk_usd: 0, skillCargada: false, denegaciones: [], resumen: '' })
          : disenar({ id, prompt: p, presupuestoUsd: o.presupuestoUsd ?? PRESUPUESTO_POR_DEFECTO, signal: o.signal, alProgreso: t => o.alEtapa?.('revisando', t) }),
      });
      qaVisual = qa.informe;
      for (const d of qa.disenos) diseno = { ...diseno, tokens: sumarTokens(diseno.tokens, d.tokens), costo_usd: Math.round((diseno.costo_usd + d.costo_usd) * 1e4) / 1e4, revisiones: diseno.revisiones + d.revisiones, denegaciones: [...diseno.denegaciones, ...d.denegaciones] };
      rev = qa.rev;
      extra = { controles: rev.controles, capturas: rev.capturas };
      if (!rev.ok) { avisos.push(...rev.avisos); return informe('fallo', `Las páginas no pasaron la revisión después de los arreglos visuales: ${rev.controles.filter(c => c.bloquea && !c.ok).map(c => c.nombre.toLowerCase()).join(', ')}.`, extra); }
    }
    avisos.push(...rev.avisos);
    if (rescate) avisos.unshift(`El diseño se cortó antes de terminar (${MOTIVO_CORTE[diseno.causa!] ?? diseno.causa})${o.cambios ? ' y el cambio pudo quedar a medias' : ''}. Las páginas pasaron la revisión automática: míralas antes de publicarlas.`);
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
