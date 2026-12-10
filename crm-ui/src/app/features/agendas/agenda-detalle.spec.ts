import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { AgendaDetalle } from './agenda-detalle';

const AGENDA = {
  id: 'a1', marcaId: 'm1', nombre: 'Asesoría', responsable: 'Kelin', duracionMin: 30, enlaceVideollamada: null, cuentaId: 'c1',
  zona: 'America/Lima', anticipacionHoras: 0, diasAdelante: 14, avisoLargoMin: 1440, avisoCortoMin: 60, textoPreparacion: null,
  preparacionMinAntes: null, frases: ['agendar'], plantillas: { CONFIRMACION: 'cita_confirmacion' }, textos: {}, activa: false,
  tramos: [{ diaSemana: 1, desde: '09:00:00', hasta: '12:00:00' }], bloqueos: [],
};
const PLANTILLAS = [
  { tipo: 'CONFIRMACION', nombre: 'cita_confirmacion', estado: 'APROBADA' },
  { tipo: 'RECORDATORIO_LARGO', nombre: null, estado: 'NO_EXISTE', textoSugerido: 'Hola {{1}}, tu cita es {{2}}.' },
];
const NUMEROS = [{ cuentaId: 'c1', nombre: 'Ventas', numeroVisible: '+51 999 111 222' }];

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('AgendaDetalle (spec 040, C7)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(agenda: object = AGENDA, plantillas: object[] = PLANTILLAS): Promise<ComponentFixture<AgendaDetalle>> {
    const f = TestBed.createComponent(AgendaDetalle);
    f.componentRef.setInput('id', 'a1');
    f.detectChanges();
    TestBed.tick();
    http.expectOne('/api/admin/agendas/a1').flush(agenda);
    http.expectOne('/api/admin/agendas/a1/plantillas').flush(plantillas);
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
    TestBed.tick();
    http.expectOne('/api/admin/eventos/numeros-propuestos?marcaId=m1').flush(NUMEROS);
    http.expectOne((r) => r.url === '/api/admin/agendas/a1/citas').flush([]);
    http.expectOne('/api/admin/agendas/a1/google').flush({ configurado: true, conectado: false });
    await asentar(f);
    return f;
  }
  const el = (f: ComponentFixture<AgendaDetalle>) => f.nativeElement as HTMLElement;
  function escribir(f: ComponentFixture<AgendaDetalle>, nombre: string, valor: string): void {
    const c = el(f).querySelector<HTMLInputElement>(`[name="${nombre}"]`)!;
    c.value = valor;
    c.dispatchEvent(new Event('input'));
    f.detectChanges();
  }

  it('deshabilita «Activar» y dice qué plantilla falta, con su texto sugerido', async () => {
    const f = await pintar();
    expect(el(f).querySelector<HTMLButtonElement>('#activar-agenda')!.disabled).toBe(true);
    expect(el(f).querySelector('#motivo-activar')?.textContent).toContain('recordatorio largo');
    const falta = el(f).querySelector('[data-plantilla="RECORDATORIO_LARGO"]')!;
    expect(falta.textContent).toContain('No existe en el número');
    expect(falta.textContent).toContain('Hola {{1}}, tu cita es {{2}}.');
    expect(el(f).querySelector('[data-plantilla="CONFIRMACION"]')?.textContent).toContain('Aprobada');
  });

  it('con las cinco aprobadas permite activar', async () => {
    const todas = ['CONFIRMACION', 'RECORDATORIO_LARGO', 'RECORDATORIO_CORTO', 'PREPARACION', 'REAGENDAR'].map((tipo) => ({ tipo, nombre: tipo, estado: 'APROBADA' }));
    const f = await pintar(AGENDA, todas);
    const boton = el(f).querySelector<HTMLButtonElement>('#activar-agenda')!;
    expect(boton.disabled).toBe(false);
    boton.click();
    f.detectChanges();
    http.expectOne({ method: 'POST', url: '/api/admin/agendas/a1/activar' }).flush({ ...AGENDA, activa: true });
    await asentar(f);
    TestBed.tick();
    http.expectOne('/api/admin/agendas/a1').flush({ ...AGENDA, activa: true });
    await asentar(f);
    expect(el(f).textContent).toContain('Activa');
  });

  it('un 409 agenda_incompleta se explica en llano', async () => {
    const todas = ['CONFIRMACION', 'RECORDATORIO_LARGO', 'RECORDATORIO_CORTO', 'PREPARACION', 'REAGENDAR'].map((tipo) => ({ tipo, nombre: tipo, estado: 'APROBADA' }));
    const f = await pintar(AGENDA, todas);
    el(f).querySelector<HTMLButtonElement>('#activar-agenda')!.click();
    f.detectChanges();
    http.expectOne({ method: 'POST', url: '/api/admin/agendas/a1/activar' }).flush({ code: 'agenda_incompleta' }, { status: 409, statusText: 'Conflict' });
    await asentar(f);
    TestBed.tick();
    http.expectOne('/api/admin/agendas/a1/plantillas').flush(todas);
    await asentar(f);
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('plantilla aprobada');
  });

  it('guarda los datos y los nombres de plantilla en una sola agenda', async () => {
    const f = await pintar();
    escribir(f, 'responsable', 'Marco');
    escribir(f, 'frases', 'agendar, reservar');
    escribir(f, 'plantilla-REAGENDAR', 'cita_reagendar');
    el(f).querySelector<HTMLButtonElement>('section[aria-labelledby="t-datos"] button[type="submit"]')!.click();
    f.detectChanges();
    const r = http.expectOne({ method: 'PUT', url: '/api/admin/agendas/a1' });
    expect(r.request.body).toMatchObject({
      responsable: 'Marco', frases: ['agendar', 'reservar'], zona: 'America/Lima',
      plantillas: { CONFIRMACION: 'cita_confirmacion', REAGENDAR: 'cita_reagendar' },
    });
    expect(r.request.body.tramos).toBeUndefined();
    r.flush(AGENDA);
    await asentar(f);
    TestBed.tick();
    http.expectOne('/api/admin/agendas/a1/plantillas').flush(PLANTILLAS);
    http.expectOne('/api/admin/agendas/a1').flush(AGENDA);
    await asentar(f);
  });

  it('muestra los tramos y envía los cambios; un fin antes del inicio se rechaza sin llamar', async () => {
    const f = await pintar();
    expect(el(f).querySelector<HTMLInputElement>('[data-tramo="0"] [name="desde"]')!.value).toBe('09:00');
    const hasta = el(f).querySelector<HTMLInputElement>('[data-tramo="0"] [name="hasta"]')!;
    hasta.value = '08:00';
    hasta.dispatchEvent(new Event('input'));
    el(f).querySelector<HTMLButtonElement>('section[aria-labelledby="t-horarios"] button[type="submit"]')!.click();
    f.detectChanges();
    expect(el(f).querySelector('section[aria-labelledby="t-horarios"] [role="alert"]')?.textContent).toContain('después de la de inicio');
    hasta.value = '13:00';
    hasta.dispatchEvent(new Event('input'));
    el(f).querySelector<HTMLButtonElement>('section[aria-labelledby="t-horarios"] button[type="submit"]')!.click();
    f.detectChanges();
    const r = http.expectOne({ method: 'PUT', url: '/api/admin/agendas/a1/horarios' });
    expect(r.request.body).toEqual({ tramos: [{ diaSemana: 1, desde: '09:00', hasta: '13:00' }] });
    r.flush(AGENDA);
    await asentar(f);
    TestBed.tick();
    http.expectOne('/api/admin/agendas/a1').flush(AGENDA);
    await asentar(f);
  });

  it('agrega un bloqueo y avisa si la zona de la agenda no es la del navegador', async () => {
    const f = await pintar({ ...AGENDA, zona: 'Pacific/Auckland' });
    expect(el(f).querySelector('[role="note"]')?.textContent).toContain('Pacific/Auckland');
    escribir(f, 'bDesde', '2026-12-24T09:00');
    escribir(f, 'bHasta', '2026-12-26T18:00');
    escribir(f, 'bMotivo', 'Feriado');
    el(f).querySelector<HTMLButtonElement>('form.nuevo button')!.click();
    f.detectChanges();
    const r = http.expectOne({ method: 'POST', url: '/api/admin/agendas/a1/bloqueos' });
    expect(r.request.body.motivo).toBe('Feriado');
    expect(r.request.body.desde).toMatch(/^2026-12-24T/);
    r.flush({ id: 'b1', desde: r.request.body.desde, hasta: r.request.body.hasta, motivo: 'Feriado' });
    await asentar(f);
    TestBed.tick();
    http.expectOne('/api/admin/agendas/a1').flush({ ...AGENDA, zona: 'Pacific/Auckland' });
    await asentar(f);
  });

  it('el cobro de la cita parte en «Sin cobro»; con cobro pide el precio y lo envía', async () => {
    const f = await pintar();
    expect(el(f).querySelector<HTMLSelectElement>('[name="cobro"]')!.value).toBe('SIN_COBRO');
    expect(el(f).querySelector('[name="precio"]')).toBeNull();
    expect(el(f).querySelector('[data-nota-cobro]')).toBeNull();
    const c = el(f).querySelector<HTMLSelectElement>('[name="cobro"]')!;
    c.value = 'RESERVAR_Y_PAGAR';
    c.dispatchEvent(new Event('change'));
    f.detectChanges();
    expect(el(f).querySelector('[data-nota-cobro]')?.textContent).toContain('el pago lo coordina una persona del equipo');
    el(f).querySelector<HTMLButtonElement>('section[aria-labelledby="t-datos"] button[type="submit"]')!.click();
    f.detectChanges();
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('cuánto cuesta');
    escribir(f, 'precio', '50');
    el(f).querySelector<HTMLButtonElement>('section[aria-labelledby="t-datos"] button[type="submit"]')!.click();
    f.detectChanges();
    const r = http.expectOne({ method: 'PUT', url: '/api/admin/agendas/a1' });
    expect(r.request.body).toMatchObject({ cobro: 'RESERVAR_Y_PAGAR', precio: 50 });
    r.flush(AGENDA);
    await asentar(f);
    TestBed.tick();
    http.expectOne('/api/admin/agendas/a1/plantillas').flush(PLANTILLAS);
    http.expectOne('/api/admin/agendas/a1').flush(AGENDA);
    await asentar(f);
  });
});
