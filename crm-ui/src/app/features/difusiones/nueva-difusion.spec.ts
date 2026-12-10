import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { PedidoDifusion } from '../../core/difusiones/difusiones-api';
import { DEBOUNCE_VISTA_MS, NuevaDifusion, ejemploSinNombre, variablesDe } from './nueva-difusion';

const BASE = '/api/admin/difusiones';
const MARCAS = [{ id: 'm1', nombre: 'Escuela', slug: 'e', iniciales: 'E', color: '#000', archivada: false, cuentas: 1 }];
const NUMEROS = [
  { id: 'n1', nombre: 'Kelin', numeroVisible: '51969485100', estado: 'ACTIVO', principal: true },
  { id: 'n2', nombre: 'Pausado', numeroVisible: '51911111111', estado: 'PAUSADO', principal: false },
];
const PLANTILLAS = [
  { nombre: 'promo', idioma: 'es', categoria: 'MARKETING', cuerpo: 'Hola {{1}}, el taller es el {{2}}.', variables: 2, botones: ['Quiero ir', 'Ahora no'] },
];
const LISTAS = [{ id: 'l1', nombre: 'Asistentes', archivo: 'a.xlsx', aceptaron: 40, creadoEn: '2026-12-01T10:00:00Z' }];
const VISTA = { publico: 37, fuera: { baja: 2, postulante: 1, noAcepto: 0, repetidos: 3 }, ejemplo: 'Hola *Ana*, el taller es el sábado.' };

describe('variablesDe', () => {
  it('arma {nombre} o el texto fijo por cada variable', () => {
    expect(variablesDe(2, { '1': { modo: 'nombre', texto: '' }, '2': { modo: 'texto', texto: ' sábado ' } })).toEqual({ '1': '{nombre}', '2': 'sábado' });
  });
  it('devuelve nulo si un texto fijo está vacío', () => {
    expect(variablesDe(1, { '1': { modo: 'texto', texto: ' ' } })).toBeNull();
  });
});

describe('ejemploSinNombre', () => {
  it('cambia el nombre de muestra por el respaldo', () => {
    expect(ejemploSinNombre('Hola *Ana*, hola Ana', 'de nuevo')).toBe('Hola *de nuevo*, hola de nuevo');
  });
  it('con {telefono} usa un número de muestra con espacios', () => {
    expect(ejemploSinNombre('Hola Ana', '{telefono}')).toBe('Hola 987 654 321');
  });
});

