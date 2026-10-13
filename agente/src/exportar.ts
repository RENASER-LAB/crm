/** Llama a `npm run exportar -- <id>` del sitio (contrato del KIT). */
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import { rutas } from './rutas.ts';

export interface OpcionesExportar {
  pixel?: 'real' | 'stub'; base?: string; registroUrl?: string;
  /** Base del CRM (/api/intake). Sin esto, exportar usa RN_CRM_URL del entorno; '' lo apaga. */
  crmUrl?: string;
  signal?: AbortSignal; timeoutMs?: number;
}
export interface ResultadoExportar { ok: boolean; codigo: number | null; salida: string; zip: string; log: string }

export function correrEnSitio(args: string[], o: { signal?: AbortSignal; timeoutMs?: number } = {}): Promise<{ codigo: number | null; log: string }> {
  const r = rutas('x');
  return new Promise(resolve => {
    const hijo = spawn('npm', ['run', ...args], { cwd: r.sitio, env: { ...process.env, FORCE_COLOR: '0' }, signal: o.signal });
    let log = '';
    const agregar = (b: Buffer) => { log += b.toString(); if (log.length > 200_000) log = log.slice(-200_000); };
    hijo.stdout.on('data', agregar); hijo.stderr.on('data', agregar);
    const t = setTimeout(() => { hijo.kill('SIGTERM'); log += '\n[agente] Se cortó: tardó demasiado.'; }, o.timeoutMs ?? 5 * 60_000);
    hijo.on('error', e => { clearTimeout(t); resolve({ codigo: null, log: log + `\n${e.message}` }); });
    hijo.on('close', codigo => { clearTimeout(t); resolve({ codigo, log }); });
  });
}

export async function exportar(id: string, o: OpcionesExportar = {}): Promise<ResultadoExportar> {
  const r = rutas(id);
  const args = ['exportar', '--', id, '--pixel', o.pixel ?? 'stub'];
  if (o.base) args.push('--base', o.base);
  if (o.registroUrl) args.push('--registro-url', o.registroUrl);
  if (o.crmUrl !== undefined) args.push('--crm-url', o.crmUrl);
  const { codigo, log } = await correrEnSitio(args, o);
  return { ok: codigo === 0 && fs.existsSync(r.salida), codigo, salida: r.salida, zip: r.zip, log };
}
