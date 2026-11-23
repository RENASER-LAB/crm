import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Invitaciones } from '../../core/eventos/invitaciones-api';
import { INTERVALO_CONSULTA_MS, InvitarEvento, tramosWhatsApp } from './invitar-evento';

const URL = '/api/admin/eventos/e1/invitaciones';
const SIN_ENVIOS = { enviadas: 0, yaConversaban: 0, fuera: 0, dijeronSi: 0, pendientes: 0 };

function datos(extra: Partial<Invitaciones> = {}): Invitaciones {
  return {
    puedeInvitar: true, razon: null, numero: '+51 928 000 111', publico: 12,
    previa: 'Hola 👋\n*Dirige tu Vida* es el sábado.', resumen: SIN_ENVIOS, ...extra,
  };
}

describe('tramosWhatsApp', () => {
  it('marca la negrita entre asteriscos y deja el resto como texto', () => {
    expect(tramosWhatsApp('a *b* c')).toEqual([
      { texto: 'a ', negrita: false }, { texto: 'b', negrita: true }, { texto: ' c', negrita: false },
    ]);
  });
  it('no cruza saltos de línea ni interpreta HTML', () => {
    expect(tramosWhatsApp('*a\nb* <b>x</b>')).toEqual([{ texto: '*a\nb* <b>x</b>', negrita: false }]);
  });
});

