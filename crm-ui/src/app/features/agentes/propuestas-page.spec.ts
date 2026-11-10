import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { hoyIso } from '../../core/agentes/propuestas';
import { ultimasSemanas } from '../../core/agentes/reportes';
import { PropuestasPage } from './propuestas-page';

const SEMANA = ultimasSemanas(new Date(), 2)[1];
const MARCAS = [
  { id: 'm1', nombre: 'Paraíso Renaser', slug: 'paraiso', iniciales: 'PR', color: '#123456', archivada: false, cuentas: 2 },
  { id: 'm2', nombre: 'Marca vieja', slug: 'vieja', iniciales: 'MV', color: '#654321', archivada: true, cuentas: 0 },
];

function reporte(extra: Record<string, unknown> = {}) {
  return {
    id: 't1', alcanceTipo: 'MARCA', alcanceId: 'm1', alcanceNombre: 'Paraíso Renaser', desde: SEMANA, hasta: SEMANA,
    estado: 'LISTA', motivo: null, intentos: 1, creadaEn: '2026-11-03T15:00:00Z', actualizadaEn: '2026-11-03T15:01:00Z',
    propuesta: {
      id: 'rp1', texto: '## Lo que pasó\nHubo **40** inscritos en la marca.', proveedor: 'FALSO', costoUsd: 0,
      creadaEn: '2026-11-03T15:01:00Z',
      validacion: { resultado: 'AUTOMATICO', regla: 'OK', reglaTexto: 'Pasó todas las reglas', detalle: null },
    },
    ...extra,
  };
}

function propuesta(extra: Record<string, unknown> = {}) {
  return {
    id: 'p1', reporteId: 't1', marcaId: 'm1', marca: 'Paraíso Renaser', semanaDesde: SEMANA, semanaHasta: SEMANA,
    tipo: 'CUENTA_O_DIA', tipoTexto: 'Cuenta o día del anuncio', cambio: 'Anunciar desde la cuenta que mejor convierte',
    dato: { cifra: 'inscritos', valor: 12 }, cifraObjetivo: 'inscritos', resultadoEsperado: 'Subir los inscritos un 15 %',
    pocaEvidencia: false, estado: 'PENDIENTE', resultados: [], creadaEn: '2026-11-03T15:01:00Z',
    validacion: { resultado: 'REVISION', regla: 'IMPLICA_ACCION_DE_PERSONA', reglaTexto: 'La tiene que ejecutar una persona', detalle: null },
    ...extra,
  };
}

const RESUMEN = [
  { tipo: 'CUENTA_O_DIA', tipoTexto: 'Cuenta o día del anuncio', medidas: 4, funcionaron: 3, noFuncionaron: 1, sinEvidencia: 0, aciertoPct: 75 },
  { tipo: 'MENSAJE_O_LANDING', tipoTexto: 'Mensaje o landing', medidas: 0, funcionaron: 0, noFuncionaron: 0, sinEvidencia: 0, aciertoPct: null },
];

