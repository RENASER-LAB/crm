import path from 'node:path';
import { promises as fs } from 'node:fs';
import { describe, it, expect } from 'vitest';
import { appDePrueba, datosEvento, multipart, repoTemporal } from './ayuda.ts';
import { crearApp } from '../src/app.ts';
import { escribirJSON } from '../src/rutas.ts';
import { simulador } from '../src/generador.ts';
import { rutasDesde } from '../src/rutas.ts';

const foto = Buffer.from('/9j/4AAQSkZJRgABAQ', 'base64');

async function crearEvento(app: any, datos = datosEvento(), archivos = [{ campo: 'ponente__kelin', nombre: 'Kelin 1.jpg', datos: foto }, { campo: 'grupales', nombre: 'público.jpg', datos: foto }]) {
  const m = multipart({ datos: JSON.stringify(datos) }, archivos);
  return app.inject({ method: 'POST', url: '/api/eventos', ...m });
}

describe('crear un evento', () => {
  it('guarda el brief, recorre las etapas y deja las páginas', async () => {
    const raiz = await repoTemporal();
    const { app, cola, exportaciones } = await appDePrueba(raiz);
    const res = await crearEvento(app);
    expect(res.statusCode, res.body).toBe(201);
    const { evento, trabajo_id } = res.json();
    expect(evento).toMatch(/^alquimia-para-crear-riqueza-[a-z]{3}-\d{4}$/);
    await cola.vaciar();
    const t = (await app.inject(`/api/trabajos/${trabajo_id}`)).json();
    expect(t.etapa).toBe('listo');
    expect(t.historial.map((h: any) => h.etapa)).toEqual(['en_cola', 'validando', 'medios', 'referencias', 'disenando', 'revisando', 'exportando', 'listo']);
    const d = (await app.inject(`/api/eventos/${evento}`)).json();
    expect(d.version).toBe(1);
    expect(d.paginas.map((p: any) => p.id)).toEqual(['landing', 'corta', 'registro', 'gracias']);
    expect(d.informe.avisos.join(' ')).toMatch(/cifras/);
    const brief = JSON.parse(await fs.readFile(path.join(raiz, 'trabajo', evento, 'brief.json'), 'utf8'));
    expect(brief.medios.ponentes.kelin[0]).toMatch(/subidas\/ponentes\/kelin\/01-Kelin-1\.jpg$/);
    expect(brief.medios.grupales[0]).toMatch(/01-publico\.jpg$/);
    expect(brief.registro).toMatchObject({ modo: 'cuestionario', filtro: true });
    expect(brief.variantes).toEqual(['landing', 'corta']);
    expect(exportaciones).toEqual([{ evento, registroUrl: 'https://ejemplo.com/registros' }]);
    const lista = (await app.inject('/api/eventos')).json().eventos;
    expect(lista[0]).toMatchObject({ evento, etapa: 'listo', avance: 100, tiene_cuestionario: true });
    await app.close();
  });

  it('explica los errores en palabras simples', async () => {
    const raiz = await repoTemporal();
    const { app } = await appDePrueba(raiz);
    const res = await crearEvento(app, datosEvento({ sesiones: [{ ciudad: 'Arequipa', lugar: 'X', direccion: '', fecha: '2020-01-01', hora_inicio: '18:00', hora_fin: '17:00', hora_registro: null }] }));
    expect(res.statusCode).toBe(400);
    expect(res.json().detalles.join(' | ')).toMatch(/hora de fin debe ser después/);
    const res2 = await crearEvento(app, datosEvento({ sesiones: [{ ciudad: 'Arequipa', lugar: 'X', direccion: '', fecha: '2020-01-01', hora_inicio: '18:00', hora_fin: '21:00', hora_registro: null }] }));
    expect(res2.json().detalles.join(' ')).toMatch(/ya pasó/);
    const res3 = await crearEvento(app, datosEvento({ cuestionario: { titulo: 'x', pasos: [{ titulo: 'a', preguntas: [{ id: 'correo', tipo: 'email', etiqueta: 'Correo' }] }] } }));
    expect(res3.json().detalles.join(' ')).toMatch(/nombre y el WhatsApp/);
    expect((await app.inject('/api/eventos')).json().eventos).toHaveLength(0);
    await app.close();
  });
});