describe('InvitarEvento', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<InvitarEvento>;
  let raiz: HTMLElement;

  const q = (id: string) => raiz.querySelector<HTMLElement>('#' + id);
  const boton = (id: string) => q(id) as HTMLButtonElement;
  async function repintar() {
    await f.whenStable();
    f.detectChanges();
  }
  /** Monta la vista y responde la primera consulta. */
  async function abrir(respuesta: Invitaciones) {
    f = TestBed.createComponent(InvitarEvento);
    f.detectChanges();
    raiz = f.nativeElement as HTMLElement;
    http.expectOne(URL).flush(respuesta);
    await repintar();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: new Map([['id', 'e1']]) } } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => {
    vi.useRealTimers();
    f?.destroy();
    http.verify();
  });

  it('mientras carga muestra «Cargando…»', () => {
    f = TestBed.createComponent(InvitarEvento);
    f.detectChanges();
    raiz = f.nativeElement as HTMLElement;
    expect(q('invitar-cargando')).not.toBeNull();
    http.expectOne(URL).flush(datos());
  });

  it('si falla muestra el error y Reintentar vuelve a pedir', async () => {
    f = TestBed.createComponent(InvitarEvento);
    f.detectChanges();
    raiz = f.nativeElement as HTMLElement;
    http.expectOne(URL).flush({}, { status: 500, statusText: 'Error' });
    await repintar();
    expect(q('invitar-error')).not.toBeNull();
    boton('invitar-reintentar').click();
    http.expectOne(URL).flush(datos());
    await repintar();
    expect(q('invitar-error')).toBeNull();
    expect(q('invitar-publico')).not.toBeNull();
  });

  it('listo: cifra del público, número, burbuja con negritas y botones de la plantilla', async () => {
    await abrir(datos());
    expect(q('invitar-publico')!.textContent).toBe('12');
    expect(raiz.textContent).toContain('personas pueden recibirla');
    expect(raiz.textContent).toContain('por el +51 928 000 111');
    expect(q('invitar-previa')!.querySelector('strong')!.textContent).toBe('Dirige tu Vida');
    expect(q('invitar-previa')!.textContent).toContain('\n');
    expect(raiz.querySelector('.botones-wa')!.textContent).toContain('Sí, inscribirme');
    expect(raiz.querySelector('.botones-wa')!.textContent).toContain('Ahora no');
    expect(boton('invitar-enviar').disabled).toBe(false);
  });

  it('sin campaña: botón deshabilitado y la razón en una línea', async () => {
    await abrir(datos({ puedeInvitar: false, razon: 'El evento no tiene una campaña activa.', publico: 0 }));
    expect(boton('invitar-enviar').disabled).toBe(true);
    expect(q('invitar-razon')!.textContent).toBe('El evento no tiene una campaña activa.');
  });

  it('público 0: estado vacío', async () => {
    await abrir(datos({ publico: 0 }));
    expect(q('invitar-vacio')).not.toBeNull();
    expect(q('invitar-enviar')).toBeNull();
  });

  it('con envíos previos y gente nueva ofrece invitar solo a las nuevas', async () => {
    await abrir(datos({ publico: 3, resumen: { ...SIN_ENVIOS, enviadas: 5 } }));
    expect(q('invitar-resultado')).not.toBeNull();
    expect(boton('invitar-nuevas').textContent!.trim()).toBe('Invitar a las 3 nuevas');
    boton('invitar-nuevas').click();
    await repintar();
    expect(raiz.querySelector('[role="dialog"]')!.textContent).toContain('3 personas');
  });

  it('confirmar abre el diálogo; Cancelar no envía nada', async () => {
    await abrir(datos());
    boton('invitar-enviar').click();
    await repintar();
    expect(raiz.querySelector('[role="dialog"]')).not.toBeNull();
    expect(raiz.querySelector('[role="dialog"]')!.textContent).toContain('12 personas');
    [...raiz.querySelectorAll<HTMLButtonElement>('[role="dialog"] button')].find((b) => b.textContent!.trim() === 'Cancelar')!.click();
    await repintar();
    expect(raiz.querySelector('[role="dialog"]')).toBeNull();
    http.expectNone(URL);
  });

  it('Enviar manda el POST y la tarjeta pasa a las cuatro cifras con «Enviando… N pendientes»', async () => {
    await abrir(datos());
    boton('invitar-enviar').click();
    await repintar();
    boton('invitar-confirmar').click();
    const r = http.expectOne(URL);
    expect(r.request.method).toBe('POST');
    r.flush({ enviadas: 3, yaConversaban: 1, fuera: 1, dijeronSi: 0, pendientes: 7 }, { status: 202, statusText: 'Accepted' });
    await repintar();
    expect(raiz.querySelector('[role="dialog"]')).toBeNull();
    const cifras = [...raiz.querySelectorAll('#invitar-resultado div')].map((d) => d.textContent!.replace(/\s+/g, ' ').trim());
    expect(cifras).toEqual(['Enviadas3', 'Ya conversaban1', 'Fuera1', 'Dijeron sí0']);
    expect(q('invitar-pendientes')!.textContent).toContain('Enviando… 7 pendientes');
    expect(q('invitar-enviar')).toBeNull();
  });

  it('si el POST falla enseña el error y deja reintentar', async () => {
    await abrir(datos());
    boton('invitar-enviar').click();
    await repintar();
    boton('invitar-confirmar').click();
    http.expectOne(URL).flush({}, { status: 500, statusText: 'Error' });
    await repintar();
    expect(raiz.querySelector('[role="dialog"]')).toBeNull();
    expect(raiz.querySelector('.error')).not.toBeNull();
    expect(boton('invitar-enviar').disabled).toBe(false);
  });

  it('con envíos previos muestra el resultado y consulta cada 5 s hasta que no quedan pendientes', async () => {
    vi.useFakeTimers();
    f = TestBed.createComponent(InvitarEvento);
    f.detectChanges();
    raiz = f.nativeElement as HTMLElement;
    http.expectOne(URL).flush(datos({ resumen: { ...SIN_ENVIOS, enviadas: 2, pendientes: 2 } }));
    await vi.advanceTimersByTimeAsync(0);
    f.detectChanges();
    expect(q('invitar-resultado')).not.toBeNull();

    await vi.advanceTimersByTimeAsync(INTERVALO_CONSULTA_MS - 1);
    http.expectNone(URL);
    await vi.advanceTimersByTimeAsync(1);
    http.expectOne(URL).flush(datos({ resumen: { ...SIN_ENVIOS, enviadas: 3, pendientes: 1 } }));
    await vi.advanceTimersByTimeAsync(0);

    await vi.advanceTimersByTimeAsync(INTERVALO_CONSULTA_MS);
    http.expectOne(URL).flush(datos({ resumen: { ...SIN_ENVIOS, enviadas: 4, dijeronSi: 1, pendientes: 0 } }));
    await vi.advanceTimersByTimeAsync(0);
    f.detectChanges();
    expect(q('invitar-pendientes')).toBeNull();

    await vi.advanceTimersByTimeAsync(INTERVALO_CONSULTA_MS * 3);
    http.expectNone(URL);
  });

  it('al salir de la vista deja de consultar', async () => {
    vi.useFakeTimers();
    f = TestBed.createComponent(InvitarEvento);
    f.detectChanges();
    http.expectOne(URL).flush(datos({ resumen: { ...SIN_ENVIOS, enviadas: 1, pendientes: 5 } }));
    await vi.advanceTimersByTimeAsync(0);
    f.destroy();
    await vi.advanceTimersByTimeAsync(INTERVALO_CONSULTA_MS * 3);
    http.expectNone(URL);
  });
});
