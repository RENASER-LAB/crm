import path from 'node:path';
import { promises as fs } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { crearApp } from '../src/app.ts';
import { rutasDesde } from '../src/rutas.ts';
import { simulador } from '../src/generador.ts';
import { sinPixel } from '../src/editor/rutas.ts';
import { multipart, repoTemporal } from './ayuda.ts';

const ID = 'crea-tu-reino-oct-2026';
const PORTADA = `---
const golpes = [{ titulo: 'Cambias de estrategia' }];
---
<section data-seccion="portada">
  <h1 class="titulo">Crea tu reino</h1>
  <Imagen src="kelin-1.png" alt="Kelin" />
  <BotonRegistro>Reservar mi lugar</BotonRegistro>
  <ul>{golpes.map(g => <li>{g.titulo}</li>)}</ul>
</section>`;
const RESERVA = '<section data-seccion="reserva"><BotonRegistro>Reservar mi lugar</BotonRegistro></section>';
const PIXEL = '<script data-kit="seguimiento">(function(){\nvar C={"modo":"real","pixel":"123"};if(C.modo===\'real\'){/* fbevents */}})();</script>';
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64');
const ajustes = { version: 1, tema: { '--rn-primario': '#ff6a00' }, reglas: [{ id: 'a1', pagina: 'landing', dispositivo: 'celular', selector: '[data-seccion="portada"] .titulo', propiedades: { 'font-size': '64px' } }] };

/** Repo con un evento ya exportado: código, fotos, dist/ con marcas y salida/ con sus recursos. */
async function preparar(op: { falla?: () => boolean; demora?: Promise<void> } = {}) {
  const raiz = await repoTemporal();
  const ev = path.join(raiz, 'sitio', 'src', 'eventos', ID);
  await fs.mkdir(path.join(ev, 'secciones'), { recursive: true });
  await fs.mkdir(path.join(ev, 'medios'), { recursive: true });
  await fs.mkdir(path.join(ev, 'registro'), { recursive: true });
  await fs.writeFile(path.join(ev, 'evento.json'), JSON.stringify({ evento: ID, variantes: ['landing', 'corta'] }));
  await fs.writeFile(path.join(ev, 'registro', 'cuestionario.json'), '{"titulo":"Reservar mi lugar"}');
  await fs.writeFile(path.join(ev, 'secciones', 'Portada.astro'), PORTADA);
  await fs.writeFile(path.join(ev, 'secciones', 'Reserva.astro'), RESERVA);
  await fs.writeFile(path.join(ev, 'tema.css'), ':root { --cr: red }');
  await fs.writeFile(path.join(ev, 'medios', 'kelin-1.png'), PNG);
  await fs.writeFile(path.join(ev, 'medios', 'kelin-2.png'), PNG);
  await fs.mkdir(path.join(raiz, 'marca', 'fotos', 'kelin'), { recursive: true });
  await fs.writeFile(path.join(raiz, 'marca', 'fotos', 'kelin', 'retrato.png'), PNG);
  const dist = path.join(raiz, 'sitio', 'dist', ID);
  const pagina = (t: string) => `<!doctype html><html data-rn-pagina="${t}"><head><link rel="stylesheet" href="/_astro/x.css">${PIXEL}</head><body><h1 data-rn-src="secciones/Portada.astro:5:3">Crea tu reino</h1></body></html>`;
  await fs.mkdir(path.join(dist, 'corta'), { recursive: true });
  await fs.writeFile(path.join(dist, 'index.html'), pagina('landing'));
  await fs.writeFile(path.join(dist, 'corta', 'index.html'), pagina('corta'));
  await fs.mkdir(path.join(raiz, 'salida', ID, '_astro'), { recursive: true });
  await fs.writeFile(path.join(raiz, 'salida', ID, 'index.html'), '<html></html>');
  await fs.writeFile(path.join(raiz, 'salida', ID, '_astro', 'x.css'), 'h1{color:red}');
  await fs.mkdir(path.join(raiz, 'trabajo', ID), { recursive: true });
  await fs.writeFile(path.join(raiz, 'trabajo', ID, 'panel.json'), JSON.stringify({ registro_url: 'https://ejemplo.com/registros' }));

  const exportaciones: { evento: string; registroUrl?: string | null; pixel?: string; portada: string }[] = [];
  const { app, cola } = await crearApp({
    raiz, generar: simulador(rutasDesde(raiz), 2), claves: { anthropic: false, openai: null },
    exportar: async (evento, o) => {
      exportaciones.push({ evento, registroUrl: o?.registroUrl, pixel: o?.pixel, portada: await fs.readFile(path.join(ev, 'secciones', 'Portada.astro'), 'utf8') });
      await op.demora;
      return op.falla?.() ? { ok: false, salida: 'Error: Expected "}" en Portada.astro' } : { ok: true, salida: '' };
    },
  });
  const leer = (rel: string) => fs.readFile(path.join(ev, rel), 'utf8');
  const guardar = (cuerpo: object) => app.inject({ method: 'POST', url: `/api/eventos/${ID}/editor/guardar`, payload: cuerpo });
  return { raiz, ev, dist, app, cola, exportaciones, leer, guardar };
}