describe('ver, cambiar, versiones y descargar', () => {
  it('sirve la salida con cookie, guarda la versión anterior y baja el zip', async () => {
    const raiz = await repoTemporal();
    const { app, cola } = await appDePrueba(raiz);
    const { evento } = (await crearEvento(app)).json();
    await cola.vaciar();
    await fs.mkdir(path.join(raiz, 'salida', evento, '_astro'), { recursive: true });
    await fs.writeFile(path.join(raiz, 'salida', evento, '_astro', 'a.css'), 'body{}');
    const v = await app.inject(`/vista/${evento}/`);
    expect(v.statusCode).toBe(200);
    expect(v.headers['set-cookie']).toContain(`rn_vista=${evento}`);
    const css = await app.inject({ url: '/_astro/a.css', headers: { cookie: `rn_vista=${evento}` } });
    expect(css.statusCode).toBe(200);
    expect((await app.inject({ url: '/gracias/', headers: { cookie: `rn_vista=${evento}` } })).body).toContain('Gracias');
    expect((await app.inject('/api/nada')).statusCode).toBe(404);
    expect((await app.inject({ url: `/vista/${evento}/../../marca/marca.json` })).statusCode).toBe(404);

    const c = await app.inject({ method: 'POST', url: `/api/eventos/${evento}/cambios`, payload: { texto: 'Más foto del público', pagina: 'landing' } });
    expect(c.statusCode).toBe(202);
    await cola.vaciar();
    const d = (await app.inject(`/api/eventos/${evento}`)).json();
    expect(d.version).toBe(2);
    expect(d.versiones).toEqual([1]);
    expect((await app.inject(`/vista/${evento}@1/`)).body).toContain('versión 1');

    const z = await app.inject(`/api/eventos/${evento}/descargar`);
    expect(z.statusCode).toBe(200);
    expect(z.headers['content-type']).toBe('application/zip');
    expect(z.rawPayload.subarray(0, 2).toString()).toBe('PK');
    await app.close();
  });
});

describe('duplicar, preguntas y borrar', () => {
  it('duplica sin fechas, edita el cuestionario y borra todo', async () => {
    const raiz = await repoTemporal();
    const { app, cola, exportaciones } = await appDePrueba(raiz);
    const { evento } = (await crearEvento(app)).json();
    await cola.vaciar();
    const dup = (await app.inject({ method: 'POST', url: `/api/eventos/${evento}/duplicar` })).json().borrador;
    expect(dup.sesiones[0].fecha).toBe('');
    expect(dup.campana).toBe('Alquimia para Crear Riqueza');
    expect(dup.previos.ponentes.kelin).toHaveLength(1);
    expect(dup.cuestionario.pasos).toHaveLength(2);

    const q = (await app.inject(`/api/eventos/${evento}/cuestionario`)).json();
    expect(q.filtro).toBe(true);
    const malo = await app.inject({ method: 'PUT', url: `/api/eventos/${evento}/cuestionario`, payload: { cuestionario: { ...q.cuestionario, pasos: [{ titulo: 'x', preguntas: [{ id: 'a', tipo: 'opcion_unica', etiqueta: 'A', opciones: [{ texto: 'solo una' }] }] }] } } });
    expect(malo.statusCode).toBe(400);
    const sin = (await app.inject({ method: 'PUT', url: `/api/eventos/${evento}/cuestionario`, payload: { cuestionario: q.cuestionario } })).json();
    expect(sin).toMatchObject({ ok: true, exportado: false });
    await fs.mkdir(path.join(raiz, 'sitio', 'src', 'eventos', evento, 'registro'), { recursive: true });
    const con = (await app.inject({ method: 'PUT', url: `/api/eventos/${evento}/cuestionario`, payload: { cuestionario: q.cuestionario } })).json();
    expect(con).toMatchObject({ ok: true, exportado: true });
    const guardado = JSON.parse(await fs.readFile(path.join(raiz, 'sitio', 'src', 'eventos', evento, 'registro', 'cuestionario.json'), 'utf8'));
    expect(guardado.version).toBeGreaterThan(1);
    expect(exportaciones.at(-1)).toEqual({ evento, registroUrl: 'https://ejemplo.com/registros' });

    expect((await app.inject({ method: 'DELETE', url: `/api/eventos/${evento}` })).statusCode).toBe(200);
    for (const p of [path.join(raiz, 'trabajo', evento), path.join(raiz, 'salida', evento), path.join(raiz, 'sitio', 'src', 'eventos', evento)])
      await expect(fs.access(p)).rejects.toThrow();
    await app.close();
  });
});

describe('marca', () => {
  it('valida antes de guardar y sube fotos de ponentes', async () => {
    const raiz = await repoTemporal();
    const { app } = await appDePrueba(raiz);
    const { marca } = (await app.inject('/api/marca')).json();
    expect((await app.inject({ method: 'PUT', url: '/api/marca', payload: { marca: { ...marca, ponentes: [] } } })).statusCode).toBe(400);
    marca.cifras[0].aprobada = true;
    expect((await app.inject({ method: 'PUT', url: '/api/marca', payload: { marca } })).json().marca.cifras[0].aprobada).toBe(true);
    const m = multipart({}, [{ campo: 'fotos', nombre: 'retrato kelin.jpg', datos: foto }]);
    const sub = (await app.inject({ method: 'POST', url: '/api/marca/fotos/kelin', ...m })).json();
    expect(sub.marca.ponentes[0].fotos).toEqual(['marca/fotos/kelin/retrato-kelin.jpg']);
    expect((await app.inject('/api/marca/fotos/kelin/retrato-kelin.jpg')).statusCode).toBe(200);
    expect((await app.inject({ method: 'DELETE', url: '/api/marca/fotos/kelin/retrato-kelin.jpg' })).json().marca.ponentes[0].fotos).toEqual([]);
    await app.close();
  });
});

