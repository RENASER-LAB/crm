import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { RespuestaBot } from '../../core/bot/respuestas-bot';
import { FlujosEvento } from './flujos-evento';

const EVENTO = 'e1';

function r(id: string, extra: Partial<RespuestaBot> = {}): RespuestaBot {
  return {
    id, eventoId: EVENTO, titulo: id, disparadores: [id], texto: `texto ${id}`, botones: [], activo: true, orden: 0,
    ...extra,
  };
}

const PRECIO = r('💰 Precio y pago', {
  inicio: true, borrador: true, activo: false,
  botones: [{ titulo: '💳 Cómo pagar', accion: 'RESPUESTA', destino: 'pagar' }, { titulo: '✍️ Inscribirme', accion: 'INSCRIBIRME', destino: null }],
});
const PAGAR = { ...r('pagar', { borrador: true, activo: false }), titulo: '💳 Cómo pagar', botones: [{ titulo: '🏠 Menú', accion: 'MENU' as const, destino: null }] };
const SUELTA = r('Estacionamiento');

describe('FlujosEvento', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<FlujosEvento>;
  let cambios: number;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  const texto = () => (f.nativeElement as HTMLElement).textContent ?? '';
  const boton = (inicio: string) =>
    [...(f.nativeElement as HTMLElement).querySelectorAll('button')].find((b) => b.textContent?.trim().startsWith(inicio))!;
  const listo = async () => {
    await new Promise((res) => setTimeout(res, 0));
    await f.whenStable();
    f.detectChanges();
  };

  async function montar(respuestas: RespuestaBot[], ia = false): Promise<void> {
    f = TestBed.createComponent(FlujosEvento);
    cambios = 0;
    f.componentInstance.cambio.subscribe(() => cambios++);
    f.componentRef.setInput('eventoId', EVENTO);
    f.componentRef.setInput('respuestas', respuestas);
    f.detectChanges();
    await listo();
    http.expectOne(`/api/admin/bot/eventos/${EVENTO}/respuesta-ia`).flush({ activo: ia });
    await listo();
  }

  it('sin entradas dice que el evento no tiene flujos y ofrece crearlos', async () => {
    await montar([SUELTA]);
    expect(texto()).toContain('todavía no tiene flujos');
    expect(texto()).toContain('Solo por palabras');
    expect(texto()).toContain('Estacionamiento');
    expect(boton('✨ Crear flujos sugeridos')).toBeTruthy();
    http.verify();
  });

  it('dibuja el árbol: la entrada, el botón que lleva al siguiente paso y las salidas', async () => {
    await montar([PRECIO, PAGAR]);
    const arbol = (f.nativeElement as HTMLElement).querySelector('.arbol.raiz')!;
    expect(arbol.textContent).toContain('💰 Precio y pago');
    expect(arbol.textContent).toContain('↳ «💳 Cómo pagar»');
    expect(arbol.textContent).toContain('✍️ Inscribirme');
    expect(arbol.querySelectorAll('.badge.borrador').length).toBe(2);
    expect(texto()).toContain('Activar todos los borradores (2)');
    http.verify();
  });

  it('crear flujos sugeridos: llama al servidor, avisa que son borradores y pide recargar', async () => {
    await montar([]);
    boton('✨ Crear flujos sugeridos').click();
    f.detectChanges();
    expect(texto()).toContain('Creando…');

    const req = http.expectOne((q) => q.method === 'POST' && q.url === `/api/admin/bot/eventos/${EVENTO}/flujos-sugeridos`);
    expect(req.request.params.get('ia')).toBe('true');
    req.flush({ creadas: [PRECIO, PAGAR], omitidos: ['«🙌 Quiero ir»: ya hay una respuesta con ese título en el evento.'], origen: 'PLANTILLA' });
    await listo();

    expect(texto()).toContain('1 flujos (2 respuestas) creados como borrador');
    expect(texto()).toContain('plantillas (la IA no estaba disponible)');
    expect(texto()).toContain('«🙌 Quiero ir»: ya hay una respuesta');
    expect(cambios).toBe(1);
    http.verify();
  });

  it('activar todos: dice cuáles quedaron activas y qué falta completar en las demás', async () => {
    await montar([PRECIO, PAGAR]);
    boton('Activar todos los borradores').click();
    http.expectOne({ method: 'POST', url: `/api/admin/bot/eventos/${EVENTO}/borradores/activar` }).flush({
      activadas: [{ ...PAGAR, activo: true, borrador: false }],
      pendientes: [{ id: PRECIO.id, titulo: PRECIO.titulo, motivo: 'Falta completar: [COMPLETAR precio]' }],
    });
    await listo();

    expect(texto()).toContain('1 activadas: el bot ya las usa. Faltan datos en 1:');
    expect(texto()).toContain('«💰 Precio y pago»: Falta completar: [COMPLETAR precio]');
    expect(cambios).toBe(1);
    http.verify();
  });

  it('el interruptor de IA muestra el estado del evento y lo cambia en el servidor', async () => {
    await montar([PRECIO], false);
    const interruptor = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>('.ia input')!;
    expect(interruptor.checked).toBe(false);
    expect(texto()).toContain('Apagado.');

    interruptor.checked = true;
    interruptor.dispatchEvent(new Event('change'));
    const req = http.expectOne({ method: 'PUT', url: `/api/admin/bot/eventos/${EVENTO}/respuesta-ia` });
    expect(req.request.body).toEqual({ activo: true });
    req.flush({ activo: true });
    await listo();

    expect(texto()).toContain('Respuesta con IA encendida');
    http.verify();
  });
});

