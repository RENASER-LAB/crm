import fs from 'node:fs';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { chromium } from 'playwright';
import { Ajustes } from '@rn/contratos';
import { ajustesSinAplicar, detalleAjustes, revisar, resumenRevision } from '../src/revisar/revisar.ts';
import { servir } from '../src/revisar/servidor.ts';
import { rutaChrome } from '../src/rutas.ts';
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
    expect(control(res, 'ajustes'), 'sin ajustes.json no hay control').toBeUndefined();
    for (const id of ['imagenes_repetidas', 'fotos_recortadas', 'texto_cortado', 'casillas', 'escritorio_scroll'])
      expect(control(res, id), id).toMatchObject({ bloquea: false, ok: true });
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
    fs.writeFileSync(path.join(raiz, 'sitio/src/eventos/prueba/ajustes.json'), JSON.stringify({ reglas: [{ id: 'a1', pagina: 'landing', selector: '.ya-no-existe', etiqueta: 'Foto', propiedades: { width: '50%' } }] }));
    const res = await revisar('prueba', { omitirExportar: true });
    expect(res.ok).toBe(false);
    expect(control(res, 'ajustes')).toMatchObject({ bloquea: false, ok: false, detalle: expect.stringContaining('landing: Foto') });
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

  it('avisa los ajustes manuales que ya no encuentran su elemento (sin bloquear)', async () => {
    const raiz = raizTemporal();
    exportarFixture(raiz);
    const ajustes = Ajustes.parse({ reglas: [
      { id: 'a1', pagina: 'landing', selector: 'h1', etiqueta: 'Título', propiedades: { 'font-size': '50px' } },
      { id: 'a2', pagina: 'landing', selector: '[data-seccion="portada"] .ya-no-existe', etiqueta: 'Foto de la portada', propiedades: { width: '80%' } },
      { id: 'a3', pagina: 'landing', selector: 'section', propiedades: { 'padding-top': '10px' } },
      { id: 'a4', pagina: 'corta', selector: 'h1', etiqueta: 'Título de la corta', propiedades: { color: '#fff' } },
      { id: 'a5', pagina: 'gracias', selector: 'h1:::', etiqueta: 'Selector roto', propiedades: { color: '#fff' } },
    ] });
    const browser = await chromium.launch({ executablePath: rutaChrome() });
    const s = await servir(() => path.join(raiz, 'salida/prueba'), '/');
    try {
      const malos = await ajustesSinAplicar(browser, s.url, [{ pagina: 'landing', ruta: '' }, { pagina: 'gracias', ruta: 'gracias/' }], ajustes);
      expect(malos.map(m => [m.id, m.encontrados])).toEqual([['a2', 0], ['a3', 2], ['a5', 0], ['a4', 0]]);
      const d = detalleAjustes(malos, 5);
      expect(d).toMatch(/^4 de 5 ajustes manuales ya no encuentran su elemento/);
      expect(d).toContain('landing: Foto de la portada');
      expect(d).toContain('(encuentra 2)');
    } finally { await s.cerrar(); await browser.close(); }
  }, 60_000);
});