describe('abrir el editor', () => {
  it('devuelve páginas, ajustes, fotos y copias; no exporta si dist/ está listo', async () => {
    const { app, exportaciones } = await preparar();
    const res = await app.inject(`/api/eventos/${ID}/editor`);
    expect(res.statusCode, res.body).toBe(200);
    expect(res.json()).toEqual({
      evento: ID,
      paginas: [{ id: 'landing', nombre: 'Landing', ruta: `/editor-vista/${ID}/` }, { id: 'corta', nombre: 'Corta', ruta: `/editor-vista/${ID}/corta/` }],
      ajustes: { version: 1, tema: {}, reglas: [] },
      medios: { evento: ['kelin-1.png', 'kelin-2.png'], marca: ['marca/fotos/kelin/retrato.png'] },
      ediciones: [], ocupado: false,
      formato: ['secciones/Portada.astro:5:3'],
    });
    expect(exportaciones).toHaveLength(0);
    expect((await app.inject('/api/eventos/no-existe/editor')).statusCode).toBe(404);
    await app.close();
  });

  it('si dist/ falta o quedó con otra base, exporta antes', async () => {
    const { app, dist, exportaciones } = await preparar();
    await fs.writeFile(path.join(dist, 'index.html'), '<link rel="stylesheet" href="/prueba/_astro/x.css">');
    expect((await app.inject(`/api/eventos/${ID}/editor`)).statusCode).toBe(200);
    expect(exportaciones).toMatchObject([{ evento: ID, registroUrl: 'https://ejemplo.com/registros', pixel: 'real' }]);
    await app.close();
  });

  it('si el código del evento cambió después de exportar, exporta antes', async () => {
    const { app, ev, exportaciones } = await preparar();
    const despues = new Date(Date.now() + 60_000);
    await fs.utimes(path.join(ev, 'secciones', 'Portada.astro'), despues, despues);
    expect((await app.inject(`/api/eventos/${ID}/editor`)).statusCode).toBe(200);
    expect(exportaciones).toHaveLength(1);
    await app.close();
  });
});

describe('la vista del editor', () => {
  it('sirve dist/ con las marcas, el Pixel en stub y la cookie para los recursos', async () => {
    const { app } = await preparar();
    const res = await app.inject(`/editor-vista/${ID}/`);
    expect(res.statusCode).toBe(200);
    expect(res.body).toContain('data-rn-src="secciones/Portada.astro:5:3"');
    expect(res.body).toContain('var C={"modo":"stub","pixel":"123"}');
    expect(res.headers['set-cookie']).toContain(`rn_vista=${ID}`);
    expect((await app.inject(`/editor-vista/${ID}/corta/`)).body).toContain('data-rn-pagina="corta"');
    const css = await app.inject({ url: '/_astro/x.css', headers: { cookie: `rn_vista=${ID}` } });
    expect(css.body).toBe('h1{color:red}');
    expect((await app.inject(`/editor-vista/${ID}/..%2F..%2Fsrc%2Feventos%2F${ID}%2Fevento.json`)).statusCode).toBe(404);
    await app.close();
  });

  it('sinPixel solo cambia el modo del script de seguimiento', () => {
    const otro = '<script>var C={"modo":"real"}</script>';
    expect(sinPixel(PIXEL + otro)).toBe(PIXEL.replace('"modo":"real"', '"modo":"stub"') + otro);
  });
});

