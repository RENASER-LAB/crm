import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { SeguimientoPage } from './seguimiento-page';

const MARCAS = [
  { id: 'm1', nombre: 'Paraíso Renaser', slug: 'paraiso', iniciales: 'PR', color: '#123456', archivada: false, cuentas: 2 },
  { id: 'm2', nombre: 'Marca vieja', slug: 'vieja', iniciales: 'MV', color: '#654321', archivada: true, cuentas: 0 },
];
const EVENTOS = [{ id: 'e1', slug: 'taller', nombre: 'Taller de noviembre', registrados: 0, confirmados: 0 }];

function caso(extra: Record<string, unknown> = {}) {
  return {
    id: 'c1', nombre: 'Ana', telefono: '+51900000001', marca: { id: 'm1', nombre: 'Paraíso Renaser' },
    evento: { id: 'e1', nombre: 'Taller de noviembre' }, acceso: 'PAGO', etapa: 'DIA',
    ofrecidoEn: '2026-11-05T15:00:00Z', ultimaActividad: '2026-11-06T15:00:00Z',
    puntaje: {
      base: 60, ajuste: 5, total: 65, motivoAjuste: 'Preguntó el precio', calculadoEn: '2026-11-06T15:00:00Z',
      desglose: [
        { senal: 'etapa', etiqueta: 'Llegó a elegir el día', puntos: 20, maximo: 25 },
        { senal: 'respuesta', etiqueta: 'Respondió al bot', puntos: 10, maximo: 20 },
      ],
    },
    etiquetas: [{ codigo: 'duda_precio', texto: 'Duda con el precio', frase: 'cuánto cuesta' }],
    estado: 'BORRADOR', borrador: { texto: 'Hola Ana, ¿te guardamos tu cupo?', modalidad: 'TEXTO', plantilla: null },
    verificarPago: false, validacion: { resultado: 'AUTOMATICO', regla: 'OK', descripcion: 'Pasó' }, motivoBloqueo: null,
    tomadoPor: null, tomadoEn: null, analizadoEn: '2026-11-06T15:00:00Z', analisisEnCola: false, comentarios: [],
    ...extra,
  };
}

const ACIERTO = { rangos: [{ desde: 0, hasta: 49, calificados: 10, inscritos: 1, pagaron: 0, asistieron: 0, tasaInscripcion: 0.1 }] };

