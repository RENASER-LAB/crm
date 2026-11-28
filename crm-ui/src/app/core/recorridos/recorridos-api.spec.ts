import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  ErrorConversacion,
  RecorridosApi,
  RecorridoPaso,
  avisosLocales,
  cierreLlano,
  etapaLlana,
  idDeOpcion,
  marcadoresDe,
  motivoCalendarioLlano,
  queHace,
  vistaPrevia,
} from './recorridos-api';

describe('RecorridosApi', () => {
  let http: HttpTestingController;
  let api: RecorridosApi;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    api = TestBed.inject(RecorridosApi);
  });
  afterEach(() => http.verify());

  it('lee la conversación en /recorrido/flujo y las validaciones en /validacion', async () => {
    const p = api.flujo('c1');
    http.expectOne({ method: 'GET', url: '/api/admin/campanas/c1/recorrido/flujo' }).flush({ campanaId: 'c1', versiones: [], conteoPorEstado: [], borradorRevision: 0 });
    expect((await p).campanaId).toBe('c1');
    void api.validacion('c1');
    http.expectOne('/api/admin/campanas/c1/recorrido/validacion').flush({ lista: true, faltas: [] });
  });

  it('cada escritura lleva su clave; la plantilla manda el tipo', () => {
    void api.crearDesdePlantilla('c1', 'PAGADO', 'k1');
    const r = http.expectOne({ method: 'POST', url: '/api/admin/campanas/c1/recorrido/plantilla' });
    expect(r.request.headers.get('Idempotency-Key')).toBe('k1');
    expect(r.request.body).toEqual({ tipo: 'PAGADO' });
    r.flush({});
    void api.volverA('c1', 2, 'confundía', 'k2');
    const v = http.expectOne({ method: 'PUT', url: '/api/admin/campanas/c1/recorrido/vigente' });
    expect(v.request.body).toEqual({ version: 2, motivo: 'confundía' });
    v.flush({});
    void api.quitar('c1', 'prueba', 'k3');
    const d = http.expectOne((x) => x.method === 'DELETE' && x.url.endsWith('/recorrido/vigente'));
    expect(d.request.params.get('motivo')).toBe('prueba');
    d.flush(null);
  });

  it('un 409 trae la conversación actual; un 422 trae lo que falta; el 502 del permiso, su frase', async () => {
    const a = api.guardarBorrador('c1', 3, { tipo: 'GRATUITO', inicio: 'a', pasos: [] }, 'k');
    http.expectOne('/api/admin/campanas/c1/recorrido/borrador').flush(
      { code: 'revision_obsoleta', detail: 'Otra persona guardó antes.', actual: { campanaId: 'c1' } }, { status: 409, statusText: 'Conflict' });
    const e = (await a.catch((x: unknown) => x)) as ErrorConversacion;
    expect(e.codigo).toBe('revision_obsoleta');
    expect(e.actual?.campanaId).toBe('c1');

    const b = api.publicar('c1', null, 'k');
    http.expectOne('/api/admin/campanas/c1/recorrido/publicaciones').flush(
      { detail: 'Falta algo', faltas: [{ campo: 'mensaje', mensaje: 'Escribe el mensaje.', paso: 'a' }] }, { status: 422, statusText: 'x' });
    expect(((await b.catch((x: unknown) => x)) as ErrorConversacion).faltas).toHaveLength(1);

    const c = api.guardarCalendario({ expected_revision: 1 }, 'k');
    http.expectOne('/api/bandeja/calendario').flush({ code: 'bandeja_credencial' }, { status: 502, statusText: 'x' });
    expect(((await c.catch((x: unknown) => x)) as Error).message).toBe('No se pudo guardar: falta un permiso del bot.');
  });
});

describe('palabras en llano', () => {
  const paso: RecorridoPaso = {
    id: 'a', titulo: 'Bienvenida', estado: 'INTERES', mensaje: { texto: 'Hola' },
    opciones: [{ id: 'o1', texto: 'Quiero inscribirme', accion: { tipo: 'INSCRIBIR' } }],
  };

  it('dice cada etapa sin afirmar un pago que no se confirmó', () => {
    expect(etapaLlana('CHECKOUT')).toBe('Hizo clic en pagar, sin pago aún');
    expect(etapaLlana('PAGO_CONFIRMADO')).toBe('Pagó · confirmado por Hotmart');
    expect(cierreLlano('CAMBIO_DE_CAMPANA')).toBe('Entró por otra campaña');
    expect(cierreLlano(null)).toBeNull();
  });

  it('el precio y el enlace de pago solo se ofrecen en la de pago', () => {
    expect(marcadoresDe('GRATUITO').map((m) => m.marca)).not.toContain('precio');
    expect(marcadoresDe('PAGADO').map((m) => m.marca)).toContain('enlace_pago');
  });

  it('el enlace de la sesión es un marcador más; sin enlace en la campaña, la vista previa dice [enlace]', () => {
    expect(marcadoresDe('GRATUITO').map((m) => m.marca)).toContain('enlace');
    expect(marcadoresDe('PAGADO').map((m) => m.marca)).toContain('enlace');
    expect(vistaPrevia('Entra: {{enlace}}', { enlace: null })).toBe('Entra: [enlace]');
    expect(vistaPrevia('Entra: {{enlace}}', { enlace: 'https://zoom.us/j/1' })).toBe('Entra: https://zoom.us/j/1');
  });

  it('la vista previa cambia los marcadores por los datos; sin dato, queda a la vista', () => {
    expect(vistaPrevia('El {{fecha}} en {{lugar}}', { fecha: 'jue 2 oct', lugar: null })).toBe('El jue 2 oct en [lugar]');
  });

  it('avisa al instante de un texto vacío, largo o un botón sin destino', () => {
    expect(avisosLocales({ ...paso, mensaje: { texto: '  ' } })).toContain('Escribe el mensaje de este paso.');
    expect(avisosLocales({ ...paso, mensaje: { texto: 'x'.repeat(1025) } })[0]).toContain('1025 de 1024');
    const sin = { ...paso, opciones: [{ id: 'o1', texto: 'Ver', accion: { tipo: 'IR_A_PASO' as const } }] };
    expect(avisosLocales(sin)[0]).toContain('no dice a qué mensaje pasa');
    expect(avisosLocales(paso)).toEqual([]);
  });

  it('«¿Qué hace?» y los ids de botón nuevos', () => {
    expect(queHace(paso.opciones[0], [paso])).toContain('CRM la confirma');
    expect(queHace({ id: 'o2', texto: 'Más', accion: { tipo: 'IR_A_PASO', paso: 'a' } }, [paso])).toBe('Manda el mensaje «Bienvenida».');
    expect(idDeOpcion(paso)).toBe('o2');
  });

  it('los motivos del calendario', () => {
    expect(motivoCalendarioLlano('calendario_fuera_de_horario')).toContain('horario');
    expect(motivoCalendarioLlano('x')).toContain('calendario');
  });
});