describe('guardar', () => {
  it('cambia textos y fotos en el código, escribe ajustes.json, deja copia y exporta', async () => {
    const { app, raiz, leer, guardar, exportaciones } = await preparar();
    const res = await guardar({
      textos: [{ antes: 'Crea tu reino', despues: 'Construye tu reino', pista: 'secciones/Portada.astro:5:3' }, { antes: 'Cambias de estrategia', despues: "Cambias de 'plan'" }],
      imagenes: [{ antes: 'kelin-1.png', despues: 'marca/fotos/kelin/retrato.png' }],
      ajustes,
    });
    expect(res.statusCode, res.body).toBe(200);
    expect(res.json()).toEqual({ ok: true, edicion: 1, archivos: ['secciones/Portada.astro'], mensaje: 'Cambios guardados. El HTML ya está actualizado.' });
    const p = await leer('secciones/Portada.astro');
    expect(p).toContain('<h1 class="titulo">Construye tu reino</h1>');
    expect(p).toContain("titulo: 'Cambias de \\'plan\\''");
    expect(p).toContain('<Imagen src="marca/fotos/kelin/retrato.png"');
    expect(JSON.parse(await leer('ajustes.json'))).toEqual(ajustes);
    // La copia tiene el código de antes, sin datos ni fotos.
    const copia = path.join(raiz, 'trabajo', ID, 'ediciones', '1');
    expect(await fs.readFile(path.join(copia, 'codigo', 'secciones', 'Portada.astro'), 'utf8')).toBe(PORTADA);
    expect(await fs.readFile(path.join(copia, 'codigo', 'tema.css'), 'utf8')).toBe(':root { --cr: red }');
    await expect(fs.access(path.join(copia, 'codigo', 'evento.json'))).rejects.toThrow();
    await expect(fs.access(path.join(copia, 'codigo', 'medios'))).rejects.toThrow();
    expect(exportaciones).toMatchObject([{ evento: ID, registroUrl: 'https://ejemplo.com/registros', pixel: 'real' }]);
    const ed = (await app.inject(`/api/eventos/${ID}/editor`)).json().ediciones;
    expect(ed).toMatchObject([{ id: 1, etiqueta: expect.stringMatching(/^Versión original, antes de editar a mano · /) }]);
    // Ajustes vacíos: se borra el archivo.
    expect((await guardar({ ajustes: { version: 1, tema: {}, reglas: [] } })).statusCode).toBe(200);
    await expect(leer('ajustes.json')).rejects.toThrow();
    await app.close();
  });

  it('si un texto aparece varias veces pregunta (409) y no escribe nada; con todas: true cambia todas', async () => {
    const { app, raiz, leer, guardar, exportaciones } = await preparar();
    let res = await guardar({ textos: [{ antes: 'Reservar mi lugar', despues: 'Quiero mi lugar' }] });
    expect(res.statusCode).toBe(409);
    expect(res.json()).toEqual({ error: 'Este cambio aparece 2 veces en el evento.', detalles: [], ambiguos: [{ indice: 0, tipo: 'texto', ocurrencias: 2 }], datos: [] });
    expect(await leer('secciones/Portada.astro')).toBe(PORTADA);
    await expect(fs.access(path.join(raiz, 'trabajo', ID, 'ediciones'))).rejects.toThrow();
    expect(exportaciones).toHaveLength(0);
    res = await guardar({ textos: [{ antes: 'Reservar mi lugar', despues: 'Quiero mi lugar', todas: true }] });
    expect(res.statusCode).toBe(200);
    expect(await leer('secciones/Reserva.astro')).toContain('Quiero mi lugar');
    expect(await leer('secciones/Portada.astro')).toContain('<BotonRegistro>Quiero mi lugar</BotonRegistro>');
    // Las preguntas del cuestionario no son código del diseño: no se tocan.
    expect(await leer('registro/cuestionario.json')).toBe('{"titulo":"Reservar mi lugar"}');
    await app.close();
  });

  it('explica lo que no se puede (422) y no escribe nada', async () => {
    const { app, leer, guardar } = await preparar();
    let res = await guardar({ textos: [{ antes: 'Crea tu reino', despues: 'Otro' }, { antes: 'Sábado 14 de noviembre', despues: 'Domingo' }] });
    expect(res.statusCode).toBe(422);
    expect(res.json()).toMatchObject({ error: 'Algunos cambios no se pudieron aplicar.', detalles: ['Este texto no está en el código del evento: sale de los datos o del kit.'], errores: [{ indice: 1, tipo: 'texto' }] });
    expect(await leer('secciones/Portada.astro')).toBe(PORTADA);
    res = await guardar({ imagenes: [{ antes: 'kelin-1.png', despues: '../../../marca/marca.json' }] });
    expect(res.statusCode).toBe(422);
    res = await guardar({ ajustes: { reglas: [{ id: 'x', pagina: 'landing', selector: '.a', propiedades: { color: 'url(https://x.y)' } }] } });
    expect(res.statusCode).toBe(400);
    await expect(leer('ajustes.json')).rejects.toThrow();
    await app.close();
  });

  it('si la exportación falla, deja todo como estaba y lo dice', async () => {
    let fallar = true;
    const { app, raiz, leer, guardar, exportaciones } = await preparar({ falla: () => { const f = fallar; fallar = false; return f; } });
    const res = await guardar({ textos: [{ antes: 'Crea tu reino', despues: 'Construye tu reino' }], ajustes });
    expect(res.statusCode).toBe(422);
    expect(res.json()).toMatchObject({ error: 'La página no compiló con estos cambios, así que no se guardaron.', detalles: [expect.stringContaining('Expected "}"')] });
    expect(await leer('secciones/Portada.astro')).toBe(PORTADA);
    await expect(leer('ajustes.json')).rejects.toThrow();
    // Exportó con el cambio, falló, y volvió a exportar lo de antes.
    expect(exportaciones.map(e => e.portada.includes('Construye'))).toEqual([true, false]);
    expect(await fs.readdir(path.join(raiz, 'trabajo', ID, 'ediciones'))).toEqual([]);
    await app.close();
  });

  it('no deja guardar mientras el evento se está creando o guardando', async () => {
    let soltar!: () => void;
    const { app, cola, guardar } = await preparar({ demora: new Promise<void>(r => { soltar = r; }) });
    const primero = guardar({ textos: [{ antes: 'Crea tu reino', despues: 'Uno' }] });
    await new Promise(r => setTimeout(r, 50));
    const segundo = await guardar({ textos: [{ antes: 'Uno', despues: 'Dos' }] });
    expect(segundo.statusCode).toBe(409);
    expect(segundo.json().error).toMatch(/creando o guardando/);
    // La cola también lo ve ocupado: no arranca un pedido de cambios del agente encima.
    expect(cola.ocupado(ID)).toBe(true);
    soltar();
    expect((await primero).statusCode).toBe(200);
    await app.close();
  });
});

