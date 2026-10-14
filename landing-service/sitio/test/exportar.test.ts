// Compila de verdad una copia de prueba-kit (unos segundos): ajustes del editor y salida sin marcas.
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { spawnSync } from 'node:child_process';
import { cpSync, existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { unzipSync, strFromU8 } from 'fflate';

const sitio = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const id = `zz-prueba-editor-${process.pid}`;
const carpeta = path.join(sitio, 'src', 'eventos', id);
const salida = mkdtempSync(path.join(os.tmpdir(), 'rn-exportar-'));

beforeAll(() => {
  cpSync(path.join(sitio, 'src', 'eventos', 'prueba-kit'), carpeta, { recursive: true });
  const evento = JSON.parse(readFileSync(path.join(carpeta, 'evento.json'), 'utf8'));
  writeFileSync(path.join(carpeta, 'evento.json'), JSON.stringify({ ...evento, evento: id }));
  writeFileSync(path.join(carpeta, 'ajustes.json'), JSON.stringify({
    version: 1,
    tema: { '--rn-primario': '#ff0000' },
    reglas: [{ id: 't1', pagina: 'landing', dispositivo: 'celular', selector: '[data-seccion="portada"] h1', propiedades: { 'font-size': '77px' } }],
  }));
  const r = spawnSync('npx', ['tsx', 'scripts/exportar.ts', id, '--salida', salida], { cwd: sitio, encoding: 'utf8' });
  if (r.status !== 0) throw new Error(r.stdout + r.stderr);
}, 120_000);

afterAll(() => {
  rmSync(carpeta, { recursive: true, force: true });
  rmSync(path.join(sitio, 'dist', id), { recursive: true, force: true });
  rmSync(salida, { recursive: true, force: true });
});

describe('exportar con el editor visual', () => {
  it('dist/ conserva las marcas de origen y de foto', () => {
    const html = readFileSync(path.join(sitio, 'dist', id, 'index.html'), 'utf8');
    expect(html).toMatch(/data-rn-src="landing\/Landing\.astro:\d+:\d+"/);
    expect(html).toMatch(/data-rn-medio="[^"]+"/);
  });

  it('la salida y el zip van sin marcas', () => {
    for (const p of ['index.html', 'corta/index.html', 'gracias/index.html', 'registro/index.html'])
      expect(readFileSync(path.join(salida, id, p), 'utf8')).not.toMatch(/data-rn-(src|medio)=/);
    const zip = unzipSync(readFileSync(path.join(salida, `${id}.zip`)));
    expect(strFromU8(zip[`${id}/index.html`])).not.toMatch(/data-rn-(src|medio)=/);
  });

  it('pinta los ajustes: el tema en todas las páginas y las reglas solo en la suya', () => {
    const landing = readFileSync(path.join(salida, id, 'index.html'), 'utf8');
    const corta = readFileSync(path.join(salida, id, 'corta', 'index.html'), 'utf8');
    expect(landing).toContain('<style id="rn-ajustes">:root:root{--rn-primario:#ff0000}');
    expect(landing).toContain('@media (max-width: 899.98px){\n[data-seccion="portada"] h1{font-size:77px !important}');
    expect(corta).toContain('<style id="rn-ajustes">:root:root{--rn-primario:#ff0000}</style>');
    expect(existsSync(path.join(salida, `${id}.json`))).toBe(true);
  });

  it('un ajustes.json inválido detiene el build con un mensaje claro', () => {
    writeFileSync(path.join(carpeta, 'ajustes.json'), JSON.stringify({ reglas: [{ id: 'x', pagina: 'landing', selector: '.a', propiedades: { color: 'url(x)' } }] }));
    const r = spawnSync('npx', ['tsx', 'scripts/exportar.ts', id, '--salida', salida], { cwd: sitio, encoding: 'utf8' });
    expect(r.status).not.toBe(0);
    expect(r.stdout + r.stderr).toContain(`src/eventos/${id}/ajustes.json no es válido`);
  }, 120_000);
});
