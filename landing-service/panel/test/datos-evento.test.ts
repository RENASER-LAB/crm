import path from 'node:path';
import { promises as fs } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { Brief, eventoDesdeBrief } from '@rn/contratos';
import { crearApp } from '../src/app.ts';
import { rutasDesde } from '../src/rutas.ts';
import { simulador } from '../src/generador.ts';
import { repoTemporal } from './ayuda.ts';

const ID = 'crea-tu-reino-oct-2026';
const dia = (n: number) => new Date(Date.now() + n * 864e5).toISOString().slice(0, 10);
const BRIEF = Brief.parse({
  evento: ID, campana: 'Crea tu reino',
  sesiones: [{ id: 'arequipa', ciudad: 'Arequipa', lugar: 'Selva Alegre', direccion: 'Av. Siempre Viva 123', fecha: dia(20), hora_registro: null, hora_inicio: '16:30', hora_fin: '20:30', mapa_url: null }],
  acceso: { tipo: 'gratuito', cupos: 30 }, ponentes: ['kelin'], registro: { modo: 'corto', filtro: false },
  secciones: ['portada', 'para_quien', 'registro'], indicaciones: 'sobrio', seguimiento: { prefijo_eventos: 'Crea_Reino' },
});

async function preparar(op: { falla?: () => boolean } = {}) {
  const raiz = await repoTemporal();
  const ev = path.join(raiz, 'sitio', 'src', 'eventos', ID), trabajo = path.join(raiz, 'trabajo', ID);
  await fs.mkdir(ev, { recursive: true });
  await fs.mkdir(trabajo, { recursive: true });
  await fs.writeFile(path.join(trabajo, 'brief.json'), JSON.stringify(BRIEF));
  await fs.writeFile(path.join(ev, 'evento.json'), JSON.stringify(eventoDesdeBrief(BRIEF)));
  await fs.writeFile(path.join(trabajo, 'panel.json'), JSON.stringify({ registro_url: 'https://ejemplo.com/registros' }));
  const exportaciones: { evento: string; registroUrl?: string | null; pixel?: string; cupos: number | null }[] = [];
  const { app, cola } = await crearApp({
    raiz, generar: simulador(rutasDesde(raiz), 2), claves: { anthropic: false, openai: null },
    exportar: async (evento, o) => {
      exportaciones.push({ evento, registroUrl: o?.registroUrl, pixel: o?.pixel, cupos: JSON.parse(await fs.readFile(path.join(ev, 'evento.json'), 'utf8')).acceso.cupos });
      return op.falla?.() ? { ok: false, salida: 'Error: <Dato sesion="arequipa">: no existe esa sesión en evento.json' } : { ok: true, salida: '' };
    },
  });
  const leer = async (rel: 'brief' | 'evento') => JSON.parse(await fs.readFile(rel === 'brief' ? path.join(trabajo, 'brief.json') : path.join(ev, 'evento.json'), 'utf8'));
  const datos = async () => (await app.inject(`/api/eventos/${ID}/datos`)).json();
  const guardar = (cuerpo: object) => app.inject({ method: 'PUT', url: `/api/eventos/${ID}/datos`, payload: cuerpo });
  return { raiz, app, cola, exportaciones, leer, datos, guardar };
}