describe('restaurar', () => {
  it('vuelve a una copia, guardando antes lo actual', async () => {
    const { app, leer, guardar, exportaciones } = await preparar();
    expect((await guardar({ textos: [{ antes: 'Crea tu reino', despues: 'Construye tu reino' }], ajustes })).statusCode).toBe(200);
    const res = await app.inject({ method: 'POST', url: `/api/eventos/${ID}/editor/restaurar`, payload: { edicion: 1 } });
    expect(res.statusCode, res.body).toBe(200);
    expect(res.json()).toEqual({ ok: true, edicion: 2, mensaje: 'Listo: la página volvió a esa versión.' });
    expect(await leer('secciones/Portada.astro')).toBe(PORTADA);
    await expect(leer('ajustes.json')).rejects.toThrow();
    expect(await leer('evento.json')).toContain(ID);
    expect(exportaciones).toHaveLength(2);
    const ed = (await app.inject(`/api/eventos/${ID}/editor`)).json().ediciones;
    expect(ed.map((e: any) => e.id)).toEqual([1, 2]);
    expect(ed[1].etiqueta).toMatch(/^Antes de restaurar · /);
    // Y se puede deshacer la restauración.
    expect((await app.inject({ method: 'POST', url: `/api/eventos/${ID}/editor/restaurar`, payload: { edicion: 2 } })).statusCode).toBe(200);
    expect(await leer('secciones/Portada.astro')).toContain('Construye tu reino');
    expect((await app.inject({ method: 'POST', url: `/api/eventos/${ID}/editor/restaurar`, payload: { edicion: 9 } })).statusCode).toBe(404);
    await app.close();
  });
});

describe('texto con formato', () => {
  it('guarda negrita y saltos de línea en un elemento de la plantilla; sin pista es un error', async () => {
    const { app, leer, guardar } = await preparar();
    const r = await guardar({ textos: [{ antes: 'Crea tu reino', despues: 'Crea tu reino ya', pista: 'secciones/Portada.astro:5:3', html: 'Crea tu <b>reino</b><br>ya' }] });
    expect(r.statusCode, r.body).toBe(200);
    expect(await leer('secciones/Portada.astro')).toContain('<h1 class="titulo">Crea tu <strong>reino</strong><br />ya</h1>');
    const sinPista = await guardar({ textos: [{ antes: 'Crea tu reino', despues: 'x', html: '<b>x</b>' }] });
    expect(sinPista.statusCode).toBe(400);
    const lista = await guardar({ textos: [{ antes: 'Cambias de estrategia', despues: 'x', pista: 'secciones/Portada.astro:8:22', html: '<b>x</b>' }] });
    expect(lista.statusCode).toBe(422);
    expect(lista.json().errores[0].mensaje).toMatch(/solo se pueden usar en textos escritos directo/);
    await app.close();
  });
});

