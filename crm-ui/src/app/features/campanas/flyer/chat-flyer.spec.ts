import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { MensajeFlyer, VersionFlyer } from '../../../core/api/models';
import { SettingsStore } from '../../../core/settings/settings-store';
import { ChatFlyer } from './chat-flyer';

const BASE = '/api/admin/campanas/c1/flyer';
const V3: VersionFlyer = {
  id: 'v3',
  numero: 3,
  angulo: 'RECUPERA',
  diseno: 'DORADO',
  contenido: {
    antetitulo: 'Sesión privada',
    titular: 'Vuelve a decidir',
    titularAcento: 'con calma',
    bajada: 'Una tarde para ti.',
    puntos: ['Un plan'],
    accion: 'Reserva',
  },
  hallazgos: [],
  bloqueada: false,
};
const CONVERSACION: MensajeFlyer[] = [
  {
    id: 'm1',
    autor: 'PERSONA',
    texto: 'Haz el titular más corto',
    actor: 'Andy',
    versionBaseId: 'v1',
    versionBaseNumero: 1,
    creadoEn: '2026-10-07T20:00:00Z',
  },
  {
    id: 'm2',
    autor: 'AGENTE',
    tipo: 'CAMBIO',
    texto: 'Acorté el titular.',
    versionBaseId: 'v1',
    versionBaseNumero: 1,
    versionCreadaId: 'v2',
    versionCreadaNumero: 2,
    creadoEn: '2026-10-07T20:00:05Z',
  },
];

@Component({
  imports: [ChatFlyer],
  template: `<app-chat-flyer
    campanaId="c1"
    [version]="version()"
    [archivada]="archivada()"
    [antesDePedir]="antes()"
    (cambio)="cambios.push($event)"
    (abrir)="abiertas.push($event)"
    (corregirAMano)="aMano.set(aMano() + 1)"
  />`,
})
class Anfitrion {
  readonly version = signal<VersionFlyer>(V3);
  readonly archivada = signal(false);
  readonly antes = signal<(() => Promise<unknown> | null) | null>(null);
  readonly cambios: { version: VersionFlyer; enUso: boolean }[] = [];
  readonly abiertas: string[] = [];
  readonly aMano = signal(0);
}