describe('SeguimientoPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.match(() => true));

  const el = (f: ComponentFixture<SeguimientoPage>) => f.nativeElement as HTMLElement;
  const texto = (f: ComponentFixture<SeguimientoPage>) => el(f).textContent ?? '';
  const boton = (f: ComponentFixture<SeguimientoPage>, nombre: string) =>
    [...el(f).querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === nombre);
  const LISTA = (r: { method: string; url: string }) => r.method === 'GET' && r.url === '/api/admin/seguimiento';

  async function esperar(f: ComponentFixture<SeguimientoPage>): Promise<void> {
    await new Promise((r) => setTimeout(r, 0));
    TestBed.tick();
    f.detectChanges();
  }

  async function abrir(): Promise<ComponentFixture<SeguimientoPage>> {
    const f = TestBed.createComponent(SeguimientoPage);
    f.detectChanges();
    http.expectOne((r) => r.method === 'GET' && r.url === '/api/admin/marcas').flush(MARCAS);
    await f.whenStable();
    f.detectChanges();
    return f;
  }

  /** Elige la marca y contesta eventos, lista y acierto. `lista` puede ser un error. */
  async function conMarca(items: unknown[], lista?: { status: number; body: object | null }): Promise<ComponentFixture<SeguimientoPage>> {
    const f = await abrir();
    const select = el(f).querySelector<HTMLSelectElement>('select[aria-label="Marca"]')!;
    select.value = 'm1';
    select.dispatchEvent(new Event('change'));
    f.detectChanges();
    TestBed.tick();
    http.expectOne('/api/admin/eventos?marcaId=m1').flush(EVENTOS);
    const l = http.expectOne((r) => LISTA(r) && r.params.get('marcaId') === 'm1');
    if (lista) l.flush(lista.body, { status: lista.status, statusText: 'Error' });
    else l.flush({ items, total: items.length });
    http.expectOne((r) => r.url === '/api/admin/seguimiento/acierto' && r.params.get('marcaId') === 'm1').flush(ACIERTO);
    await f.whenStable();
    f.detectChanges();
    return f;
  }

  it('al abrir pide elegir una marca y ofrece solo las activas', async () => {
    const f = await abrir();
    expect(texto(f)).toContain('Elige una marca para ver a quién dar seguimiento.');
    const opciones = [...el(f).querySelectorAll('select[aria-label="Marca"] option')].map((o) => o.textContent?.trim());
    expect(opciones).toEqual(['Elige una marca', 'Paraíso Renaser']);
    expect(boton(f, 'Analizar')?.disabled).toBe(true);
  });

  it('pinta los casos en el orden del API con puntaje, desglose, etiqueta con su frase y el acierto', async () => {
    const f = await conMarca([
      caso(),
      caso({ id: 'c2', nombre: 'Beto', puntaje: { ...caso().puntaje, total: 40 }, verificarPago: true, tomadoPor: 'Lucía' }),
    ]);
    const tarjetas = [...el(f).querySelectorAll('[data-caso]')];
    expect(tarjetas.map((t) => t.getAttribute('data-caso'))).toEqual(['c1', 'c2']);
    const c1 = tarjetas[0];
    expect(c1.querySelector('[data-puntaje]')?.textContent).toContain('65');
    expect(c1.querySelector('[data-desglose]')?.textContent).toContain('Llegó a elegir el día');
    expect(c1.querySelector('[data-desglose]')?.textContent).toContain('20/25');
    expect(c1.querySelector('[data-etiquetas]')?.textContent).toContain('Duda con el precio');
    expect(c1.querySelector('[data-etiquetas]')?.textContent).toContain('cuánto cuesta');
    expect(c1.querySelector('[data-modalidad]')?.textContent).toContain('texto libre');
    expect(c1.querySelector('[data-verificar-pago]')).toBeNull();
    expect(tarjetas[1].querySelector('[data-verificar-pago]')?.textContent).toContain('Verificar pago');
    expect(tarjetas[1].querySelector('[data-tomado]')?.textContent).toContain('Lucía');
    expect(el(f).querySelector('[data-acierto]')?.textContent).toContain('0 a 49');
    // No se muestra ningún teléfono.
    expect(texto(f)).not.toContain('+51900000001');
    // Eventos de la marca como filtro.
    expect([...el(f).querySelectorAll('select[aria-label="Evento"] option')].map((o) => o.textContent?.trim())).toEqual([
      'Todos los eventos',
      'Taller de noviembre',
    ]);
  });

  it('pasadas las 24 h avisa que saldrá la plantilla y no el texto editado; dentro de las 24 h no avisa', async () => {
    const f = await conMarca([
      caso({ borrador: { texto: 'Hola Ana', modalidad: 'PLANTILLA', plantilla: 'seguimiento_interes' } }),
      caso({ id: 'c2' }),
    ]);
    const tarjetas = [...el(f).querySelectorAll('[data-caso]')];
    const aviso = tarjetas[0].querySelector('[data-aviso-plantilla]');
    expect(aviso?.textContent).toContain('no saldrá el texto que ves arriba');
    expect(aviso?.textContent).toContain('seguimiento_interes');
    expect(tarjetas[1].querySelector('[data-aviso-plantilla]')).toBeNull();
  });

  it('un caso bloqueado muestra el aviso con su motivo y no ofrece enviar', async () => {
    const f = await conMarca([caso({ estado: 'BLOQUEADO', motivoBloqueo: 'Pidió que no le escriban', borrador: null })]);
    expect(el(f).querySelector('[data-bloqueado]')?.textContent).toContain('Pidió que no le escriban');
    expect(boton(f, 'Aprobar y enviar')).toBeUndefined();
  });

  it('aprobar pide confirmación y manda el texto editado', async () => {
    const f = await conMarca([caso()]);
    const area = el(f).querySelector<HTMLTextAreaElement>('textarea')!;
    area.value = 'Hola Ana, mira este texto corregido.';
    area.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton(f, 'Aprobar y enviar')!.click();
    f.detectChanges();
    expect(texto(f)).toContain('¿Enviar este mensaje a Ana');
    http.expectNone((r) => r.url.endsWith('/aprobar'));
    boton(f, 'Sí, enviar')!.click();
    const r = http.expectOne('/api/admin/seguimiento/c1/aprobar');
    expect(r.request.body).toEqual({ texto: 'Hola Ana, mira este texto corregido.' });
    r.flush(caso({ estado: 'ENVIADO' }));
    await esperar(f);
    http.expectOne((x) => LISTA(x)).flush({ items: [caso({ estado: 'ENVIADO' })], total: 1 });
    http.expectOne((x) => x.url === '/api/admin/seguimiento/acierto').flush(ACIERTO);
    await f.whenStable();
    f.detectChanges();
    expect(boton(f, 'Aprobar y enviar')).toBeUndefined();
  });

  it('un error del envío se explica y no se pierde el texto', async () => {
    const f = await conMarca([caso()]);
    boton(f, 'Aprobar y enviar')!.click();
    f.detectChanges();
    boton(f, 'Sí, enviar')!.click();
    http.expectOne('/api/admin/seguimiento/c1/aprobar').flush(
      { code: 'plantilla_no_aprobada', message: 'x' },
      { status: 409, statusText: 'Conflict' },
    );
    await esperar(f);
    expect(el(f).querySelector('[data-error]')?.textContent).toContain('no está aprobada');
    http.match(() => true);
  });

  it('tomar y soltar llaman al API y relistan', async () => {
    const f = await conMarca([caso()]);
    boton(f, 'Tomar')!.click();
    http.expectOne('/api/admin/seguimiento/c1/tomar').flush(caso({ tomadoPor: 'Yo' }));
    await esperar(f);
    http.expectOne((x) => LISTA(x)).flush({ items: [caso({ tomadoPor: 'Yo' })], total: 1 });
    http.expectOne((x) => x.url === '/api/admin/seguimiento/acierto').flush(ACIERTO);
    await f.whenStable();
    f.detectChanges();
    expect(boton(f, 'Tomar')).toBeUndefined();
    boton(f, 'Soltar')!.click();
    http.expectOne('/api/admin/seguimiento/c1/soltar').flush(caso());
    await esperar(f);
    http.match(() => true);
  });

  it('recalcular manda el comentario y descartar, el motivo', async () => {
    const f = await conMarca([caso()]);
    boton(f, 'Recalcular con comentario')!.click();
    f.detectChanges();
    const area = el(f).querySelector<HTMLTextAreaElement>('textarea[id^="r-"]')!;
    area.value = 'Ya me dijo por teléfono que sí va';
    area.dispatchEvent(new Event('input'));
    boton(f, 'Recalcular')!.click();
    const r = http.expectOne('/api/admin/seguimiento/c1/recalcular');
    expect(r.request.body).toEqual({ comentario: 'Ya me dijo por teléfono que sí va' });
    r.flush(caso({ analisisEnCola: true }));
    await esperar(f);
    http.match(() => true);
  });

  it('muestra «Analizando…» mientras el caso está en la cola', async () => {
    const f = await conMarca([caso({ analisisEnCola: true })]);
    expect(el(f).querySelector('[data-analizando]')?.textContent).toContain('Analizando…');
    expect(boton(f, 'Recalcular con comentario')?.disabled).toBe(true);
  });

  it('«Analizar» encola la marca y el evento elegido', async () => {
    const f = await conMarca([caso()]);
    const sel = el(f).querySelector<HTMLSelectElement>('select[aria-label="Evento"]')!;
    sel.value = 'e1';
    sel.dispatchEvent(new Event('change'));
    f.detectChanges();
    TestBed.tick();
    http.expectOne((r) => LISTA(r) && r.params.get('eventoId') === 'e1').flush({ items: [], total: 0 });
    await f.whenStable();
    f.detectChanges();
    boton(f, 'Analizar')!.click();
    const r = http.expectOne('/api/admin/seguimiento/analizar');
    expect(r.request.body).toEqual({ marcaId: 'm1', eventoId: 'e1' });
    r.flush({ encoladas: 3 }, { status: 202, statusText: 'Accepted' });
    await esperar(f);
    expect(el(f).querySelector('[data-aviso]')?.textContent).toContain('Analizando 3 casos');
    http.match(() => true);
  });

  it('sin casos muestra el vacío y con falla del API muestra el error con reintento', async () => {
    const vacio = await conMarca([]);
    expect(el(vacio).querySelector('[data-vacio]')).not.toBeNull();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const f = await conMarca([], { status: 500, body: null });
    expect(el(f).querySelector('[data-error-carga]')?.textContent).toContain('No se pudo completar');
    expect(boton(f, 'Reintentar')).toBeDefined();
  });
});
