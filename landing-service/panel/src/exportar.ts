/** Vuelve a exportar un evento sin pasar por el agente (cambios de preguntas, URL de registros). */
import { spawn } from 'node:child_process';

export interface OpcionesExportar {
  registroUrl?: string | null; pixel?: 'real' | 'stub';
  /** Para publicar en el CRM (specs/010): la base /l/<código>/v<n>/, el CRM y carpetas aparte (no pisan la salida normal). */
  base?: string; crmUrl?: string; dist?: string; salida?: string;
}
export type Exportar = (evento: string, op?: OpcionesExportar) => Promise<{ ok: boolean; salida: string }>;

export function exportadorReal(dirSitio: string): Exportar {
  return (evento, op = {}) => new Promise(resolve => {
    const args = ['run', 'exportar', '--', evento, '--pixel', op.pixel ?? 'real'];
    if (op.registroUrl) args.push('--registro-url', op.registroUrl);
    if (op.base) args.push('--base', op.base);
    if (op.crmUrl !== undefined) args.push('--crm-url', op.crmUrl);
    if (op.dist) args.push('--dist', op.dist);
    if (op.salida) args.push('--salida', op.salida);
    const p = spawn('npm', args, { cwd: dirSitio, env: process.env });
    let salida = '';
    p.stdout.on('data', d => (salida += d));
    p.stderr.on('data', d => (salida += d));
    p.on('error', e => resolve({ ok: false, salida: String(e) }));
    p.on('close', code => resolve({ ok: code === 0, salida: salida.slice(-4000) }));
  });
}
