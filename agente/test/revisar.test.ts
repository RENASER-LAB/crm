import fs from 'node:fs';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { revisar, resumenRevision } from '../src/revisar/revisar.ts';
import { exportarFixture, raizTemporal } from './ayuda.ts';

const control = (res: Awaited<ReturnType<typeof revisar>>, id: string) => res.controles.find(c => c.id === id);

describe('revisión automática contra un sitio de prueba', () => {
  it('aprueba un sitio que cumple el contrato', async () => {
    const raiz = raizTemporal();
    exportarFixture(raiz);
    const res = await revisar('prueba', { omitirExportar: true });
    const malos = res.controles.filter(c => c.bloquea && !c.ok);
    expect(malos, JSON.stringify(malos, null, 2)).toEqual([]);
    expect(res.ok).toBe(true);
    for (const id of ['kit', 'datos', 'cta_visible', 'pixel_carga', 'movil_scroll', 'peso', 'dominios', 'consola', 'accesibilidad', 'relleno', 'cuestionario_calificado', 'cuestionario_no_calificado', 'pasado'])
      expect(control(res, id), id).toBeDefined();
    expect(fs.existsSync(path.join(raiz, 'trabajo/prueba/revision.json'))).toBe(true);
    expect(res.capturas.some(c => c.endsWith('landing-movil.png'))).toBe(true);
    expect(res.capturas.some(c => /registro-escritorio-1\.jpg$/.test(c))).toBe(true);
    expect(resumenRevision(res)).toMatch(/Revisión aprobada/);
  }, 180_000);

  it('marca relleno, imágenes sin alt, dominios ajenos y la falta del pie', async () => {
    const raiz = raizTemporal();
    exportarFixture(raiz);
    const f = path.join(raiz, 'salida/prueba/index.html');
    let html = fs.readFileSync(f, 'utf8');
    html = html.replace('Las plazas son limitadas.', 'Lorem ipsum dolor.').replace('<img alt="Público del evento"', '<img')
      .replace('</main>', '<script src="https://cdn.ajeno.invalid/x.js"></script></main>').replace(/<footer data-kit="pie">.*?<\/footer>/, '');
    fs.writeFileSync(f, html);
    const res = await revisar('prueba', { omitirExportar: true });
    expect(res.ok).toBe(false);
    expect(control(res, 'relleno')?.ok).toBe(false);
    expect(control(res, 'accesibilidad')?.ok).toBe(false);
    expect(control(res, 'dominios')?.detalle).toMatch(/cdn\.ajeno\.invalid/);
    expect(control(res, 'kit')?.detalle).toMatch(/pie/);
    expect(resumenRevision(res)).toMatch(/bloquean/);
  }, 180_000);

  it('detecta un cuestionario que manda Lead aunque la persona no califique', async () => {
    const raiz = raizTemporal();
    exportarFixture(raiz);
    const js = path.join(raiz, 'salida/prueba/_astro/rn.js');
    fs.writeFileSync(js, fs.readFileSync(js, 'utf8').replace("if (nc) rn.evento('No_Calificado'); else {", "if (nc) rn.evento('Lead', {}, ids.lead); else {"));
    const res = await revisar('prueba', { omitirExportar: true });
    expect(control(res, 'cuestionario_no_calificado')?.ok).toBe(false);
    expect(control(res, 'cuestionario_no_calificado')?.detalle).toMatch(/Lead/);
  }, 180_000);
});
