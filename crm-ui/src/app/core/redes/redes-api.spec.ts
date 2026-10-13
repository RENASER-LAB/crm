import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { RedesApi, avisoDeError } from './redes-api';

/** El servicio de Redes sociales (specs/006, T012). */
describe('RedesApi', () => {
  let api: RedesApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    api = TestBed.inject(RedesApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('pide el estado y las cuentas, y solo con «actualizar» añade el parámetro', async () => {
    const estado = api.estado();
    http.expectOne('/api/admin/redes/estado').flush({ modo: 'fake', clave: 'VALIDA' });
    expect(await estado).toEqual({ modo: 'fake', clave: 'VALIDA' });

    const cuentas = api.cuentas(true);
    const req = http.expectOne((r) => r.url === '/api/admin/redes/cuentas');
    expect(req.request.params.get('actualizar')).toBe('true');
    req.flush({ cuentas: [], copia: false });
    expect((await cuentas).copia).toBe(false);
  });

  it('pide el resumen de una cuenta con su periodo', async () => {
    const resumen = api.resumen('17841400000000000', 7);
    const req = http.expectOne(
      (r) => r.url === '/api/admin/redes/cuentas/17841400000000000/resumen',
    );
    expect(req.request.params.get('dias')).toBe('7');
    expect(req.request.params.has('actualizar')).toBe(false);
    req.flush({ periodo: { dias: 7 }, copia: false });
    expect((await resumen).periodo.dias).toBe(7);
  });

  it('pide la ficha de una publicación de Instagram, y «actualizar» la pide de nuevo a Meta (specs/008, T021)', async () => {
    const ficha = api.fichaInstagram('17841400000000000', 'uno-1');
    const req = http.expectOne(
      (r) => r.url === '/api/admin/redes/cuentas/17841400000000000/publicaciones/uno-1',
    );
    expect(req.request.method).toBe('GET');
    expect(req.request.params.has('actualizar')).toBe(false);
    req.flush({
      red: 'INSTAGRAM',
      id: 'uno-1',
      igId: '17841400000000000',
      tipo: 'REEL',
      medios: [{ tipo: 'VIDEO', miniatura: 'https://cdn.prueba/m.jpg' }],
      resumen: { visualizaciones: { valor: 1200 }, vistasEnFacebook: { motivo: 'SIN_DATO' } },
      interacciones: {},
      perfil: { visitas: { motivo: 'TIPO' }, acciones: { motivo: 'TIPO' } },
      reproduccion: { saltadoEn3s: { valor: 83.3 } },
      avisos: [],
      copia: false,
    });
    const f = await ficha;
    expect(f.resumen.visualizaciones?.valor).toBe(1200);
    expect(f.resumen.vistasEnFacebook?.motivo).toBe('SIN_DATO');
    expect(f.perfil.acciones?.motivo).toBe('TIPO');

    const otra = api.fichaInstagram('17841400000000000', 'uno-1', true);
    const pedido = http.expectOne((r) => r.url.endsWith('/publicaciones/uno-1'));
    expect(pedido.request.params.get('actualizar')).toBe('true');
    pedido.flush({ copia: true });
    expect((await otra).copia).toBe(true);
  });

  it('codifica los ids en la ruta', async () => {
    const ficha = api.fichaInstagram('1/2', 'a b');
    http.expectOne('/api/admin/redes/cuentas/1%2F2/publicaciones/a%20b').flush({ copia: false });
    await ficha;
  });

  describe('páginas de Facebook (specs/008, T032)', () => {
    it('el estado trae los permisos de la clave y los de Facebook que faltan, nunca la clave', async () => {
      const estado = api.estado();
      http.expectOne('/api/admin/redes/estado').flush({
        modo: 'meta',
        clave: 'VALIDA',
        permisos: ['pages_show_list', 'pages_read_engagement', 'instagram_basic'],
        faltanFacebook: ['read_insights', 'pages_read_user_content'],
      });
      const e = await estado;
      expect(e.permisos).toContain('pages_show_list');
      expect(e.faltanFacebook).toEqual(['read_insights', 'pages_read_user_content']);
    });

    it('pide las páginas, y con permisos que faltan llega la lista vacía sin ser un error', async () => {
      const paginas = api.paginas();
      const req = http.expectOne((r) => r.url === '/api/admin/redes/paginas');
      expect(req.request.method).toBe('GET');
      expect(req.request.params.has('actualizar')).toBe(false);
      req.flush({
        paginas: [
          {
            paginaId: '20000000000000001',
            nombre: 'Página de prueba uno',
            puedeVerEstadisticas: true,
          },
          {
            paginaId: '20000000000000002',
            nombre: 'Página de prueba dos',
            puedeVerEstadisticas: false,
          },
        ],
        faltanFacebook: [],
        copia: false,
      });
      const p = await paginas;
      expect(p.paginas.map((x) => x.nombre)).toEqual([
        'Página de prueba uno',
        'Página de prueba dos',
      ]);
      expect(p.paginas[1].puedeVerEstadisticas).toBe(false);

      const sinPermisos = api.paginas(true);
      const otra = http.expectOne((r) => r.url === '/api/admin/redes/paginas');
      expect(otra.request.params.get('actualizar')).toBe('true');
      otra.flush({ paginas: [], faltanFacebook: ['read_insights'], copia: false });
      expect((await sinPermisos).faltanFacebook).toEqual(['read_insights']);
    });

    it('pide las publicaciones de una página, con el id codificado y «actualizar» solo si se pide', async () => {
      const lista = api.publicacionesPagina('20000000000000001');
      const req = http.expectOne(
        (r) => r.url === '/api/admin/redes/paginas/20000000000000001/publicaciones',
      );
      expect(req.request.method).toBe('GET');
      expect(req.request.params.has('actualizar')).toBe(false);
      req.flush({
        paginaId: '20000000000000001',
        publicaciones: [
          {
            id: '20000000000000001_1',
            tipo: 'EVENTO',
            compartida: false,
            espectadores: 40,
            compartidos: 0,
          },
        ],
        copia: false,
      });
      const p = await lista;
      expect(p.publicaciones[0].tipo).toBe('EVENTO');
      expect(p.publicaciones[0].compartidos).toBe(0);

      const otra = api.publicacionesPagina('1/2', true);
      const pedido = http.expectOne('/api/admin/redes/paginas/1%2F2/publicaciones?actualizar=true');
      pedido.flush({ paginaId: '1/2', publicaciones: [], copia: true });
      expect((await otra).copia).toBe(true);
    });
  });

  describe('ficha de Facebook (specs/008, T038)', () => {
    it('pide la ficha de una publicación de una página con GET, y «actualizar» solo si se pide', async () => {
      const ficha = api.fichaFacebook('20000000000000001', '20000000000000001_3');
      const req = http.expectOne(
        (r) =>
          r.url === '/api/admin/redes/paginas/20000000000000001/publicaciones/20000000000000001_3',
      );
      expect(req.request.method).toBe('GET');
      expect(req.request.params.has('actualizar')).toBe(false);
      req.flush({
        red: 'FACEBOOK',
        id: '20000000000000001_3',
        paginaId: '20000000000000001',
        paginaNombre: 'Página de prueba uno',
        tipo: 'VIDEO',
        compartida: false,
        medios: [{ tipo: 'VIDEO', miniatura: 'https://cdn.prueba/v.jpg' }],
        resumen: {
          espectadores: { valor: 1200 },
          clicsEnlace: { motivo: 'SIN_CONFIRMAR', detalle: 'V3' },
          clicsTotal: { valor: 50 },
        },
        publico: {
          seguidoresFrenteAOtros: {
            partes: [
              { clave: 'otros', valor: 1800 },
              { clave: 'seguidores', valor: 1200 },
            ],
          },
        },
        interacciones: {
          reacciones: { partes: [{ clave: 'like', valor: 70 }] },
          compartidos: { valor: 0 },
          guardados: { motivo: 'RED' },
        },
        reproduccion: {
          tiempoMedio: { valor: 7400 },
          tiempoPorEdadYSexo: { motivo: 'MINIMO_PERSONAS' },
        },
        avisos: [],
        generadoEn: '2026-10-13T15:00:00Z',
        copia: false,
      });
      const f = await ficha;
      expect(f.red).toBe('FACEBOOK');
      expect(f.resumen.clicsEnlace?.motivo).toBe('SIN_CONFIRMAR');
      expect(f.publico.seguidoresFrenteAOtros?.partes?.[1]).toEqual({
        clave: 'seguidores',
        valor: 1200,
      });
      expect(f.interacciones.compartidos?.valor).toBe(0);
      expect(f.interacciones.guardados?.motivo).toBe('RED');
      expect(f.reproduccion?.tiempoPorEdadYSexo?.motivo).toBe('MINIMO_PERSONAS');

      const otra = api.fichaFacebook('20000000000000001', '20000000000000001_3', true);
      const pedido = http.expectOne((r) => r.url.endsWith('/publicaciones/20000000000000001_3'));
      expect(pedido.request.params.get('actualizar')).toBe('true');
      pedido.flush({ copia: true });
      expect((await otra).copia).toBe(true);
    });

    it('codifica la página y la publicación en la ruta', async () => {
      const ficha = api.fichaFacebook('1/2', 'a b');
      http.expectOne('/api/admin/redes/paginas/1%2F2/publicaciones/a%20b').flush({ copia: false });
      await ficha;
    });

    it('la publicación borrada o de otra página llega como 404 y se avisa sin afirmar más', async () => {
      const ficha = api.fichaFacebook('20000000000000001', '20000000000000001_9');
      http
        .expectOne((r) => r.url.endsWith('/publicaciones/20000000000000001_9'))
        .flush({ codigo: 'PUBLICACION_NO_EXISTE' }, { status: 404, statusText: 'No existe' });
      const error = await ficha.catch((e: unknown) => e);
      expect(avisoDeError(error).codigo).toBe('PUBLICACION_NO_EXISTE');
    });
  });

  describe('resumen de una página (specs/008, T045)', () => {
    const PAGINA = '20000000000000001';

    it('pide el resumen con su periodo por GET, y sin «actualizar» no añade el parámetro', async () => {
      const resumen = api.resumenPagina(PAGINA, 7);
      const req = http.expectOne((r) => r.url === `/api/admin/redes/paginas/${PAGINA}/resumen`);
      expect(req.request.method).toBe('GET');
      expect(req.request.params.get('dias')).toBe('7');
      expect(req.request.params.has('actualizar')).toBe(false);
      req.flush({
        pagina: { paginaId: PAGINA, nombre: 'Página de prueba uno', seguidores: 23 },
        periodo: { dias: 7, desde: '2026-10-06T15:00:00Z', hasta: '2026-10-13T15:00:00Z' },
        indicadores: {
          visualizaciones: { actual: { valor: 1200 }, anterior: { valor: 900 } },
          espectadores: { actual: { valor: 640 }, anterior: { motivo: 'FALLO_META' } },
          seguidoresNeto: { actual: { valor: -2 }, anterior: { valor: 3 } },
        },
        serieVisualizaciones: [{ fecha: '2026-10-12', valor: 180 }],
        serieSeguidores: [{ fecha: '2026-10-12', ganados: 1, perdidos: null }],
        reacciones: { partes: [] },
        publico: { organicoFrenteAAnuncios: { motivo: 'FALLO_META', detalle: 'límite de uso' } },
        seguidoresPorPais: { motivo: 'SIN_DATO' },
        avisos: [],
        generadoEn: '2026-10-13T15:00:00Z',
        copia: false,
      });
      const r = await resumen;
      expect(r.pagina.seguidores).toBe(23);
      expect(r.indicadores.espectadores?.anterior.motivo).toBe('FALLO_META');
      expect(r.indicadores.seguidoresNeto?.actual.valor).toBe(-2);
      expect(r.serieSeguidores[0].perdidos).toBeNull();
      expect(r.reacciones.partes).toEqual([]);
      expect(r.reacciones.motivo).toBeUndefined();
      expect(r.seguidoresPorPais.motivo).toBe('SIN_DATO');
    });

    it('con «actualizar» lo pide de nuevo a Meta, y codifica la página en la ruta', async () => {
      const otro = api.resumenPagina(PAGINA, 30, true);
      const req = http.expectOne((r) => r.url.endsWith('/resumen'));
      expect(req.request.params.get('dias')).toBe('30');
      expect(req.request.params.get('actualizar')).toBe('true');
      req.flush({ copia: true, avisos: ['SIN_PERMISO_ESTADISTICAS'] });
      expect((await otro).avisos).toEqual(['SIN_PERMISO_ESTADISTICAS']);

      const raro = api.resumenPagina('1/2', 14);
      http
        .expectOne((r) => r.url === '/api/admin/redes/paginas/1%2F2/resumen')
        .flush({ copia: false });
      await raro;
    });

    it('sin copia, el 502 de Meta llega como error con su aviso', async () => {
      const resumen = api.resumenPagina(PAGINA, 14);
      http
        .expectOne((r) => r.url.endsWith('/resumen'))
        .flush({ codigo: 'META_NO_DISPONIBLE' }, { status: 502, statusText: 'Meta no respondió' });
      const error = await resumen.catch((e: unknown) => e);
      expect(avisoDeError(error).codigo).toBe('META_NO_DISPONIBLE');
    });
  });
});

describe('avisoDeError', () => {
  const error = (status: number, cuerpo: unknown) =>
    new HttpErrorResponse({ status, error: cuerpo });

  it('traduce los códigos de Meta del 503 y del 502', () => {
    expect(avisoDeError(error(503, { codigo: 'SIN_CLAVE' })).codigo).toBe('SIN_CLAVE');
    expect(avisoDeError(error(503, { codigo: 'CLAVE_INVALIDA' })).texto).toContain(
      'venció o no es válida',
    );
    const caida = avisoDeError(
      error(502, { codigo: 'META_NO_DISPONIBLE', detail: 'Meta no respondió.' }),
    );
    expect(caida.codigo).toBe('META_NO_DISPONIBLE');
    expect(caida.texto).toContain('no hay una copia guardada');
    expect(caida.texto).toContain('(Meta no respondió.)');
  });

  it('sin conexión, o un error sin código, lo dice con sus palabras', () => {
    expect(avisoDeError(error(0, null)).codigo).toBe('SIN_CONEXION');
    expect(avisoDeError(error(404, { detail: 'Esa cuenta de Instagram no está.' })).texto).toBe(
      'Esa cuenta de Instagram no está.',
    );
    expect(avisoDeError(error(500, null)).texto).toBe('El servidor respondió 500.');
    expect(avisoDeError(new Error('x')).codigo).toBe('OTRO');
  });

  it('la publicación borrada (404 PUBLICACION_NO_EXISTE) no afirma más de lo que se sabe (research R7)', () => {
    const aviso = avisoDeError(
      error(404, { codigo: 'PUBLICACION_NO_EXISTE', detail: 'Meta: 100/33' }),
    );
    expect(aviso.codigo).toBe('PUBLICACION_NO_EXISTE');
    expect(aviso.texto).toBe(
      'Esta publicación ya no existe en la red o la clave ya no puede leerla.',
    );
  });
});
