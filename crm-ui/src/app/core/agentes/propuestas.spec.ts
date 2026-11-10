import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  PropuestaDeMejora,
  PropuestasApi,
  etiquetaFecha,
  etiquetaRegla,
  etiquetaTipo,
  etiquetaVeredicto,
  formatoPct,
  hoyIso,
  mensajeDePropuesta,
  plazosDe,
} from './propuestas';
import { ReportesApi } from './reportes';

function propuesta(extra: Partial<PropuestaDeMejora> = {}): PropuestaDeMejora {
  return {
    id: 'p1', reporteId: 'r1', marcaId: 'm1', marca: 'Paraíso Renaser', tipo: 'CUENTA_O_DIA', tipoTexto: 'Cuenta o día',
    cambio: 'Anunciar desde la cuenta que mejor convierte', dato: { cifra: 'inscritos', valor: 12 },
    resultadoEsperado: 'Más inscritos', pocaEvidencia: false, estado: 'PENDIENTE', resultados: [],
    creadaEn: '2026-11-03T15:00:00Z', ...extra,
  };
}

describe('PropuestasApi', () => {
  let api: PropuestasApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(PropuestasApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lista por marca, con el estado si se pide', async () => {
    const a = api.listar('m1');
    const r1 = http.expectOne((x) => x.url === '/api/admin/agentes/propuestas');
    expect(r1.request.params.get('marcaId')).toBe('m1');
    expect(r1.request.params.has('estado')).toBe(false);
    r1.flush([]);
    expect(await a).toEqual([]);

    const b = api.listar('m1', 'APROBADA');
    const r2 = http.expectOne((x) => x.url === '/api/admin/agentes/propuestas');
    expect(r2.request.params.get('estado')).toBe('APROBADA');
    r2.flush([propuesta()]);
    expect(await b).toHaveLength(1);
  });

  it('lee el resumen y el detalle', async () => {
    const a = api.resumen('m1');
    const r = http.expectOne((x) => x.url === '/api/admin/agentes/propuestas/resumen');
    expect(r.request.params.get('marcaId')).toBe('m1');
    r.flush([]);
    await a;

    const b = api.detalle('p1');
    http.expectOne('/api/admin/agentes/propuestas/p1').flush(propuesta());
    expect((await b).id).toBe('p1');
  });

  it('edita con PUT, aprueba y cambia la tarea con el responsable y la fecha', async () => {
    const a = api.editar('p1', { cambio: 'Otro texto', resultadoEsperado: 'Más gente' });
    const r1 = http.expectOne('/api/admin/agentes/propuestas/p1');
    expect(r1.request.method).toBe('PUT');
    expect(r1.request.body).toEqual({ cambio: 'Otro texto', resultadoEsperado: 'Más gente' });
    r1.flush(propuesta());
    await a;

    const b = api.aprobar('p1', { responsable: 'Ana', fechaLimite: '2026-11-20' });
    const r2 = http.expectOne('/api/admin/agentes/propuestas/p1/aprobar');
    expect(r2.request.method).toBe('POST');
    expect(r2.request.body).toEqual({ responsable: 'Ana', fechaLimite: '2026-11-20' });
    r2.flush(propuesta({ estado: 'APROBADA' }));
    await b;

    const c = api.cambiarTarea('p1', { responsable: 'Luis', fechaLimite: '2026-11-25' });
    const r3 = http.expectOne('/api/admin/agentes/propuestas/p1/tarea');
    expect(r3.request.method).toBe('PUT');
    expect(r3.request.body).toEqual({ responsable: 'Luis', fechaLimite: '2026-11-25' });
    r3.flush(propuesta({ estado: 'APROBADA' }));
    await c;
  });

  it('descarta, marca hecha y mide ahora', async () => {
    const a = api.descartar('p1');
    expect(http.expectOne('/api/admin/agentes/propuestas/p1/descartar').request.method).toBe('POST');
    http.expectOne('/api/admin/agentes/propuestas/p1/descartar').flush(propuesta({ estado: 'DESCARTADA' }));
    await a;

    const b = api.marcarHecha('p1');
    http.expectOne('/api/admin/agentes/propuestas/p1/hecha').flush(propuesta({ estado: 'HECHA' }));
    await b;

    const c = api.medirAhora();
    const r = http.expectOne('/api/admin/agentes/propuestas/medir');
    expect(r.request.method).toBe('POST');
    r.flush({ medidos: 2 });
    expect(await c).toEqual({ medidos: 2 });
  });
});