/** El chat con el agente bajo la versión abierta (specs/003, historia 7, T066). */
describe('ChatFlyer', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<Anfitrion>;
  const el = () => f.nativeElement as HTMLElement;
  const texto = () => (el().textContent ?? '').replace(/\s+/g, ' ');
  const boton = (etiqueta: string) =>
    [...el().querySelectorAll('button')].find((b) => b.textContent?.trim() === etiqueta);
  const campo = () => el().querySelector<HTMLTextAreaElement>('textarea[name="mensaje"]')!;
  const asentar = async () => {
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  };
  const escribir = (valor: string) => {
    campo().value = valor;
    campo().dispatchEvent(new Event('input'));
    f.detectChanges();
  };

  async function crear(conversacion: MensajeFlyer[] = CONVERSACION) {
    f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    http.expectOne(`${BASE}/chat`).flush(conversacion);
    await asentar();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(SettingsStore).staffUsuario.set('');
  });

  afterEach(() => http.verify());

  it('pregunta qué cambiar de la versión abierta, con su ayuda, antes de la conversación', async () => {
    await crear();
    const pregunta = el().querySelector('.pedido .campo > span')!;
    expect(pregunta.textContent?.trim()).toBe('¿Qué quieres cambiar de la v3?');
    expect(texto()).toContain('Solo el texto. Cada cambio crea una versión nueva.');
    expect(campo().getAttribute('aria-describedby')).toBe('chat-ayuda chat-contador');
    expect(texto()).not.toContain('Sobre la v3');

    // El formulario va primero en el DOM: para pedir un cambio no hay que bajar.
    const formulario = el().querySelector('form.pedido')!;
    const conversacion = el().querySelector('.conversacion')!;
    expect(
      formulario.compareDocumentPosition(conversacion) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();

    f.componentInstance.version.set({ ...V3, id: 'v4', numero: 4 });
    f.detectChanges();
    expect(pregunta.textContent?.trim()).toBe('¿Qué quieres cambiar de la v4?');
  });

  it('antes de pedir el cambio llama a «antes de pedir» (guardar la maquetación, FR-118) y espera', async () => {
    const orden: string[] = [];
    let soltar!: () => void;
    await crear([]);
    f.componentInstance.antes.set(
      () =>
        new Promise<void>((r) => {
          orden.push('antes');
          soltar = r;
        }),
    );
    // Sin nada que guardar, «antes de pedir» devuelve null y el pedido sale al momento (lo prueba el panel).
    f.detectChanges();
    escribir('Haz el titular más corto');
    boton('Pedir el cambio')!.click();
    await asentar();
    http.expectNone({ method: 'POST', url: `${BASE}/chat` });
    soltar();
    await asentar();
    const req = http.expectOne({ method: 'POST', url: `${BASE}/chat` });
    orden.push('pedir');
    expect(orden).toEqual(['antes', 'pedir']);
    req.flush({ mensajes: [], version: null, enUso: false });
    await asentar();
  });

  it('enseña la conversación, la más nueva primero, con su hora, su base y «Abrir vN»', async () => {
    await crear();
    const mensajes = [...el().querySelectorAll('.conversacion li')];
    expect(mensajes).toHaveLength(2);
    expect(el().querySelector('.conversacion')?.getAttribute('aria-label')).toBe(
      'Conversación con el agente, la más nueva primero',
    );
    expect(mensajes[0].textContent).toContain('Agente');
    expect(mensajes[0].textContent).toContain('Acorté el titular.');
    expect(mensajes[0].querySelector('.quien')?.textContent).toMatch(/\d/);
    expect(mensajes[1].textContent).toContain('Andy');
    expect(mensajes[1].textContent).toContain('sobre la v1');
    expect(mensajes[1].textContent).toContain('Haz el titular más corto');
    boton('Abrir v2')!.click();
    expect(f.componentInstance.abiertas).toEqual(['v2']);
  });

  it('sin mensajes lo dice; el contador sigue al texto y el botón no deja enviar vacío ni pasado de 500', async () => {
    await crear([]);
    expect(texto()).toContain('Todavía no hay mensajes.');
    expect(boton('Pedir el cambio')?.disabled).toBe(true);
    escribir('Más corto');
    expect(texto()).toContain('9 / 500');
    expect(boton('Pedir el cambio')?.disabled).toBe(false);
    escribir('x'.repeat(501));
    expect(el().querySelector('.contador')?.classList).toContain('mal');
    expect(boton('Pedir el cambio')?.disabled).toBe(true);
  });

  it('pedir un cambio: manda la versión que se ve y el nombre de Ajustes, espera al agente y avisa de la versión nueva', async () => {
    TestBed.inject(SettingsStore).staffUsuario.set('Ana Torres');
    await crear([]);
    escribir('  Haz el titular más corto ');
    boton('Pedir el cambio')!.click();
    f.detectChanges();
    // aria-disabled mientras trabaja: el foco no se pierde (T035).
    expect(boton('El agente está trabajando…')?.getAttribute('aria-disabled')).toBe('true');
    expect(campo().disabled).toBe(true);

    const req = http.expectOne({ method: 'POST', url: `${BASE}/chat` });
    expect(req.request.body).toEqual({
      idPeticion: expect.any(String),
      versionId: 'v3',
      mensaje: 'Haz el titular más corto',
      actor: 'Ana Torres',
    });
    const V4 = { ...V3, id: 'v4', numero: 4, desdeChat: true };
    req.flush(
      {
        mensajes: [
          { ...CONVERSACION[0], id: 'm3', versionBaseId: 'v3', versionBaseNumero: 3 },
          { ...CONVERSACION[1], id: 'm4', versionCreadaId: 'v4', versionCreadaNumero: 4 },
        ],
        version: V4,
        enUso: true,
      },
      { status: 201, statusText: 'Created' },
    );
    await asentar();

    expect(f.componentInstance.cambios).toEqual([{ version: V4, enUso: true }]);
    expect(el().querySelectorAll('.conversacion li')).toHaveLength(2);
    expect(boton('Abrir v4')).toBeDefined();
    expect(campo().value).toBe('');
  });

  it('«no se puede» o una respuesta se suman a la conversación sin versión nueva', async () => {
    await crear([]);
    escribir('Pon la fecha');
    boton('Pedir el cambio')!.focus();
    boton('Pedir el cambio')!.click();
    f.detectChanges();
    expect(document.activeElement).toBe(boton('El agente está trabajando…'));
    http.expectOne(`${BASE}/chat`).flush(
      {
        mensajes: [
          { id: 'm5', autor: 'PERSONA', texto: 'Pon la fecha', versionBaseNumero: 3 },
          {
            id: 'm6',
            autor: 'AGENTE',
            tipo: 'NO_PERMITIDO',
            texto: 'Las fechas salen de la campaña.',
            versionBaseNumero: 3,
          },
        ],
        version: null,
        enUso: false,
      },
      { status: 201, statusText: 'Created' },
    );
    await asentar();
    expect(f.componentInstance.cambios).toEqual([]);
    expect(texto()).toContain('Las fechas salen de la campaña.');
    expect(el().querySelector('.conversacion button')).toBeNull();
    // Con el campo vacío, «Pedir el cambio» se desactiva: el foco pasa al campo (T035).
    expect(boton('Pedir el cambio')?.disabled).toBe(true);
    expect(document.activeElement).toBe(campo());
  });

  it('con un 503 el pedido se queda escrito, avisa, ofrece corregir a mano y reintentar repite el idPeticion', async () => {
    await crear([]);
    escribir('Más corto');
    boton('Pedir el cambio')!.click();
    const primero = http.expectOne(`${BASE}/chat`);
    const id = primero.request.body.idPeticion;
    primero.flush(
      { detail: 'La IA no está disponible ahora: tiempo_agotado', motivo: 'tiempo_agotado' },
      { status: 503, statusText: 'No disponible' },
    );
    await asentar();

    expect(campo().value).toBe('Más corto');
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'El agente no respondió: la IA tardó demasiado en responder',
    );
    boton('Corregir a mano')!.click();
    expect(f.componentInstance.aMano()).toBe(1);

    boton('Pedir el cambio')!.click();
    const reintento = http.expectOne(`${BASE}/chat`);
    expect(reintento.request.body.idPeticion).toBe(id);
    reintento.flush({ mensajes: [], version: null }, { status: 200, statusText: 'OK' });
    await asentar();

    escribir('Más largo');
    boton('Pedir el cambio')!.click();
    const otro = http.expectOne(`${BASE}/chat`);
    expect(otro.request.body.idPeticion).not.toBe(id);
    otro.flush({ mensajes: [], version: null }, { status: 201, statusText: 'Created' });
    await asentar();
  });

  it('en una campaña archivada solo se lee', async () => {
    f = TestBed.createComponent(Anfitrion);
    f.componentInstance.archivada.set(true);
    f.detectChanges();
    http.expectOne(`${BASE}/chat`).flush(CONVERSACION);
    await asentar();
    expect(el().querySelectorAll('.conversacion li')).toHaveLength(2);
    expect(campo()).toBeNull();
    expect(boton('Pedir el cambio')).toBeUndefined();
    expect(texto()).toContain('la conversación se puede leer, pero no se piden cambios');
  });
});
