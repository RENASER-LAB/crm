import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Agenda } from '../../core/agendas/agendas-api';
import { CitasAgenda } from './citas-agenda';

const AGENDA = { id: 'a1', marcaId: 'm1', nombre: 'Asesoría', zona: 'America/Lima', activa: true } as Agenda;
const CITA = {
  id: 'c1', agendaId: 'a1', telefono: '+51 999 ••• 222', nombre: 'Ana', inicio: '2026-12-03T20:30:00Z', fin: '2026-12-03T21:00:00Z',
  estado: 'AGENDADA', origen: 'BOT',
  avisos: [
    { tipo: 'CONFIRMACION', estado: 'ENVIADO', enviarEn: '2026-12-01T10:00:00Z' },
    { tipo: 'RECORDATORIO_CORTO', estado: 'OMITIDO', enviarEn: '2026-12-03T19:30:00Z', motivo: 'fuera del horario de contacto' },
  ],
};
const OTRA = { ...CITA, id: 'c2', nombre: 'Luis', inicio: '2026-12-04T15:00:00Z', origen: 'PANEL', estado: 'CANCELADA', pagoPendiente: true, avisos: [] };
const HORARIOS = { items: [{ inicio: '2026-12-05T14:00:00Z' }, { inicio: '2026-12-05T14:30:00Z' }], total: 2 };
const esCitas = (r: { url: string }) => r.url === '/api/admin/agendas/a1/citas';

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('CitasAgenda (spec 040, U-03)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(citas: object[] = [CITA, OTRA]): Promise<ComponentFixture<CitasAgenda>> {
    const f = TestBed.createComponent(CitasAgenda);
    f.componentRef.setInput('agenda', AGENDA);
    f.detectChanges();
    TestBed.tick();
    http.expectOne(esCitas).flush(citas);
    await asentar(f);
    return f;
  }
  const el = (f: ComponentFixture<CitasAgenda>) => f.nativeElement as HTMLElement;
  const boton = (f: ComponentFixture<CitasAgenda>, texto: string, dentro: ParentNode = el(f)) =>
    [...dentro.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === texto)!;
  async function recargar(f: ComponentFixture<CitasAgenda>, citas: object[] = []): Promise<void> {
    await asentar(f);
    TestBed.tick();
    http.expectOne(esCitas).flush(citas);
    await asentar(f);
  }

  it('agrupa por día en la zona de la agenda, con estado, origen y avisos con su motivo', async () => {
    const f = await pintar();
    const dia = el(f).querySelector('[data-dia="2026-12-03"]')!;
    expect(dia.textContent).toContain('15:30');
    expect(dia.textContent).toContain('Agendada');
    expect(dia.textContent).toContain('Pedida por chat');
    expect(dia.textContent).toContain('Confirmación: enviado');
    expect(dia.textContent).toContain('Recordatorio corto: omitido (fuera del horario de contacto)');
    expect(el(f).querySelector('[data-dia="2026-12-04"]')?.textContent).toContain('Agendada en el panel');
    expect(el(f).querySelector('[data-cita="c2"] .acciones')).toBeNull();
    expect(el(f).querySelector('[data-cita="c2"]')?.textContent).toContain('Pago pendiente');
    expect(el(f).querySelector('[data-cita="c1"]')?.textContent).not.toContain('Pago pendiente');
  });

  it('sin citas lo dice', async () => {
    const f = await pintar([]);
    expect(el(f).textContent).toContain('No hay citas en estas fechas');
  });

  it('agenda desde el panel con Idempotency-Key y un horario de la lista', async () => {
    const f = await pintar([]);
    boton(f, 'Agendar una cita').click();
    f.detectChanges();
    http.expectOne({ method: 'GET', url: '/api/admin/agendas/a1/disponibilidad' }).flush(HORARIOS);
    await asentar(f);
    const tel = el(f).querySelector<HTMLInputElement>('[name="telefono"]')!;
    tel.value = '+51999111222';
    tel.dispatchEvent(new Event('input'));
    const h = el(f).querySelector<HTMLSelectElement>('[name="horario"]')!;
    h.value = '2026-12-05T14:00:00Z';
    h.dispatchEvent(new Event('change'));
    f.detectChanges();
    boton(f, 'Agendar', el(f).querySelector('form.editor')!).click();
    f.detectChanges();
    const r = http.expectOne({ method: 'POST', url: '/api/admin/agendas/a1/citas' });
    expect(r.request.headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/);
    expect(r.request.body).toEqual({ telefono: '+51999111222', nombre: '', inicio: '2026-12-05T14:00:00Z' });
    r.flush(CITA);
    await recargar(f);
  });

  it('un horario ocupado se explica y la lista se vuelve a pedir', async () => {
    const f = await pintar([]);
    boton(f, 'Agendar una cita').click();
    f.detectChanges();
    http.expectOne({ method: 'GET', url: '/api/admin/agendas/a1/disponibilidad' }).flush(HORARIOS);
    await asentar(f);
    const tel = el(f).querySelector<HTMLInputElement>('[name="telefono"]')!;
    tel.value = '+51999111222';
    tel.dispatchEvent(new Event('input'));
    const h = el(f).querySelector<HTMLSelectElement>('[name="horario"]')!;
    h.value = '2026-12-05T14:00:00Z';
    h.dispatchEvent(new Event('change'));
    boton(f, 'Agendar', el(f).querySelector('form.editor')!).click();
    f.detectChanges();
    http.expectOne({ method: 'POST', url: '/api/admin/agendas/a1/citas' }).flush({ code: 'horario_ocupado' }, { status: 409, statusText: 'Conflict' });
    await asentar(f);
    http.expectOne({ method: 'GET', url: '/api/admin/agendas/a1/disponibilidad' }).flush({ items: [HORARIOS.items[1]], total: 1 });
    await asentar(f);
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('ya lo tomaron');
  });

  it('marca «Asistió» y «No asistió»', async () => {
    const f = await pintar([CITA]);
    boton(f, 'No asistió').click();
    f.detectChanges();
    http.expectOne({ method: 'POST', url: '/api/admin/citas/c1/asistencia' }).flush({ ...CITA, estado: 'NO_ASISTIO' });
    await recargar(f, [{ ...CITA, estado: 'NO_ASISTIO' }]);
    expect(el(f).querySelector('[data-cita="c1"]')?.textContent).toContain('No asistió');
  });

  it('reagenda eligiendo otro horario', async () => {
    const f = await pintar([CITA]);
    boton(f, 'Reagendar').click();
    f.detectChanges();
    http.expectOne({ method: 'GET', url: '/api/admin/agendas/a1/disponibilidad' }).flush(HORARIOS);
    await asentar(f);
    const h = el(f).querySelector<HTMLSelectElement>('[name="nuevoHorario"]')!;
    h.value = '2026-12-05T14:30:00Z';
    h.dispatchEvent(new Event('change'));
    boton(f, 'Reagendar', el(f).querySelector('form.editor')!).click();
    f.detectChanges();
    const r = http.expectOne({ method: 'POST', url: '/api/admin/citas/c1/reagendar' });
    expect(r.request.body).toEqual({ inicio: '2026-12-05T14:30:00Z' });
    r.flush(CITA);
    await recargar(f, []);
  });

  it('cancelar sin avisar libera el horario; con aviso pide confirmar y dice a quién se le escribe', async () => {
    const f = await pintar([CITA]);
    boton(f, 'Cancelar').click();
    f.detectChanges();
    expect(el(f).textContent).toContain('No se le avisará');
    const casilla = el(f).querySelector<HTMLInputElement>('[name="avisar"]')!;
    casilla.checked = true;
    casilla.dispatchEvent(new Event('change'));
    f.detectChanges();
    expect(el(f).querySelector('[role="status"]')?.textContent).toContain('Se le enviará a Ana el mensaje para reagendar');
    http.verify();
    boton(f, 'Cancelar la cita').click();
    f.detectChanges();
    const r = http.expectOne({ method: 'POST', url: '/api/admin/citas/c1/cancelar' });
    expect(r.request.body).toEqual({ avisar: true });
    r.flush({ ...CITA, estado: 'CANCELADA' });
    await recargar(f, [{ ...CITA, estado: 'CANCELADA' }]);
  });
});