describe('PropuestasPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.match(() => true));

  const el = (f: ComponentFixture<PropuestasPage>) => f.nativeElement as HTMLElement;
  const texto = (f: ComponentFixture<PropuestasPage>) => el(f).textContent ?? '';
  const boton = (f: ComponentFixture<PropuestasPage>, nombre: string) =>
    [...el(f).querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === nombre);

  const GET = (url: string) => (r: { method: string; url: string }) => r.method === 'GET' && r.url === url;

  /** Abre la pantalla con las marcas cargadas, sin marca elegida. */
  async function abrir(): Promise<ComponentFixture<PropuestasPage>> {
    const f = TestBed.createComponent(PropuestasPage);
    f.detectChanges();
    http.expectOne(GET('/api/admin/marcas')).flush(MARCAS);
    await f.whenStable();
    f.detectChanges();
    return f;
  }

  /** Elige la marca y contesta las tres lecturas (reportes, propuestas, resumen). */
  async function conMarca(reportes: unknown[], propuestas: unknown[], resumen: unknown[] = []): Promise<ComponentFixture<PropuestasPage>> {
    const f = await abrir();
    const select = el(f).querySelector<HTMLSelectElement>('select[aria-label="Marca"]')!;
    select.value = 'm1';
    select.dispatchEvent(new Event('change'));
    f.detectChanges();
    TestBed.tick();
    http.expectOne((r) => r.url === '/api/admin/agentes/reportes' && r.params.get('marcaId') === 'm1').flush(reportes);
    http.expectOne((r) => r.url === '/api/admin/agentes/propuestas' && r.params.get('marcaId') === 'm1').flush(propuestas);
    http.expectOne((r) => r.url === '/api/admin/agentes/propuestas/resumen' && r.params.get('marcaId') === 'm1').flush(resumen);
    await f.whenStable();
    f.detectChanges();
    return f;
  }

  async function esperar(f: ComponentFixture<PropuestasPage>): Promise<void> {
    await new Promise((r) => setTimeout(r, 0));
    TestBed.tick();
    f.detectChanges();
  }

  /** Después de una acción sobre una propuesta, la pantalla vuelve a leer la lista y el resumen. */
  async function contestarRelectura(f: ComponentFixture<PropuestasPage>, propuestas: unknown[]): Promise<void> {
    await esperar(f);
    http.expectOne(GET('/api/admin/agentes/propuestas')).flush(propuestas);
    http.expectOne(GET('/api/admin/agentes/propuestas/resumen')).flush(RESUMEN);
    await f.whenStable();
    f.detectChanges();
  }

  function escribir(input: HTMLInputElement | HTMLTextAreaElement, valor: string): void {
    input.value = valor;
    input.dispatchEvent(new Event('input'));
  }

  it('al abrir pide elegir una marca y ofrece solo las activas, con la semana pasada por defecto', async () => {
    const f = await abrir();
    expect(texto(f)).toContain('Elige una marca para ver o generar su reporte y sus propuestas.');
    const opciones = [...el(f).querySelectorAll('select[aria-label="Marca"] option')].map((o) => o.textContent?.trim());
    expect(opciones).toEqual(['Elige una marca', 'Paraíso Renaser']);
    expect(el(f).querySelector<HTMLSelectElement>('select[aria-label="Semana"]')?.value).toBe(SEMANA);
    expect(boton(f, 'Generar reporte de la marca')?.disabled).toBe(true);
  });

  it('pinta el reporte de la marca, sus propuestas con el dato y la insignia de poca evidencia, y el acierto por tipo', async () => {
    const f = await conMarca([reporte()], [propuesta({ pocaEvidencia: true })], RESUMEN);

    expect(el(f).querySelector('[data-texto] h4')?.textContent).toContain('Lo que pasó');
    expect(el(f).querySelector('[data-texto] b')?.textContent).toBe('40');
    const card = el(f).querySelector('[data-propuesta="p1"]')!;
    expect(card.textContent).toContain('Cuenta o día del anuncio');
    expect(card.querySelector('[data-cambio]')?.textContent).toContain('Anunciar desde la cuenta que mejor convierte');
    expect(card.querySelector('[data-dato]')?.textContent?.trim()).toBe('inscritos: 12');
    expect(card.querySelector('[data-esperado]')?.textContent).toContain('15 %');
    expect(card.querySelector('[data-poca-evidencia]')?.textContent).toContain('Poca evidencia');
    expect(card.querySelector('[data-validador]')?.textContent).toContain('La tiene que ejecutar una persona');

    // Solo las filas con propuestas medidas.
    const filas = [...el(f).querySelectorAll('[data-resumen] tbody tr')];
    expect(filas).toHaveLength(1);
    expect(filas[0].textContent).toContain('75 %');
  });

  it('sin propuestas dice que todavía no hay para esa marca y semana', async () => {
    const f = await conMarca([], []);
    expect(texto(f)).toContain('Todavía no hay propuestas para esta marca y semana');
    expect(texto(f)).toContain('Todavía no hay un reporte de esta semana');
    expect(texto(f)).toContain('Todavía no hay propuestas medidas para esta marca');
  });

  it('«Generar reporte de la marca» pide marca y semana y vuelve a leer', async () => {
    const f = await conMarca([], []);
    boton(f, 'Generar reporte de la marca')?.click();
    const pedido = http.expectOne((r) => r.method === 'POST' && r.url === '/api/admin/agentes/reportes');
    expect(pedido.request.body).toEqual({ marcaId: 'm1', semana: SEMANA });
    pedido.flush(reporte({ estado: 'PENDIENTE', propuesta: null }), { status: 202, statusText: 'Accepted' });
    await new Promise((r) => setTimeout(r, 0));
    TestBed.tick();

    http.expectOne((r) => r.method === 'GET' && r.url === '/api/admin/agentes/reportes').flush([reporte({ estado: 'PENDIENTE', propuesta: null })]);
    http.expectOne(GET('/api/admin/agentes/propuestas')).flush([]);
    await f.whenStable();
    f.detectChanges();
    expect(texto(f)).toContain('En la cola');
    expect(texto(f)).toContain('se actualiza sola');
  });

  it('una propuesta bloqueada solo se puede descartar', async () => {
    const f = await conMarca([reporte()], [
      propuesta({ validacion: { resultado: 'BLOQUEADO', regla: 'DATO_NO_EN_CONTEXTO', reglaTexto: 'El dato no está en el CRM', detalle: null } }),
    ]);
    expect(boton(f, 'Aprobar')).toBeUndefined();
    expect(boton(f, 'Editar')).toBeUndefined();
    expect(boton(f, 'Descartar')).toBeDefined();
    expect(texto(f)).toContain('solo se puede descartar');
  });

  it('aprobar pide responsable y fecha, no acepta una fecha pasada y manda la tarea', async () => {
    const f = await conMarca([reporte()], [propuesta()]);
    boton(f, 'Aprobar')?.click();
    f.detectChanges();
    const form = el(f).querySelector('form')!;
    const [responsable, fecha] = [...form.querySelectorAll<HTMLInputElement>('input')];

    // Sin responsable ni fecha no se manda nada.
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    f.detectChanges();
    expect(el(f).querySelector('[data-error-tarea]')?.textContent).toContain('quién del equipo');
    http.expectNone((r) => r.method === 'POST');

    escribir(responsable, 'Ana Torres');
    escribir(fecha, '2020-01-01');
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    f.detectChanges();
    expect(el(f).querySelector('[data-error-tarea]')?.textContent).toContain('anterior a hoy');
    http.expectNone((r) => r.method === 'POST');

    const limite = hoyIso(new Date(Date.now() + 5 * 86_400_000));
    escribir(fecha, limite);
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    const pedido = http.expectOne((r) => r.method === 'POST' && r.url === '/api/admin/agentes/propuestas/p1/aprobar');
    expect(pedido.request.body).toEqual({ responsable: 'Ana Torres', fechaLimite: limite });
    pedido.flush(propuesta({ estado: 'APROBADA', responsable: 'Ana Torres', fechaLimite: limite }));
    await contestarRelectura(f, [propuesta({ estado: 'APROBADA', responsable: 'Ana Torres', fechaLimite: limite })]);

    expect(texto(f)).toContain('Aprobada: por hacer');
    expect(el(f).querySelector('[data-tarea]')?.textContent).toContain('Ana Torres');
    expect(boton(f, 'Marcar hecha')).toBeDefined();
    expect(boton(f, 'Cambiar responsable o fecha')).toBeDefined();
  });

  it('editar manda el cambio y el resultado esperado', async () => {
    const f = await conMarca([reporte()], [propuesta()]);
    boton(f, 'Editar')?.click();
    f.detectChanges();
    const form = el(f).querySelector('form')!;
    const [cambio, esperado] = [...form.querySelectorAll<HTMLTextAreaElement>('textarea')];
    expect(cambio.value).toContain('Anunciar desde');
    escribir(cambio, 'Mover el anuncio a los martes');
    escribir(esperado, 'Más registros los martes');
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    const pedido = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/admin/agentes/propuestas/p1');
    expect(pedido.request.body).toEqual({ cambio: 'Mover el anuncio a los martes', resultadoEsperado: 'Más registros los martes' });
    pedido.flush(propuesta({ cambio: 'Mover el anuncio a los martes' }));
    await contestarRelectura(f, [propuesta({ cambio: 'Mover el anuncio a los martes' })]);
    expect(el(f).querySelector('[data-cambio]')?.textContent).toContain('los martes');
  });

  it('descartar y marcar hecha llaman a su ruta', async () => {
    const f = await conMarca([reporte()], [propuesta(), propuesta({ id: 'p2', estado: 'APROBADA', responsable: 'Luis', fechaLimite: '2026-12-01' })]);
    boton(f, 'Descartar')?.click();
    http.expectOne((r) => r.method === 'POST' && r.url === '/api/admin/agentes/propuestas/p1/descartar').flush(propuesta({ estado: 'DESCARTADA' }));
    await contestarRelectura(f, [propuesta({ estado: 'DESCARTADA' }), propuesta({ id: 'p2', estado: 'APROBADA', responsable: 'Luis', fechaLimite: '2026-12-01' })]);

    boton(f, 'Marcar hecha')?.click();
    http.expectOne((r) => r.method === 'POST' && r.url === '/api/admin/agentes/propuestas/p2/hecha').flush(propuesta({ id: 'p2', estado: 'HECHA' }));
    await contestarRelectura(f, [propuesta({ estado: 'DESCARTADA' }), propuesta({ id: 'p2', estado: 'HECHA', hechaEn: new Date().toISOString(), responsable: 'Luis' })]);
    expect(el(f).querySelector('[data-propuesta="p2"]')?.textContent).toContain('Se mide el');
  });

  it('una propuesta hecha muestra el resultado a 7 días con su veredicto y su mejora, y la fecha del de 14', async () => {
    const hecha = new Date(Date.now() - 8 * 86_400_000).toISOString();
    const f = await conMarca([reporte()], [
      propuesta({
        estado: 'HECHA', responsable: 'Ana', fechaLimite: '2026-11-01', hechaEn: hecha,
        resultados: [{ plazoDias: 7, veredicto: 'FUNCIONO', mejoraPct: 20, medidoEl: hoyIso(), valorAntes: 10, valorDespues: 12 }],
      }),
    ]);
    const siete = el(f).querySelector('[data-plazo="7"]')!;
    expect(siete.textContent).toContain('Funcionó');
    expect(siete.textContent).toContain('+20 %');
    expect(el(f).querySelector('[data-plazo="14"]')?.textContent).toContain('Se mide el');
  });

  it('si no cargan las propuestas muestra el error y «Reintentar» vuelve a pedirlas', async () => {
    const f = await abrir();
    const select = el(f).querySelector<HTMLSelectElement>('select[aria-label="Marca"]')!;
    select.value = 'm1';
    select.dispatchEvent(new Event('change'));
    f.detectChanges();
    TestBed.tick();
    http.expectOne((r) => r.url === '/api/admin/agentes/reportes').flush({}, { status: 500, statusText: 'Error' });
    http.expectOne((r) => r.url === '/api/admin/agentes/propuestas').flush([]);
    http.expectOne((r) => r.url === '/api/admin/agentes/propuestas/resumen').flush([]);
    await f.whenStable();
    f.detectChanges();
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('No se pudo completar');

    boton(f, 'Reintentar')?.click();
    TestBed.tick();
    http.expectOne((r) => r.method === 'GET' && r.url === '/api/admin/agentes/reportes').flush([]);
    http.expectOne(GET('/api/admin/agentes/propuestas')).flush([]);
    http.expectOne(GET('/api/admin/agentes/propuestas/resumen')).flush([]);
    await f.whenStable();
    f.detectChanges();
    expect(texto(f)).toContain('Todavía no hay propuestas para esta marca y semana');
  });
});
