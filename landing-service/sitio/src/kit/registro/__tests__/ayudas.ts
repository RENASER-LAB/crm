import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { Cuestionario } from '@rn/contratos';
import { vi } from 'vitest';
import type { ConfigMotor, Entorno } from '../motor';

// Las pruebas corren desde sitio/; la raíz del repositorio está un nivel arriba.
const raiz = `${resolve(process.cwd(), '..')}/`;
export const plantilla = (nombre: string) => Cuestionario.parse(JSON.parse(readFileSync(`${raiz}marca/cuestionarios/${nombre}.json`, 'utf8')));

export const AHORA = Date.parse('2026-10-01T12:00:00-05:00');
export const FIN = Date.parse('2026-11-14T21:00:00-05:00');

export function config(over: Partial<ConfigMotor> = {}): ConfigMotor {
  return {
    evento: 'alquimia-aqp-nov-2026', pagina: 'registro', campana: 'Alquimia para Crear Riqueza',
    cuestionario: plantilla('alquimia-filtro'), filtro: true, registroUrl: 'https://registros.example/api', base: '/',
    prefijo: 'Alquimia_Nov', sesiones: [{ id: 'aqp', etiqueta: 'Arequipa · sábado 14 de noviembre · 6:00 p. m.' }],
    finEvento: FIN, privacidad: true, ...over,
  };
}

export function almacen() {
  const m = new Map<string, string>();
  return { m, getItem: (k: string) => (m.has(k) ? m.get(k)! : null), setItem: (k: string, v: string) => void m.set(k, String(v)), removeItem: (k: string) => void m.delete(k) };
}

export function entorno(over: Partial<Entorno> = {}) {
  let n = 0;
  const enviados: any[] = [];
  const pixel: [string, string, string?][] = [];
  const navegaciones: string[] = [];
  const etapas: string[] = [];
  const info = vi.fn(), warn = vi.fn();
  const env: Entorno = {
    fetch: vi.fn(async (_u: string, i: RequestInit) => { enviados.push(JSON.parse(String(i.body))); return { ok: true, status: 200 }; }),
    sesion: almacen(), local: almacen(),
    uuid: () => `00000000-0000-4000-8000-${String(++n).padStart(12, '0')}`,
    ahora: () => AHORA,
    consola: { info, warn },
    rastreo: { utm: () => ({ source: 'facebook', campaign: 'alquimia' }), fbclid: () => 'abc123', fbp: () => 'fb.1.1700000000000.123', fbc: () => null },
    pixel: { estandar: (nombre, _d, id) => void pixel.push(['estandar', nombre, id]), personalizado: nombre => void pixel.push(['personalizado', nombre]), etapa: d => void etapas.push(d) },
    navegar: u => void navegaciones.push(u),
    esperaReintento: 0,
    ...over,
  };
  return { env, enviados, pixel, etapas, navegaciones, info, warn };
}

/** Llena el cuestionario alquimia-filtro con respuestas que califican, salvo lo que se cambie. */
export const RESPUESTAS_OK: Record<string, string> = {
  consciente: 'Sí, completamente',
  situacion: 'Tengo un emprendimiento en crecimiento o etapa inicial.',
  tiempo_siguiendo: 'Más de 1 año',
  inversion_previa: 'Unos 2000 soles en cursos.',
  motivo: 'Quiero ordenar mi negocio.',
  imagen: 'Sí, autorizo el uso de mi imagen, voz y participación.',
  compromiso: 'Estoy 100% seguro y comprometido(a)',
  confirmacion: 'contestare',
};
