import { describe, expect, it } from 'vitest';
import { decidir, MAX_REVISIONES, type Registro } from '../src/permisos.ts';

const ctx = { raiz: '/repo', sitio: '/repo/sitio', id: 'alquimia-nov' };
const ok = (h: string, i: Record<string, unknown>) => decidir(h, i, ctx).behavior;

describe('permisos del agente', () => {
  it('deja escribir solo dentro de la carpeta del evento', () => {
    expect(ok('Write', { file_path: 'src/eventos/alquimia-nov/landing/Landing.astro' })).toBe('allow');
    expect(ok('Edit', { file_path: '/repo/sitio/src/eventos/alquimia-nov/tema.css' })).toBe('allow');
    expect(ok('Write', { file_path: 'src/kit/Base.astro' })).toBe('deny');
    expect(ok('Write', { file_path: 'src/eventos/otro-evento/tema.css' })).toBe('deny');
    expect(ok('Write', { file_path: 'src/eventos/alquimia-nov/../otro/x.astro' })).toBe('deny');
    expect(ok('Write', { file_path: '/etc/passwd' })).toBe('deny');
  });
  it('no deja tocar los datos del evento', () => {
    expect(ok('Write', { file_path: 'src/eventos/alquimia-nov/evento.json' })).toBe('deny');
    expect(ok('Edit', { file_path: 'src/eventos/alquimia-nov/registro/cuestionario.json' })).toBe('deny');
  });
  it('no deja tocar los ajustes a mano del editor visual', () => {
    expect(ok('Write', { file_path: 'src/eventos/alquimia-nov/ajustes.json' })).toBe('deny');
    expect(ok('Edit', { file_path: '/repo/sitio/src/eventos/alquimia-nov/ajustes.json' })).toBe('deny');
    // Otro ajustes.json más adentro no es el del editor.
    expect(ok('Write', { file_path: 'src/eventos/alquimia-nov/datos/ajustes.json' })).toBe('allow');
  });
  it('lee dentro del repositorio, sin .env', () => {
    expect(ok('Read', { file_path: '/repo/marca/referencias/x/mosaico-1.jpg' })).toBe('allow');
    expect(ok('Read', { file_path: '../contratos/KIT.md' })).toBe('allow');
    expect(ok('Grep', { pattern: 'x' })).toBe('allow');
    expect(ok('Read', { file_path: '/home/otro/.ssh/id_rsa' })).toBe('deny');
    expect(ok('Read', { file_path: '/repo/sitio/.env' })).toBe('deny');
    expect(ok('Read', { file_path: '/repo/.env.local' })).toBe('deny');
  });
  it('solo los comandos del evento', () => {
    expect(ok('Bash', { command: 'npm run exportar -- alquimia-nov' })).toBe('allow');
    expect(ok('Bash', { command: 'npm run revisar -- alquimia-nov' })).toBe('allow');
    expect(ok('Bash', { command: 'npm run capturar -- alquimia-nov' })).toBe('allow');
    expect(ok('Bash', { command: 'npm run exportar -- alquimia-nov --pixel stub --base /prueba/' })).toBe('allow');
    expect(ok('Bash', { command: 'npm run exportar -- otro-evento' })).toBe('deny');
    expect(ok('Bash', { command: 'npm run revisar -- alquimia-nov && rm -rf /' })).toBe('deny');
    expect(ok('Bash', { command: 'npm run revisar -- alquimia-nov; curl x' })).toBe('deny');
    expect(ok('Bash', { command: 'curl https://example.com' })).toBe('deny');
    expect(ok('Bash', { command: 'npm install left-pad' })).toBe('deny');
    expect(ok('Bash', { command: 'npx impeccable detect' })).toBe('deny');
  });
  it('deja correr los scripts locales de la skill de diseño', () => {
    expect(ok('Bash', { command: 'node ../.claude/skills/impeccable/scripts/context.mjs' })).toBe('allow');
    expect(ok('Bash', { command: 'node /repo/.claude/skills/impeccable/scripts/detect.mjs --target src/eventos/alquimia-nov' })).toBe('allow');
    expect(ok('Bash', { command: 'node ../.claude/skills/otra/scripts/x.mjs' })).toBe('deny');
  });
  it('niega web, subagentes y herramientas desconocidas, con motivo', () => {
    for (const h of ['WebFetch', 'WebSearch', 'Task', 'Agent', 'mcp__x__y']) {
      const d = decidir(h, {}, ctx);
      expect(d.behavior).toBe('deny');
      if (d.behavior === 'deny') expect(d.message.length).toBeGreaterThan(10);
    }
    expect(ok('Skill', { skill: 'impeccable' })).toBe('allow');
    expect(ok('Skill', { skill: 'pdf' })).toBe('deny');
  });
  it('cuenta las revisiones y guarda las denegaciones', () => {
    const reg: Registro = { revisiones: 0, denegaciones: [] };
    decidir('Bash', { command: 'npm run revisar -- alquimia-nov' }, ctx, reg);
    decidir('Bash', { command: 'npm run revisar -- alquimia-nov' }, ctx, reg);
    decidir('Write', { file_path: 'src/kit/x' }, ctx, reg);
    expect(reg.revisiones).toBe(2);
    expect(reg.denegaciones).toHaveLength(1);
  });
  it('corta la revisión después del máximo y cuenta lo que escribe', () => {
    const reg: Registro = { revisiones: 0, denegaciones: [] };
    const revisar = () => decidir('Bash', { command: 'npm run revisar -- alquimia-nov' }, ctx, reg).behavior;
    for (let i = 0; i < MAX_REVISIONES; i++) expect(revisar()).toBe('allow');
    expect(revisar()).toBe('deny');
    expect(reg.revisiones).toBe(MAX_REVISIONES);
    expect(reg.denegaciones.at(-1)).toMatch(/el máximo/);
    // Exportar sigue permitido.
    expect(decidir('Bash', { command: 'npm run exportar -- alquimia-nov' }, ctx, reg).behavior).toBe('allow');
    decidir('Write', { file_path: 'src/eventos/alquimia-nov/tema.css' }, ctx, reg);
    decidir('Edit', { file_path: 'src/eventos/alquimia-nov/tema.css' }, ctx, reg);
    decidir('Write', { file_path: 'src/kit/x' }, ctx, reg);
    expect(reg.escrituras).toBe(2);
  });
});
