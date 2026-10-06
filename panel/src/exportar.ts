/** Vuelve a exportar un evento sin pasar por el agente (cambios de preguntas, URL de registros). */
import { spawn } from 'node:child_process';

export interface OpcionesExportar { registroUrl?: string | null; pixel?: 'real' | 'stub' }
export type Exportar = (evento: string, op?: OpcionesExportar) => Promise<{ ok: boolean; salida: string }>;

export function exportadorReal(dirSitio: string): Exportar {
  return (evento, op = {}) => new Promise(resolve => {
    const args = ['run', 'exportar', '--', evento, '--pixel', op.pixel ?? 'real'];
    if (op.registroUrl) args.push('--registro-url', op.registroUrl);
    const p = spawn('npm', args, { cwd: dirSitio, env: process.env });
    let salida = '';
    p.stdout.on('data', d => (salida += d));
    p.stderr.on('data', d => (salida += d));
    p.on('error', e => resolve({ ok: false, salida: String(e) }));
    p.on('close', code => resolve({ ok: code === 0, salida: salida.slice(-4000) }));
  });
}