describe('datos del evento', () => {
  it('devuelve los datos editables, el SEO automático y los Pixel de la marca', async () => {
    const { app, datos } = await preparar();
    const d = await datos();
    expect(d.datos).toMatchObject({
      campana: 'Crea tu reino', seo: { titulo: '', descripcion: '' },
      sesiones: [{ id: 'arequipa', ciudad: 'Arequipa', lugar: 'Selva Alegre', hora_inicio: '16:30', hora_registro: null }],
      acceso: { tipo: 'gratuito', cupos: 30 }, planes: [], gracias: { grupo_whatsapp: null, redes: true }, pixel_id: null,
    });
    expect(d.automatico.seo).toEqual({ titulo: 'Crea tu reino', descripcion: 'Crea tu reino · Arequipa' });
    expect(d).toMatchObject({ ocupado: false, prefijo_eventos: 'Crea_Reino', avisos: [] });
    expect(Array.isArray(d.pixels)).toBe(true);
    expect((await app.inject('/api/eventos/no-existe/datos')).statusCode).toBe(404);
    await app.close();
  });

  it('guarda en el brief y en evento.json, conserva los ids y vuelve a exportar', async () => {
    const { app, exportaciones, leer, datos, guardar } = await preparar();
    const { datos: d } = await datos();
    d.sesiones[0].lugar = 'Hotel Libertador';
    d.sesiones[0].hora_inicio = '17:00';
    d.sesiones.push({ ciudad: 'Cusco', lugar: 'Casa Andina', direccion: '', fecha: dia(40), hora_inicio: '18:00', hora_fin: '21:00', hora_registro: '', mapa_url: '' });
    d.acceso = { tipo: 'pagado', cupos: 80 };
    d.planes = [{ nombre: 'Entrada General', precio: 150, incluye: ['Material', ' '], link_pago: '', destacado: false }];
    d.gracias.grupo_whatsapp = 'https://chat.whatsapp.com/abc';
    const res = await guardar(d);
    expect(res.statusCode, res.body).toBe(200);
    expect(res.json()).toMatchObject({ ok: true });
    expect(res.json().avisos).toEqual([expect.stringContaining('sección de entradas')]);

    const b = await leer('brief'), e = await leer('evento');
    expect(b.sesiones.map((s: { id: string }) => s.id)).toEqual(['arequipa', 'cusco']);
    expect(b.sesiones[0]).toMatchObject({ lugar: 'Hotel Libertador', hora_inicio: '17:00', direccion: 'Av. Siempre Viva 123' });
    expect(b.sesiones[1]).toMatchObject({ hora_registro: null, mapa_url: null });
    expect(b.planes).toEqual([expect.objectContaining({ id: 'entrada-general', precio: 150, incluye: ['Material'], link_pago: null })]);
    // Lo que no es dato se queda igual.
    expect(b).toMatchObject({ indicaciones: 'sobrio', secciones: ['portada', 'para_quien', 'registro'], ponentes: ['kelin'], seguimiento: { prefijo_eventos: 'Crea_Reino' } });
    expect(e).toEqual(eventoDesdeBrief(Brief.parse(b)));
    expect(e).toMatchObject({ acceso: { tipo: 'pagado', cupos: 80 }, gracias: { grupo_whatsapp: 'https://chat.whatsapp.com/abc' } });
    expect(exportaciones).toEqual([{ evento: ID, registroUrl: 'https://ejemplo.com/registros', pixel: 'real', cupos: 80 }]);
    await app.close();
  });

  it('el nombre y el SEO: vacío se arma solo; escrito, queda', async () => {
    const { app, leer, datos, guardar } = await preparar();
    const { datos: d } = await datos();
    d.campana = 'Crea tu imperio';
    expect((await guardar(d)).statusCode).toBe(200);
    expect((await leer('evento')).seo).toMatchObject({ titulo: 'Crea tu imperio', descripcion: 'Crea tu imperio · Arequipa' });
    d.seo = { titulo: 'Crea tu imperio · Arequipa 2026', descripcion: '' };
    expect((await guardar(d)).statusCode).toBe(200);
    expect((await leer('brief')).seo).toEqual({ titulo: 'Crea tu imperio · Arequipa 2026' });
    expect((await leer('evento')).seo.titulo).toBe('Crea tu imperio · Arequipa 2026');
    await app.close();
  });

  it('una fecha que ya pasó no impide guardar: queda como aviso', async () => {
    const { app, leer, datos, guardar } = await preparar();
    const { datos: d } = await datos();
    d.sesiones[0].fecha = dia(-3);
    d.acceso.cupos = 40;
    const res = await guardar(d);
    expect(res.statusCode, res.body).toBe(200);
    expect(res.json().avisos).toEqual([expect.stringContaining('ya pasó')]);
    expect((await leer('evento')).acceso.cupos).toBe(40);
    expect((await datos()).avisos).toEqual([expect.stringContaining('ya pasó')]);
    await app.close();
  });

  it('explica lo que no cuadra (422) y no escribe ni exporta', async () => {
    const { app, exportaciones, leer, datos, guardar } = await preparar();
    const { datos: d } = await datos();
    const pagadoSinEntradas = await guardar({ ...d, acceso: { tipo: 'pagado', cupos: null } });
    expect(pagadoSinEntradas.statusCode).toBe(422);
    expect(pagadoSinEntradas.json().detalles.join(' ')).toMatch(/entrada/i);
    const horas = await guardar({ ...d, sesiones: [{ ...d.sesiones[0], hora_fin: '15:00' }] });
    expect(horas.statusCode).toBe(422);
    expect(horas.json().detalles.join(' ')).toMatch(/después del inicio/);
    const sinFecha = await guardar({ ...d, sesiones: [] });
    expect(sinFecha.statusCode).toBe(422);
    const raro = await guardar({ ...d, variantes: ['landing', 'corta'] });
    expect(raro.statusCode).toBe(422);
    expect(exportaciones).toHaveLength(0);
    expect(await leer('brief')).toEqual(JSON.parse(JSON.stringify(BRIEF)));
    await app.close();
  });

  it('sin cambios no exporta', async () => {
    const { app, exportaciones, datos, guardar } = await preparar();
    const res = await guardar((await datos()).datos);
    expect(res.json()).toMatchObject({ ok: true, sin_cambios: true });
    expect(exportaciones).toHaveLength(0);
    await app.close();
  });

  it('si la página no compila, deja todo como estaba y lo dice', async () => {
    let n = 0;
    const { app, exportaciones, leer, datos, guardar } = await preparar({ falla: () => n++ === 0 });
    const { datos: d } = await datos();
    const res = await guardar({ ...d, sesiones: [{ ...d.sesiones[0], ciudad: 'Lima', id: undefined }] });
    expect(res.statusCode).toBe(422);
    expect(res.json().error).toMatch(/no compiló/);
    expect(res.json().detalles[0]).toMatch(/no existe esa sesión/);
    expect(await leer('brief')).toEqual(JSON.parse(JSON.stringify(BRIEF)));
    expect(await leer('evento')).toEqual(eventoDesdeBrief(BRIEF));
    expect(exportaciones).toHaveLength(2);
    await app.close();
  });

  it('no deja guardar mientras el evento está ocupado', async () => {
    const { app, cola, exportaciones, datos, guardar } = await preparar();
    const { datos: d } = await datos();
    const res = await cola.conBloqueo(ID, () => guardar({ ...d, acceso: { tipo: 'gratuito', cupos: 99 } }));
    expect(res!.statusCode).toBe(409);
    expect(exportaciones).toHaveLength(0);
    await app.close();
  });
});
