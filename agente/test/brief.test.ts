import fs from 'node:fs';
import path from 'node:path';
import { beforeEach, describe, expect, it } from 'vitest';
import { ErrorBrief, prepararBrief } from '../src/brief.ts';
import { briefBase, raizTemporal } from './ayuda.ts';

let raiz = '';
beforeEach(() => { raiz = raizTemporal(); });

const errores = (b: unknown, op = {}) => { try { prepararBrief(b, op); return []; } catch (e) { if (e instanceof ErrorBrief) return e.errores; throw e; } };

describe('preparar el brief', () => {
  it('acepta un brief válido y arma secciones y avisos', () => {
    const p = prepararBrief(briefBase({ variantes: ['landing', 'corta'] }));
    expect(p.evento.evento).toBe('prueba-dos');
    expect(p.cuestionario?.pasos).toHaveLength(2);
    expect(p.secciones.landing).toContain('portada');
    expect(p.secciones.landing).not.toContain('cifras');
    expect(p.avisos.join(' ')).toMatch(/cifras/);
    expect(p.secciones.corta.every(s => ['portada', 'para_quien', 'galeria', 'registro'].includes(s))).toBe(true);
  });
  it('rechaza fechas pasadas, ponentes que no existen y eventos repetidos', () => {
    expect(errores(briefBase({ sesiones: [{ id: 'aqp', ciudad: 'A', lugar: 'B', fecha: '2020-01-01', hora_inicio: '18:00', hora_fin: '21:00' }] })).join()).toMatch(/ya pasó/);
    expect(errores(briefBase({ ponentes: ['nadie'] })).join()).toMatch(/nadie/);
    expect(errores(briefBase({ evento: 'prueba' })).join()).toMatch(/Ya existe/);
    expect(errores(briefBase({ evento: 'prueba' }), { esCambio: true })).toEqual([]);
  });
  it('rechaza un cuestionario inválido y pide uno en modo cuestionario', () => {
    const malo = { titulo: 'x', pasos: [{ titulo: 'a', preguntas: [{ id: 'fuente', tipo: 'opcion_unica', etiqueta: 'x', opciones: [{ texto: 'solo una' }] }] }] };
    expect(errores(briefBase({ registro: { modo: 'cuestionario', cuestionario: malo } })).join()).toMatch(/nombre y el WhatsApp|2 opciones/);
    expect(errores(briefBase({ registro: { modo: 'cuestionario' } })).join()).toMatch(/Falta el cuestionario/);
    expect(prepararBrief(briefBase({ registro: { modo: 'corto' } })).cuestionario).toBeNull();
  });
  it('un evento de pago necesita entradas', () => {
    expect(errores(briefBase({ acceso: { tipo: 'pagado' } })).join()).toMatch(/entrada/);
  });
  it('no deja ids con rutas', () => {
    expect(errores(briefBase({ evento: '../fuera' })).join()).toMatch(/evento/);
    expect(fs.existsSync(path.join(raiz, 'fuera'))).toBe(false);
  });
});
