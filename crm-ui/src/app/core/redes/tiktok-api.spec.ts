import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TEXTOS_TIKTOK, TiktokApi, avisoDeErrorTiktok } from './tiktok-api';

/** El cliente de TikTok de la consola (specs/007, T022). */
describe('TiktokApi', () => {
  let api: TiktokApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    api = TestBed.inject(TiktokApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('pide el estado, sin parámetros, y lo que falta no llega como 0', async () => {
    const estado = api.estado();
    const req = http.expectOne('/api/admin/redes/tiktok/estado');
    expect(req.request.method).toBe('GET');
    req.flush({
      modo: 'fake',
      app: 'LISTA',
      conexion: 'ACTIVA',
      cuenta: { usuario: 'renaser_demo', nombre: 'Renaser demo' },
      permisos: ['user.info.basic', 'user.info.profile', 'user.info.stats', 'video.list'],
      ultimaFoto: '2026-10-13',
    });
    const e = await estado;
    expect(e.conexion).toBe('ACTIVA');
    expect(e.cuenta?.usuario).toBe('renaser_demo');
    expect(e.cuenta?.seguidores).toBeUndefined();
  });

  it('empezar a conectar manda quién conecta y devuelve la URL de autorización', async () => {
    const url = api.iniciarConexion('Ana');
    const req = http.expectOne('/api/admin/redes/tiktok/conexion');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ staffUsuario: 'Ana' });
    req.flush({ urlAutorizacion: '/api/redes/tiktok/callback?code=CODIGO-DE-PRUEBA&state=x' });
    expect(await url).toBe('/api/redes/tiktok/callback?code=CODIGO-DE-PRUEBA&state=x');
  });

  it('desconectar va por DELETE con quién lo pide en la consulta', async () => {
    const hecho = api.desconectar('Ana Pérez');
    const req = http.expectOne((r) => r.url === '/api/admin/redes/tiktok/conexion');
    expect(req.request.method).toBe('DELETE');
    expect(req.request.params.get('staffUsuario')).toBe('Ana Pérez');
    req.flush(null, { status: 204, statusText: 'No Content' });
    await hecho;
  });

  it('pide el resumen y los vídeos con su periodo, y solo con «actualizar» añade el parámetro', async () => {
    const resumen = api.resumen(7);
    const r = http.expectOne((x) => x.url === '/api/admin/redes/tiktok/resumen');
    expect(r.request.params.get('dias')).toBe('7');
    expect(r.request.params.has('actualizar')).toBe(false);
    r.flush({
      periodo: { dias: 7, desde: '2026-10-06', hasta: '2026-10-13' },
      cuenta: { usuario: 'renaser_demo' },
      ahora: { seguidores: 45210 },
      serieSeguidores: [],
      noDisponibles: ['ALCANCE', 'TIEMPO_DE_VISIONADO', 'FUENTES_DE_TRAFICO', 'AUDIENCIA'],
      copia: false,
    });
    const res = await resumen;
    expect(res.ahora.seguidores).toBe(45210);
    expect(res.ahora.meGusta).toBeUndefined();
    expect(res.cambio).toBeUndefined();

    const videos = api.videos(30, true);
    const v = http.expectOne((x) => x.url === '/api/admin/redes/tiktok/videos');
    expect(v.request.method).toBe('GET');
    expect(v.request.params.get('dias')).toBe('30');
    expect(v.request.params.get('actualizar')).toBe('true');
    v.flush({
      periodo: { dias: 30, desde: '2026-09-13', hasta: '2026-10-13' },
      videos: [{ id: 'v1', enPeriodo: true, vistas: 10 }],
      copia: true,
      copiaMotivo: 'TikTok no respondió.',
    });
    const vs = await videos;
    expect(vs.copia).toBe(true);
    expect(vs.videos[0].vistasGanadas).toBeUndefined();
  });
});

describe('avisoDeErrorTiktok', () => {
  const problema = (status: number, cuerpo: object) =>
    new HttpErrorResponse({ status, error: cuerpo, url: '/api/admin/redes/tiktok/resumen' });

  it('cada codigo del contrato tiene su texto, y el de TikTok caído añade el detalle', () => {
    expect(avisoDeErrorTiktok(problema(503, { codigo: 'SIN_APP' }))).toEqual({
      codigo: 'SIN_APP',
      texto: TEXTOS_TIKTOK.SIN_APP,
    });
    expect(avisoDeErrorTiktok(problema(409, { codigo: 'SIN_CONEXION' })).texto).toContain(
      'Conectar TikTok',
    );
    expect(avisoDeErrorTiktok(problema(409, { codigo: 'RECONECTAR' })).texto).toContain(
      'Reconectar TikTok',
    );
    expect(
      avisoDeErrorTiktok(
        problema(502, { codigo: 'TIKTOK_NO_DISPONIBLE', detail: 'Tardó demasiado.' }),
      ).texto,
    ).toBe('TikTok no respondió y no hay una foto guardada para enseñar. (Tardó demasiado.)');
    expect(avisoDeErrorTiktok(problema(502, { codigo: 'LIMITE_DE_LLAMADAS' })).codigo).toBe(
      'LIMITE_DE_LLAMADAS',
    );
  });

  it('sin red, con otro codigo o con otra cosa, un texto claro', () => {
    expect(avisoDeErrorTiktok(new HttpErrorResponse({ status: 0 })).codigo).toBe('SIN_RED');
    expect(avisoDeErrorTiktok(problema(400, { detail: 'dias fuera de 7, 14 o 30' }))).toEqual({
      codigo: 'OTRO',
      texto: 'dias fuera de 7, 14 o 30',
    });
    // Un `codigo` que no es de TikTok no se confunde con uno suyo.
    expect(avisoDeErrorTiktok(problema(503, { codigo: 'SIN_RED' })).codigo).toBe('OTRO');
    expect(avisoDeErrorTiktok(problema(500, {})).texto).toBe('El servidor respondió 500.');
    expect(avisoDeErrorTiktok(new Error('x')).texto).toBe('Algo salió mal al leer TikTok.');
  });
});
