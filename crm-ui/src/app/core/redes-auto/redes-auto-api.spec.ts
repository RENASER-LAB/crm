import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { FalloRedesAuto, RedesAutoApi } from './redes-auto-api';
import { ReglaNueva, accionSugerida, estadoDeCuenta, estaEncendida, motivoLegible } from './tipos';

const BASE = '/api/admin/redes/automatizaciones';

describe('RedesAutoApi', () => {
  let api: RedesAutoApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(RedesAutoApi);
    http = TestBed.inject(HttpTestingController);
  });

  it('lista las cuentas y pausa o reanuda por su id', async () => {
    const lista = api.cuentas();
    http.expectOne(`${BASE}/cuentas`).flush([{ id: 'c1', red: 'instagram', usuario: 'renaser', estado: 'ACTIVA' }]);
    expect((await lista)[0].usuario).toBe('renaser');

    const p = api.pausar('c 1');
    const r = http.expectOne(`${BASE}/cuentas/c%201/pausar`);
    expect(r.request.method).toBe('POST');
    r.flush({ id: 'c 1', estado: 'PAUSADA' });
    expect((await p).estado).toBe('PAUSADA');

    const q = api.reanudar('c1');
    http.expectOne(`${BASE}/cuentas/c1/reanudar`).flush({ id: 'c1', estado: 'ACTIVA' });
    await q;
  });

  it('inicia la conexión por red', async () => {
    const p = api.iniciarConexion('instagram');
    const r = http.expectOne(`${BASE}/cuentas/instagram/oauth/inicio`);
    expect(r.request.method).toBe('POST');
    r.flush({ url: 'https://www.instagram.com/oauth/authorize?x=1' });
    expect((await p).url).toContain('instagram.com');
  });

  it('simula con una regla guardada (id) o con un borrador', async () => {
    const a = api.simular({ id: 'r1' }, { tipo: 'comentario', texto: 'precio!!' });
    const r1 = http.expectOne(`${BASE}/reglas/simular`);
    expect(r1.request.body).toEqual({ id: 'r1', evento: { tipo: 'comentario', texto: 'precio!!' } });
    r1.flush({ decisiones: [{ paso: 'PALABRAS', resultado: 'COINCIDE' }] });
    expect((await a)[0].resultado).toBe('COINCIDE');

    const borrador = { alcance: 'TODAS' } as ReglaNueva;
    const b = api.simular(borrador, { tipo: 'comentario', texto: 'hola' });
    const r2 = http.expectOne(`${BASE}/reglas/simular`);
    expect(r2.request.body.regla).toBe(borrador);
    r2.flush({});
    expect(await b).toEqual([]);
  });

  it('manda los filtros del registro solo si tienen valor', async () => {
    const p = api.interacciones({ cuenta: 'c1', q: '  maria ', resultado: '' });
    const r = http.expectOne((x) => x.url === `${BASE}/interacciones`);
    expect(r.request.params.get('cuenta')).toBe('c1');
    expect(r.request.params.get('q')).toBe('maria');
    expect(r.request.params.has('resultado')).toBe(false);
    r.flush([]);
    await p;
  });

  it('pide el embudo con fechas y publicación opcional', async () => {
    const p = api.embudo('p1', '2026-10-01', '2026-10-15');
    const r = http.expectOne((x) => x.url === `${BASE}/embudo`);
    expect(r.request.params.get('publicacion')).toBe('p1');
    expect(r.request.params.get('desde')).toBe('2026-10-01');
    r.flush({ etapas: [] });
    await p;
  });

  it('traduce los fallos a palabras de la consola, sin el mensaje del servidor', async () => {
    const p = api.reglas();
    http.expectOne(`${BASE}/reglas`).flush({ message: 'java.lang.NullPointerException at ...' }, { status: 503, statusText: 'x' });
    const e = await p.catch((x) => x);
    expect(e).toBeInstanceOf(FalloRedesAuto);
    expect(e.message).toContain('no responde');
    expect(e.message).not.toContain('Exception');

    const q = api.reglas();
    http.expectOne(`${BASE}/reglas`).error(new ProgressEvent('error'));
    expect((await q.catch((x) => x)).message).toContain('No hay conexión');

    const c = api.activarRegla('r1', true);
    http.expectOne(`${BASE}/reglas/r1/activar`).flush({ code: 'capacidad_ausente' }, { status: 422, statusText: 'x' });
    expect((await c.catch((x) => x)).message).toContain('no permite esa acción');
  });
});

describe('palabras llanas', () => {
  it('estados de cuenta', () => {
    expect(estadoDeCuenta('ACTIVA').texto).toBe('Funciona');
    expect(estadoDeCuenta('REQUIERE_RECONEXION').texto).toBe('Pide volver a conectarla');
    expect(estaEncendida('LIMITADA')).toBe(true);
    expect(estaEncendida('PAUSADA')).toBe(false);
    expect(estaEncendida('REQUIERE_RECONEXION')).toBe(false);
  });

  it('el motivo no enseña códigos crudos', () => {
    expect(motivoLegible('EXCLUIDO')).toContain('no atender');
    expect(motivoLegible('CODIGO_RARO_NUEVO')).toBe('Sin más detalle.');
    expect(motivoLegible('Ya tenía una respuesta de hoy')).toBe('Ya tenía una respuesta de hoy');
    expect(motivoLegible(null)).toBe('Sin más detalle.');
  });

  it('nunca ofrece reenviar a ciegas lo que salió o quizá salió', () => {
    const t = accionSugerida({ resultado: 'COINCIDIO', pierna_privada: 'INCIERTA', motivo: 'INCIERTO' });
    expect(t).toContain('No lo reenviamos');
    expect(accionSugerida({ resultado: 'COINCIDIO', pierna_privada: 'ENVIADA' })).toBeNull();
    expect(accionSugerida({ resultado: 'COINCIDIO', pierna_privada: 'FALLIDA' })).toContain('Escríbele tú');
  });
});