describe('NuevaDifusion', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<NuevaDifusion>;
  let raiz: HTMLElement;
  const q = (id: string) => raiz.querySelector<HTMLElement>('#' + id);
  // Con el reloj falso `whenStable` no vuelve: se dejan correr las promesas pendientes y se repinta.
  const repintar = async () => { await vi.advanceTimersByTimeAsync(0); f.detectChanges(); await vi.advanceTimersByTimeAsync(0); f.detectChanges(); };
  const poner = (id: string, valor: string, evento = 'input') => {
    const e = q(id) as HTMLInputElement | HTMLSelectElement;
    e.value = valor;
    e.dispatchEvent(new Event(evento));
  };

  async function abrir(plantillas = PLANTILLAS) {
    f = TestBed.createComponent(NuevaDifusion);
    f.detectChanges();
    raiz = f.nativeElement as HTMLElement;
    http.expectOne('/api/admin/marcas').flush(MARCAS);
    http.expectOne((r) => r.url.endsWith('/numeros-whatsapp')).flush(NUMEROS);
    await repintar();
    http.expectOne((r) => r.url === `${BASE}/listas`).flush(LISTAS);
    http.expectOne((r) => r.url === `${BASE}/plantillas`).flush(plantillas);
    await repintar();
  }
  /** Completa lo mínimo: plantilla elegida, texto de la variable 2, respaldo y una lista. */
  async function completar() {
    poner('dif-plantilla', 'promo|es', 'change');
    await repintar();
    poner('dif-var-2-texto', 'sábado');
    poner('dif-respaldo', 'amigo');
    (q('dif-lista-l1') as HTMLInputElement).click();
    await repintar();
  }

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => { vi.useRealTimers(); f?.destroy(); http.verify(); });

  it('ofrece solo los números activos y carga sus plantillas aprobadas', async () => {
    await abrir();
    const opciones = Array.from(raiz.querySelectorAll('#dif-numero option')).map((o) => o.textContent);
    expect(opciones.length).toBe(1);
    expect(opciones[0]).toContain('Kelin');
    expect((q('dif-enviar') as HTMLButtonElement).disabled).toBe(true);
  });

  it('sin plantillas aprobadas dice que las que están en revisión no aparecen', async () => {
    await abrir([]);
    expect(q('dif-sin-plantillas')?.textContent).toContain('en revisión');
  });

  it('un campo por cada {{n}}; la primera trae «Nombre de la persona» y el respaldo aparece', async () => {
    await abrir();
    poner('dif-plantilla', 'promo|es', 'change');
    await repintar();
    expect(q('dif-var-1-modo')).not.toBeNull();
    expect((q('dif-var-1-modo') as HTMLSelectElement).value).toBe('nombre');
    expect(q('dif-var-2-texto')).not.toBeNull();
    expect(q('dif-respaldo')).not.toBeNull();
  });

  it('pide la vista previa con espera y muestra cifra, quiénes quedan fuera y la burbuja con botones', async () => {
    await abrir();
    await completar();
    expect(http.match(`${BASE}/vista-previa`).length).toBe(0);
    await vi.advanceTimersByTimeAsync(DEBOUNCE_VISTA_MS + 10);
    const r = http.expectOne(`${BASE}/vista-previa`);
    const cuerpo = r.request.body as PedidoDifusion;
    expect(cuerpo).toEqual({
      marcaId: 'm1', cuentaId: 'n1', plantilla: 'promo', idioma: 'es', variables: { '1': '{nombre}', '2': 'sábado' },
      respaldoNombre: 'amigo', fuentes: { listas: ['l1'], inscritosAnteriores: false },
    });
    r.flush(VISTA);
    await repintar();
    expect(q('dif-publico')?.textContent).toContain('37');
    const fuera = q('dif-fuera')?.textContent ?? '';
    expect(fuera).toContain('2 con baja');
    expect(fuera).toContain('1 postulante');
    expect(fuera).toContain('3 repetidos');
    expect(fuera).not.toContain('no aceptó');
    expect(q('dif-burbuja')?.textContent).toContain('Hola Ana');
    expect(q('dif-botones-wa')?.textContent).toContain('Quiero ir');
    expect(q('dif-enviar')?.textContent).toContain('Enviar a 37 personas');
  });

  it('varios cambios seguidos mandan una sola vista previa', async () => {
    await abrir();
    await completar();
    await vi.advanceTimersByTimeAsync(100);
    poner('dif-var-2-texto', 'domingo');
    await vi.advanceTimersByTimeAsync(DEBOUNCE_VISTA_MS + 10);
    const r = http.expectOne(`${BASE}/vista-previa`);
    expect((r.request.body as PedidoDifusion).variables['2']).toBe('domingo');
    r.flush(VISTA);
  });

  it('«Enviar» abre un diálogo con cifra, plantilla y número; confirmar manda la clave y va al resultado', async () => {
    await abrir();
    await completar();
    await vi.advanceTimersByTimeAsync(DEBOUNCE_VISTA_MS + 10);
    http.expectOne(`${BASE}/vista-previa`).flush(VISTA);
    await repintar();
    const ir = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    (q('dif-enviar') as HTMLButtonElement).click();
    await repintar();
    const dialogo = raiz.querySelector('[role="dialog"]')?.textContent ?? '';
    expect(dialogo).toContain('37 personas');
    expect(dialogo).toContain('promo');
    expect(dialogo).toContain('Kelin');
    (q('dif-confirmar') as HTMLButtonElement).click();
    const r = http.expectOne((x) => x.url === BASE && x.method === 'POST');
    const clave = r.request.headers.get('Idempotency-Key');
    expect(clave).toMatch(/^[0-9a-f-]{36}$/);
    r.flush({ id: 'd7', publico: 37 });
    await repintar();
    expect(ir).toHaveBeenCalledWith(['/difusiones', 'd7']);
  });

  it('si el envío falla, muestra el mensaje y el reintento reusa la misma clave', async () => {
    await abrir();
    await completar();
    await vi.advanceTimersByTimeAsync(DEBOUNCE_VISTA_MS + 10);
    http.expectOne(`${BASE}/vista-previa`).flush(VISTA);
    await repintar();
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    (q('dif-enviar') as HTMLButtonElement).click();
    await repintar();
    (q('dif-confirmar') as HTMLButtonElement).click();
    const r1 = http.expectOne((x) => x.url === BASE && x.method === 'POST');
    r1.flush({ code: 'x', message: 'Falta la plantilla en la cuenta de Kelin' }, { status: 422, statusText: 'x' });
    await repintar();
    expect(raiz.querySelector('[role="dialog"]')?.textContent).toContain('Falta la plantilla en la cuenta de Kelin');
    (q('dif-confirmar') as HTMLButtonElement).click();
    const r2 = http.expectOne((x) => x.url === BASE && x.method === 'POST');
    expect(r2.request.headers.get('Idempotency-Key')).toBe(r1.request.headers.get('Idempotency-Key'));
    r2.flush({ id: 'd1', publico: 37 });
  });

  it('con público 0 el botón queda apagado y lo explica', async () => {
    await abrir();
    await completar();
    await vi.advanceTimersByTimeAsync(DEBOUNCE_VISTA_MS + 10);
    http.expectOne(`${BASE}/vista-previa`).flush({ ...VISTA, publico: 0 });
    await repintar();
    expect((q('dif-enviar') as HTMLButtonElement).disabled).toBe(true);
    expect(q('dif-publico-vacio')).not.toBeNull();
  });

  it('el respaldo viene con «de nuevo» y no hace falta escribirlo', async () => {
    await abrir();
    poner('dif-plantilla', 'promo|es', 'change');
    await repintar();
    expect((q('dif-respaldo') as HTMLInputElement).value).toBe('de nuevo');
    poner('dif-var-2-texto', 'sábado');
    (q('dif-lista-l1') as HTMLInputElement).click();
    await repintar();
    await vi.advanceTimersByTimeAsync(DEBOUNCE_VISTA_MS + 10);
    const r = http.expectOne(`${BASE}/vista-previa`);
    expect((r.request.body as PedidoDifusion).respaldoNombre).toBe('de nuevo');
    r.flush(VISTA);
  });

  it('los botones rápidos cambian el respaldo; «El número de la persona» manda {telefono} y se ve legible', async () => {
    await abrir();
    await completar();
    await vi.advanceTimersByTimeAsync(DEBOUNCE_VISTA_MS + 10);
    http.expectOne(`${BASE}/vista-previa`).flush(VISTA);
    await repintar();
    const botones = Array.from(raiz.querySelectorAll('.rapido')).map((b) => b.textContent?.trim());
    expect(botones).toEqual(['de nuevo', '👋', 'El número de la persona']);
    (q('dif-respaldo-2') as HTMLButtonElement).click();
    await repintar();
    expect((q('dif-respaldo') as HTMLInputElement).value).toBe('El número de la persona');
    await vi.advanceTimersByTimeAsync(DEBOUNCE_VISTA_MS + 10);
    const r = http.expectOne(`${BASE}/vista-previa`);
    expect((r.request.body as PedidoDifusion).respaldoNombre).toBe('{telefono}');
    r.flush(VISTA);
    await repintar();
    expect(q('dif-sin-nombre')?.textContent).toContain('Si no tiene nombre:');
    expect(q('dif-sin-nombre')?.textContent).toContain('987 654 321');
    (q('dif-respaldo-1') as HTMLButtonElement).click();
    await repintar();
    expect((q('dif-respaldo') as HTMLInputElement).value).toBe('👋');
    await vi.advanceTimersByTimeAsync(DEBOUNCE_VISTA_MS + 10);
    http.expectOne(`${BASE}/vista-previa`).flush(VISTA);
  });

  it('se puede escribir un texto propio y la segunda línea lo usa', async () => {
    await abrir();
    await completar();
    await vi.advanceTimersByTimeAsync(DEBOUNCE_VISTA_MS + 10);
    http.expectOne(`${BASE}/vista-previa`).flush(VISTA);
    await repintar();
    expect(q('dif-sin-nombre')?.textContent).toContain('Hola amigo, el taller');
    expect(q('dif-burbuja')?.textContent).toContain('Hola Ana');
  });

  it('con invitacion_evento pide el evento: sin elegirlo no hay vista previa ni se puede enviar', async () => {
    const invitacion = { nombre: 'invitacion_evento', idioma: 'es', categoria: 'MARKETING', cuerpo: 'Hola {{1}}, te invitamos a {{2}}, el {{3}}.', variables: 3, botones: ['Sí, inscribirme', 'Ahora no'] };
    await abrir([invitacion]);
    poner('dif-plantilla', 'invitacion_evento|es', 'change');
    await repintar();
    http.expectOne('/api/admin/eventos?marcaId=m1').flush([{ id: 'e1', nombre: 'Masterclass' }]);
    await repintar();
    poner('dif-var-2-texto', 'Masterclass');
    poner('dif-var-3-texto', 'sáb 20/12');
    (q('dif-lista-l1') as HTMLInputElement).click();
    await repintar();
    await vi.advanceTimersByTimeAsync(DEBOUNCE_VISTA_MS + 10);
    expect(http.match(`${BASE}/vista-previa`).length).toBe(0);
    expect(q('dif-evento-requerido')?.textContent).toContain('elige cuál');
    expect((q('dif-enviar') as HTMLButtonElement).disabled).toBe(true);
    poner('dif-evento', 'e1', 'change');
    await repintar();
    await vi.advanceTimersByTimeAsync(DEBOUNCE_VISTA_MS + 10);
    const r = http.expectOne(`${BASE}/vista-previa`);
    expect((r.request.body as PedidoDifusion).eventoId).toBe('e1');
    r.flush({ ...VISTA, fuera: { ...VISTA.fuera, inscritos: 4 } });
    await repintar();
    expect(q('dif-evento-requerido')).toBeNull();
    expect(q('dif-fuera')?.textContent).toContain('4 ya inscritos en el evento');
  });

  it('con otra plantilla no pide evento ni lo manda', async () => {
    await abrir();
    await completar();
    expect(q('dif-evento')).toBeNull();
    await vi.advanceTimersByTimeAsync(DEBOUNCE_VISTA_MS + 10);
    const r = http.expectOne(`${BASE}/vista-previa`);
    expect('eventoId' in (r.request.body as object)).toBe(false);
    r.flush(VISTA);
  });
});