describe('reintentar', () => {
  it('sin saldo lo muestra como causa y el reintento sigue lo que quedó (retomar)', async () => {
    const raiz = await repoTemporal();
    const llamadas: any[] = [];
    const generar = async (brief: any, op: any = {}) => {
      llamadas.push(op);
      const fallo = llamadas.length === 1;
      return {
        evento: brief.evento, version: 1, estado: fallo ? 'fallo' : 'listo', mensaje: fallo ? 'Sin saldo en Anthropic: la cuenta se quedó sin créditos.' : 'Listo',
        ...(fallo ? { causa: 'sin_saldo', etapa_fallo: 'disenando' } : {}), controles: [], avisos: [], rondas: 0,
        tokens: { entrada: 0, salida: 0, cache_lectura: 0, cache_escritura: 0 }, costo_usd: 0, capturas: [], salida: '', zip: '',
      } as any;
    };
    const { app, cola } = await crearApp({ raiz, generar, exportar: async () => ({ ok: true, salida: '' }), claves: { anthropic: false, openai: null } });
    const { evento, trabajo_id } = (await crearEvento(app)).json();
    await cola.vaciar();
    const t = (await app.inject(`/api/trabajos/${trabajo_id}`)).json();
    expect(t).toMatchObject({ etapa: 'fallo', causa: 'sin_saldo' });
    expect((await app.inject('/api/eventos')).json().eventos[0]).toMatchObject({ evento, causa: 'sin_saldo' });
    const r = await app.inject({ method: 'POST', url: `/api/eventos/${evento}/reintentar` });
    expect(r.statusCode).toBe(202);
    await cola.vaciar();
    expect(llamadas[0].retomar).toBeUndefined();
    expect(llamadas[1].retomar).toBe(true);
    expect((await app.inject('/api/eventos')).json().eventos[0]).toMatchObject({ etapa: 'listo', causa: null });
    await app.close();
  });
});

describe('reinicio', () => {
  it('deja como interrumpido lo que estaba a medias', async () => {
    const raiz = await repoTemporal();
    await escribirJSON(path.join(raiz, 'trabajo', 'evento-a-medias', 'brief.json'), { evento: 'evento-a-medias' });
    await escribirJSON(path.join(raiz, 'trabajo', 'evento-a-medias', 'estado.json'), { evento: 'evento-a-medias', trabajo_id: 't-1', tipo: 'crear', etapa: 'disenando', mensaje: '', historial: [], creado_en: '', actualizado_en: '', version: 0 });
    const { app } = await crearApp({ raiz, generar: simulador(rutasDesde(raiz), 2), exportar: async () => ({ ok: true, salida: '' }) });
    const e = JSON.parse(await fs.readFile(path.join(raiz, 'trabajo', 'evento-a-medias', 'estado.json'), 'utf8'));
    expect(e.etapa).toBe('interrumpido');
    await app.close();
  });
});

describe('referencias con molde', () => {
  it('el brief sale con cada link y su modo, y acepta links sueltos de borradores viejos', async () => {
    const raiz = await repoTemporal();
    const { app, cola } = await appDePrueba(raiz);
    const res = await crearEvento(app, { ...datosEvento(), referencias: ['https://inspiracion.com', { url: 'https://molde.com', modo: 'modelo' }] as any });
    expect(res.statusCode, res.body).toBe(201);
    const { evento } = res.json();
    await cola.vaciar();
    const brief = JSON.parse(await fs.readFile(path.join(raiz, 'trabajo', evento, 'brief.json'), 'utf8'));
    expect(brief.referencias).toEqual([{ url: 'https://inspiracion.com', modo: 'inspiracion' }, { url: 'https://molde.com', modo: 'modelo' }]);
    await app.close();
  });
  it('rechaza dos moldes con un mensaje claro', async () => {
    const { app } = await appDePrueba(await repoTemporal());
    const res = await crearEvento(app, { ...datosEvento(), referencias: [{ url: 'https://a.com', modo: 'modelo' }, { url: 'https://b.com', modo: 'modelo' }] as any });
    expect(res.statusCode).toBe(400);
    expect(res.body).toMatch(/Solo una referencia puede ser/);
    await app.close();
  });
});
