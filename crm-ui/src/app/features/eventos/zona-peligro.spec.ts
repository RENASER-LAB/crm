import { Component, signal } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { EventoDetalle } from '../../core/eventos/gestion-eventos';
import { ZonaPeligro } from './zona-peligro';

const BASE = '/api/admin/eventos/e1';

function evento(archivado = false): EventoDetalle {
  return { id: 'e1', slug: 'dirige-18', nombre: 'Dirige tu Vida', archivado } as EventoDetalle;
}

@Component({
  imports: [ZonaPeligro],
  template: `<app-zona-peligro [evento]="evento()" (cambio)="cambios.push($event)" (eliminado)="eliminados = eliminados + 1" />`,
})
class Anfitrion {
  readonly evento = signal<EventoDetalle>(evento());
  readonly cambios: EventoDetalle[] = [];
  eliminados = 0;
}

describe('ZonaPeligro', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<Anfitrion>;
  let raiz: HTMLElement;

  const boton = (id: string) => raiz.querySelector<HTMLButtonElement>('#' + id)!;
  const dialogo = () => raiz.querySelector<HTMLElement>('[role="dialog"]');
  async function repintar() {
    await f.whenStable();
    f.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    raiz = f.nativeElement as HTMLElement;
  });

  it('archivar pide una confirmación simple y manda el POST', async () => {
    boton('archivar-evento').click();
    await repintar();
    expect(dialogo()).not.toBeNull();
    expect(dialogo()!.getAttribute('aria-modal')).toBe('true');
    expect(dialogo()!.textContent).toContain('¿Archivar este evento?');

    boton('confirmar-archivar').click();
    const req = http.expectOne(`${BASE}/archivar`);
    expect(req.request.method).toBe('POST');
    req.flush(evento(true));
    await repintar();

    expect(dialogo()).toBeNull();
    expect(f.componentInstance.cambios).toHaveLength(1);
    expect(f.componentInstance.cambios[0].archivado).toBe(true);
  });

  it('Escape cierra el diálogo sin archivar y el foco entra al diálogo', async () => {
    boton('archivar-evento').click();
    await repintar();
    await Promise.resolve();
    expect(dialogo()!.contains(document.activeElement) || document.activeElement === dialogo()).toBe(true);

    dialogo()!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await repintar();

    expect(dialogo()).toBeNull();
    http.expectNone(`${BASE}/archivar`);
  });

  it('eliminar exige escribir el nombre del evento', async () => {
    boton('eliminar-evento').click();
    await repintar();
    expect(boton('confirmar-eliminar').disabled).toBe(true);

    const campo = raiz.querySelector<HTMLInputElement>('#nombre-confirmacion')!;
    campo.value = 'Otro nombre';
    campo.dispatchEvent(new Event('input'));
    await repintar();
    expect(boton('confirmar-eliminar').disabled).toBe(true);

    campo.value = 'Dirige tu Vida';
    campo.dispatchEvent(new Event('input'));
    await repintar();
    expect(boton('confirmar-eliminar').disabled).toBe(false);

    boton('confirmar-eliminar').click();
    const req = http.expectOne(BASE);
    expect(req.request.method).toBe('DELETE');
    req.flush(null, { status: 204, statusText: 'No Content' });
    await repintar();

    expect(f.componentInstance.eliminados).toBe(1);
    expect(dialogo()).toBeNull();
  });

  it('si el CRM responde 409 muestra el motivo y ofrece archivar en su lugar', async () => {
    boton('eliminar-evento').click();
    await repintar();
    const campo = raiz.querySelector<HTMLInputElement>('#nombre-confirmacion')!;
    campo.value = 'Dirige tu Vida';
    campo.dispatchEvent(new Event('input'));
    await repintar();
    boton('confirmar-eliminar').click();

    http.expectOne(BASE).flush(
      {
        code: 'evento_con_datos',
        message: 'Tiene 3 inscritos y 2 pagos: archívalo en vez de eliminarlo',
        detalle: { inscritos: 3, pagos: 2 },
      },
      { status: 409, statusText: 'Conflict' },
    );
    await repintar();

    expect(raiz.querySelector('#motivo-eliminar')!.textContent).toContain('Tiene 3 inscritos y 2 pagos');
    expect(f.componentInstance.eliminados).toBe(0);

    boton('archivar-en-su-lugar').click();
    http.expectOne(`${BASE}/archivar`).flush(evento(true));
    await repintar();
    expect(f.componentInstance.cambios[0].archivado).toBe(true);
    expect(dialogo()).toBeNull();
  });

  it('un evento archivado ofrece restaurar, no archivar', async () => {
    f.componentInstance.evento.set(evento(true));
    await repintar();
    expect(raiz.querySelector('#archivar-evento')).toBeNull();

    boton('restaurar-evento').click();
    const req = http.expectOne(`${BASE}/restaurar`);
    expect(req.request.method).toBe('POST');
    req.flush(evento(false));
    await repintar();
    expect(f.componentInstance.cambios[0].archivado).toBe(false);
  });
});
