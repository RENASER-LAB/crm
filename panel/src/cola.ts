/** Cola de un trabajo a la vez. Cada trabajo llama a generar() y va guardando el estado. */
import { randomUUID } from 'node:crypto';
import path from 'node:path';
import type { Brief, Generar, OpcionesGenerar } from '@rn/contratos';
import { guardarEstado, leerEstado, TEXTO_ETAPA, type EstadoEvento } from './estado.ts';
import { copiarCarpeta, existe, leerJSON, type Rutas } from './rutas.ts';
import type { Exportar } from './exportar.ts';

interface Pedido { trabajo_id: string; evento: string; tipo: 'crear' | 'cambios'; brief: Brief; opciones: OpcionesGenerar }

export class Cola {
  private pendientes: Pedido[] = [];
  private enCurso: Pedido | null = null;
  private control: AbortController | null = null;
  /** trabajo_id -> evento */
  readonly trabajos = new Map<string, string>();

  constructor(private r: Rutas, private generar: () => Promise<Generar>, private exportar: Exportar, private log: (m: string) => void = console.log) {}

  /** Eventos que el editor visual está guardando: mientras tanto no se encola nada para ellos. */
  private bloqueos = new Set<string>();
  ocupado(evento: string) { return this.bloqueos.has(evento) || this.enCurso?.evento === evento || this.pendientes.some(p => p.evento === evento); }
  /** Corre `fn` con el evento bloqueado. Devuelve null si ya estaba ocupado. */
  async conBloqueo<T>(evento: string, fn: () => Promise<T>): Promise<T | null> {
    if (this.ocupado(evento)) return null;
    this.bloqueos.add(evento);
    try { return await fn(); } finally { this.bloqueos.delete(evento); }
  }

  async encolar(evento: string, tipo: 'crear' | 'cambios', brief: Brief, opciones: OpcionesGenerar = {}): Promise<string> {
    const trabajo_id = `t-${Date.now().toString(36)}-${randomUUID().slice(0, 6)}`;
    const ahora = new Date().toISOString();
    const previo = await leerEstado(this.r, evento);
    const e: EstadoEvento = {
      evento, trabajo_id, tipo, etapa: 'en_cola', mensaje: TEXTO_ETAPA.en_cola,
      historial: [{ etapa: 'en_cola', mensaje: TEXTO_ETAPA.en_cola, en: ahora }],
      creado_en: ahora, actualizado_en: ahora, version: previo?.version ?? 0, informe: previo?.informe,
      ...(opciones.cambios ? { cambios: { texto: opciones.cambios, pagina: opciones.pagina } } : {}),
    };
    await guardarEstado(this.r, e);
    this.trabajos.set(trabajo_id, evento);
    this.pendientes.push({ trabajo_id, evento, tipo, brief, opciones });
    void this.siguiente();
    return trabajo_id;
  }

  /** Espera a que la cola quede vacía (para pruebas). */
  async vaciar() { while (this.enCurso || this.pendientes.length) await new Promise(r => setTimeout(r, 20)); }

  detener() { this.control?.abort(); this.pendientes = []; }

  private async siguiente() {
    if (this.enCurso || !this.pendientes.length) return;
    const p = (this.enCurso = this.pendientes.shift()!);
    this.control = new AbortController();
    let estado = (await leerEstado(this.r, p.evento))!;
    const avanzar = async (cambio: Partial<EstadoEvento>) => {
      estado = { ...estado, ...cambio, historial: cambio.etapa ? [...estado.historial, { etapa: cambio.etapa, mensaje: cambio.mensaje ?? TEXTO_ETAPA[cambio.etapa], en: new Date().toISOString() }] : estado.historial };
      await guardarEstado(this.r, estado);
    };
    try {
      // Antes de un cambio, se guarda la versión actual para poder volver a verla.
      const dirSalida = path.join(this.r.salida, p.evento);
      if (p.tipo === 'cambios' && estado.version > 0 && await existe(dirSalida))
        await copiarCarpeta(dirSalida, path.join(this.r.trabajo, p.evento, 'versiones-salida', String(estado.version)));
      const generar = await this.generar();
      let cola: Promise<void> = Promise.resolve();
      const informe = await generar(p.brief, {
        ...p.opciones, signal: this.control.signal,
        alEtapa: (etapa, mensaje) => { cola = cola.then(() => avanzar({ etapa, mensaje: mensaje || TEXTO_ETAPA[etapa] })); },
      });
      await cola;
      // La URL de registros no está en el brief: si existe, se vuelve a exportar con ella.
      const panel = await leerJSON<{ registro_url?: string | null }>(path.join(this.r.trabajo, p.evento, 'panel.json'));
      if (informe.estado === 'listo' && panel?.registro_url) {
        const res = await this.exportar(p.evento, { registroUrl: panel.registro_url, pixel: 'real' });
        if (!res.ok) this.log(`No pude volver a exportar ${p.evento} con la URL de registros:\n${res.salida}`);
      }
      const ok = informe.estado === 'listo';
      await avanzar({ etapa: ok ? 'listo' : 'fallo', mensaje: ok ? TEXTO_ETAPA.listo : informe.mensaje || TEXTO_ETAPA.fallo, informe, version: ok ? informe.version : estado.version, cambios: undefined });
    } catch (err) {
      this.log(`Falló ${p.evento}: ${(err as Error).stack ?? err}`);
      await avanzar({ etapa: 'fallo', mensaje: `Algo falló: ${(err as Error).message}`, cambios: undefined });
    } finally {
      this.enCurso = null; this.control = null;
      void this.siguiente();
    }
  }
}