describe('nombre del evento', () => {
  it('pide confirmar; confirmado cambia evento.json (con su SEO) y el brief, y restaurar lo devuelve', async () => {
    const { raiz, ev, app, guardar } = await preparar();
    const NOMBRE = 'Sistema de Alto Rendimiento', NUEVO = 'Sistema de Alto Impacto';
    await fs.writeFile(path.join(ev, 'evento.json'), JSON.stringify({ evento: ID, campana: NOMBRE, seo: { titulo: NOMBRE, descripcion: `${NOMBRE} · Arequipa`, imagen: null }, variantes: ['landing', 'corta'] }));
    const brief = path.join(raiz, 'trabajo', ID, 'brief.json');
    await fs.writeFile(brief, JSON.stringify({ campana: NOMBRE, indicaciones: 'x' }));
    const leerEvento = async () => JSON.parse(await fs.readFile(path.join(ev, 'evento.json'), 'utf8'));

    const r1 = await guardar({ textos: [{ antes: NOMBRE, despues: NUEVO }] });
    expect(r1.statusCode, r1.body).toBe(409);
    expect(r1.json()).toMatchObject({ ambiguos: [], datos: [{ indice: 0, campo: 'campana', antes: NOMBRE, despues: NUEVO }] });
    expect((await leerEvento()).campana).toBe(NOMBRE);

    const r2 = await guardar({ textos: [{ antes: NOMBRE, despues: NUEVO, dato: 'campana' }] });
    expect(r2.statusCode, r2.body).toBe(200);
    expect(await leerEvento()).toMatchObject({ campana: NUEVO, seo: { titulo: NUEVO, descripcion: `${NUEVO} · Arequipa`, imagen: null } });
    expect(JSON.parse(await fs.readFile(brief, 'utf8'))).toEqual({ campana: NUEVO, indicaciones: 'x' });

    const r3 = await app.inject({ method: 'POST', url: `/api/eventos/${ID}/editor/restaurar`, payload: { edicion: r2.json().edicion } });
    expect(r3.statusCode, r3.body).toBe(200);
    expect(await leerEvento()).toMatchObject({ campana: NOMBRE, seo: { titulo: NOMBRE } });
    expect(JSON.parse(await fs.readFile(brief, 'utf8')).campana).toBe(NOMBRE);
    await app.close();
  });
});

describe('fotos', () => {
  it('sube una foto al evento con nombre seguro y sin pisar otra', async () => {
    const { app, ev } = await preparar();
    const m = multipart({}, [{ campo: 'foto', nombre: 'Kelin 1.png', datos: PNG, tipo: 'image/png' }, { campo: 'foto', nombre: 'kelin-1.png', datos: PNG, tipo: 'image/png' }]);
    const res = await app.inject({ method: 'POST', url: `/api/eventos/${ID}/medios`, ...m });
    expect(res.statusCode, res.body).toBe(201);
    expect(res.json()).toEqual({ nombre: 'Kelin-1.png', nombres: ['Kelin-1.png', 'kelin-1-2.png'] });
    expect((await fs.readdir(path.join(ev, 'medios'))).sort()).toEqual(['Kelin-1.png', 'kelin-1-2.png', 'kelin-1.png', 'kelin-2.png']);
    const malo = multipart({}, [{ campo: 'foto', nombre: 'virus.exe', datos: PNG, tipo: 'application/octet-stream' }]);
    expect((await app.inject({ method: 'POST', url: `/api/eventos/${ID}/medios`, ...malo })).statusCode).toBe(400);
    await app.close();
  });

  it('da miniaturas de las fotos del evento y de la marca', async () => {
    const { app } = await preparar();
    let res = await app.inject(`/api/eventos/${ID}/medios/kelin-1.png`);
    expect(res.statusCode).toBe(200);
    expect(res.headers['content-type']).toBe('image/webp');
    res = await app.inject(`/api/eventos/${ID}/medios/${encodeURIComponent('marca/fotos/kelin/retrato.png')}`);
    expect(res.statusCode).toBe(200);
    expect((await app.inject(`/api/eventos/${ID}/medios/marca/fotos/kelin/retrato.png`)).statusCode).toBe(200);
    expect((await app.inject(`/api/eventos/${ID}/medios/..%2Fevento.json`)).statusCode).toBe(404);
    expect((await app.inject(`/api/eventos/${ID}/medios/marca/fotos/..%2F..%2Fmarca.json`)).statusCode).toBe(404);
    await app.close();
  });
});