describe('FlujosEvento · ruta de una campaña', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<FlujosEvento>;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  const texto = () => (f.nativeElement as HTMLElement).textContent ?? '';
  const listo = async () => {
    await new Promise((res) => setTimeout(res, 0));
    await f.whenStable();
    f.detectChanges();
  };

  async function montar(rutaActiva: boolean): Promise<number[]> {
    const cambios: number[] = [];
    f = TestBed.createComponent(FlujosEvento);
    f.componentInstance.cambio.subscribe(() => cambios.push(1));
    f.componentRef.setInput('eventoId', EVENTO);
    f.componentRef.setInput('campanaId', 'c1');
    f.componentRef.setInput('respuestas', []);
    f.detectChanges();
    await listo();
    // En modo campaña no se pregunta por la IA del evento, sino por la ruta.
    http.expectNone(`/api/admin/bot/eventos/${EVENTO}/respuesta-ia`);
    http.expectOne('/api/admin/campanas/c1').flush({ id: 'c1', rutaActiva });
    await listo();
    return cambios;
  }

  it('ofrece copiar la ruta del evento y no los flujos sugeridos', async () => {
    const cambios = await montar(false);
    expect(texto()).toContain('Ruta de la campaña');
    expect(texto()).not.toContain('Crear flujos sugeridos');
    expect(texto()).toContain('todavía no tiene ruta propia');
    [...(f.nativeElement as HTMLElement).querySelectorAll('button')].find((b) => b.textContent?.includes('Copiar la ruta del evento'))!.click();
    http.expectOne({ method: 'POST', url: '/api/admin/campanas/c1/ruta/copiar-del-evento' }).flush(null, { status: 201, statusText: 'Created' });
    await listo();
    expect(cambios.length).toBe(1);
    expect(texto()).toContain('como borrador');
    http.verify();
  });

  it('el interruptor «Ruta activa» explica el 409 si no hay entrada', async () => {
    await montar(false);
    const interruptor = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>('input[role=switch]')!;
    expect(interruptor.checked).toBe(false);
    interruptor.checked = true;
    interruptor.dispatchEvent(new Event('change'));
    const req = http.expectOne({ method: 'PUT', url: '/api/admin/campanas/c1/ruta' });
    expect(req.request.body).toEqual({ activa: true });
    req.flush(null, { status: 409, statusText: 'Conflict' });
    await listo();
    expect(interruptor.checked).toBe(false);
    expect(texto()).toContain('al menos una respuesta activa marcada como «entrada»');
    http.verify();
  });
});