describe('ReportesApi de la marca', () => {
  let api: ReportesApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(ReportesApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('pide el reporte con marcaId y semana', async () => {
    const p = api.pedirDeMarca('m1', '2026-11-02');
    const r = http.expectOne('/api/admin/agentes/reportes');
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toEqual({ marcaId: 'm1', semana: '2026-11-02' });
    r.flush({ id: 't1', estado: 'PENDIENTE' });
    expect((await p).id).toBe('t1');
  });

  it('lista los reportes de la marca', async () => {
    const p = api.deLaMarca('m1');
    const r = http.expectOne((x) => x.url === '/api/admin/agentes/reportes' && x.params.get('marcaId') === 'm1');
    expect(r.request.method).toBe('GET');
    r.flush([]);
    expect(await p).toEqual([]);
  });
});

describe('textos de las propuestas', () => {
  it('dicen el tipo, el veredicto y la regla en español', () => {
    expect(etiquetaTipo('RECUPERAR_INTERESADOS')).toBe('Recuperar interesados');
    expect(etiquetaVeredicto('FUNCIONO')).toBe('Funcionó');
    expect(etiquetaVeredicto('NO_FUNCIONO')).toBe('No funcionó');
    expect(etiquetaVeredicto('SIN_EVIDENCIA')).toBe('Sin evidencia');
    expect(etiquetaRegla('SIN_DATO', null)).toBe('No trae un dato que la respalde');
    expect(etiquetaRegla('SIN_DATO', 'Falta el dato')).toBe('Falta el dato');
    expect(etiquetaRegla('OTRA')).toBe('OTRA');
  });

  it('da formato a los porcentajes y las fechas', () => {
    expect(formatoPct(20)).toBe('+20 %');
    expect(formatoPct(-5.3)).toContain('5,3');
    expect(etiquetaFecha('2026-11-05')).toContain('5');
    expect(hoyIso(new Date(2026, 10, 5))).toBe('2026-11-05');
  });

  it('plazosDe: el resultado si llegó y, si no, la fecha en que se mide', () => {
    const hecha = new Date(2026, 10, 1, 12).toISOString();
    const p = propuesta({
      estado: 'HECHA', hechaEn: hecha,
      resultados: [{ plazoDias: 7, veredicto: 'FUNCIONO', mejoraPct: 20, medidoEl: '2026-11-08' }],
    });
    const [a, b] = plazosDe(p);
    expect(a.resultado?.veredicto).toBe('FUNCIONO');
    expect(a.seMideEl).toBeNull();
    expect(b.resultado).toBeNull();
    expect(b.seMideEl).toBe('2026-11-15');
  });

  it('mensajeDePropuesta prefiere los campos, luego el detalle y luego un texto genérico', () => {
    expect(mensajeDePropuesta(new HttpErrorResponse({ status: 422, error: { campos: { fechaLimite: 'La fecha no puede ser anterior a hoy.' } } })))
      .toBe('La fecha no puede ser anterior a hoy.');
    expect(mensajeDePropuesta(new HttpErrorResponse({ status: 409, error: { detail: 'Ya no está pendiente.' } }))).toBe('Ya no está pendiente.');
    expect(mensajeDePropuesta(new Error('x'))).toContain('No se pudo completar');
  });
});
