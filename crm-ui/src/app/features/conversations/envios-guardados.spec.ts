import { HttpRequest, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Component } from '@angular/core';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Sesion } from '../../core/auth/sesion';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import type { ConversacionBandejaApi, EstadoAtencion } from '../../core/conversaciones/bandeja-api';
import { CLAVE_BORRADORES } from './borradores';
import { ConversacionAbierta } from './conversacion-abierta';
import { EnvioConversacion } from './envio';
import { CLAVE_ENVIOS, leerEnvios } from './envios-guardados';

const ID = '0192a000-0000-7000-8000-000000000001';
const URL_MENSAJES = `/api/bandeja/conversaciones/${ID}/mensajes`;
const enHoras = (h: number) => new Date(Date.now() + h * 3_600_000).toISOString();
const chat = (extra: Partial<ConversacionBandejaApi> = {}): ConversacionBandejaApi => ({
  conversation_id: ID, interlocutor: '51999888777', state: 'TOMADA', revision: 4, pending: false,
  window_until: enHoras(20), operador_id: 'consola', responsable: 'CONSOLA', contacto: { id: 'k1', nombre: 'Rosa' }, ...extra,
});
const toma = (revision: number): EstadoAtencion => ({
  conversation_id: ID, state: 'TOMADA', revision, operador_id: 'consola', window_until: enHoras(20),
  subject_ref: {
    account_id: 'cuenta', conversation_id: ID, interlocutor: '51999888777', message_id: 'm1',
    provider_message_id: 'wamid.1', occurred_at: new Date().toISOString(), evidence_hash: 'a'.repeat(64),
  },
  authorization_ref: { id: 'grant', revision: 1 },
});
const texto = (body: string) => ({ type: 'text', body }) as const;

@Component({ template: '' })
class Nada {}

describe('Lo que se mandó no se pierde al recargar ni al salir de Conversaciones', () => {
  let http: HttpTestingController;
  let abierta: ConversacionAbierta;
  let envios: EnvioConversacion;
  const activa = signal(true);

  const envio = (r: HttpRequest<unknown>) => r.url === URL_MENSAJES && r.method === 'POST';
  const hilo = (r: HttpRequest<unknown>) => r.url === URL_MENSAJES && r.method === 'GET';
  const espera = () => new Promise((r) => setTimeout(r, 0));
  async function pedido(pred: (r: HttpRequest<unknown>) => boolean): Promise<TestRequest> {
    for (let i = 0; i < 30; i++) {
      const r = http.match(pred);
      if (r.length) return r[0];
      await espera();
    }
    throw new Error('No salió el pedido esperado');
  }
  async function trasEnvio(): Promise<void> {
    (await pedido((r) => r.url === '/api/bandeja/conversaciones')).flush({ items: [chat()] });
    (await pedido(hilo)).flush({ items: [], next_cursor: null });
    await espera();
  }
  /** Una página nueva: solo queda lo que se guardó. */
  function cargarPagina(): void {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([{ path: '**', component: Nada }]),
        { provide: Sesion, useValue: { activa, cabecera: () => null } },
        { provide: AtencionPendiente, useValue: { total: signal(0), items: signal([]), sinConexion: signal(false), consultar: () => undefined } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    abierta = TestBed.inject(ConversacionAbierta);
    envios = TestBed.inject(EnvioConversacion);
    envios.pausaMs = 1;
  }
  async function abrir(): Promise<void> {
    abierta.abrir(chat());
    (await pedido(hilo)).flush({ items: [], next_cursor: null });
    abierta.atencion.set(toma(4));
    await espera();
  }

  beforeEach(() => {
    sessionStorage.clear();
    activa.set(true);
    cargarPagina();
  });
  afterEach(() => sessionStorage.clear());

  it('sin confirmar y recargando: vuelve a su chat con «Comprobar», nada sale solo y se comprueba con la misma clave', async () => {
    await abrir();
    void envios.mandar(texto('Hola, Rosa'), 'Hola, Rosa');
    const primera = await pedido(envio);
    const clave = primera.request.headers.get('Idempotency-Key');
    primera.flush(null, { status: 0, statusText: 'Unknown Error' });
    await espera();

    cargarPagina();
    // Antes de abrirlo ya se sabe: su fila y el aviso.
    expect(abierta.envios()).toEqual({ [ID]: 'sin-confirmar' });
    expect(abierta.porRevisar()).toHaveLength(1);
    await abrir();
    expect(envios.cola()).toMatchObject([{ texto: 'Hola, Rosa', estado: 'sin-confirmar' }]);
    expect(envios.error()).toContain('no sabemos si llegó');
    http.expectNone(envio);

    void envios.verificar();
    const otra = await pedido(envio);
    expect(otra.request.headers.get('Idempotency-Key')).toBe(clave);
    expect(otra.request.body).toEqual(primera.request.body);
    otra.flush({ envio_id: 'e1', execution: 'ACEPTADO', revision: 2 });
    await trasEnvio();
    expect(sessionStorage.getItem(CLAVE_ENVIOS)).toBeNull();
  });

  it('tres seguidos y recargar con el primero en camino: siguen los tres, en orden, y al comprobar salen una vez cada uno', async () => {
    await abrir();
    for (const t of ['uno', 'dos', 'tres']) void envios.mandar(texto(t), t);
    const primera = await pedido(envio);

    cargarPagina();
    await abrir();
    expect(envios.cola().map((m) => m.texto)).toEqual(['uno', 'dos', 'tres']);
    await espera();
    http.expectNone(envio);

    void envios.verificar();
    const claves = new Set<string | null>();
    for (const t of ['uno', 'dos', 'tres']) {
      const r = await pedido((x) => {
        if (x.url.endsWith('/atencion')) return true;
        return envio(x);
      });
      const e = r.request.url.endsWith('/atencion') ? (r.flush(toma(5)), await pedido(envio)) : r;
      expect((e.request.body as { content: { body: string } }).content.body).toBe(t);
      if (t === 'uno') expect(e.request.headers.get('Idempotency-Key')).toBe(primera.request.headers.get('Idempotency-Key'));
      claves.add(e.request.headers.get('Idempotency-Key'));
      e.flush({ envio_id: t, execution: 'ACEPTADO', revision: 2 });
      await trasEnvio();
    }
    expect(claves.size).toBe(3);
    http.expectNone(envio);
    expect(leerEnvios()).toEqual({});
  });

  it('si el bot ya no reconoce la clave, se dice y se deja decidir: el texto vuelve al cuadro y no sale nada', async () => {
    await abrir();
    void envios.mandar(texto('Hola, Rosa'), 'Hola, Rosa');
    (await pedido(envio)).flush(null, { status: 0, statusText: 'Unknown Error' });
    await espera();
    cargarPagina();
    await abrir();
    void envios.verificar();
    (await pedido(envio)).flush({ code: 'revision_obsoleta' }, { status: 409, statusText: 'Conflict' });
    await trasEnvio();
    expect(envios.error()).toContain('ya no reconoce ese envío');
    expect(abierta.borrador()).toBe('Hola, Rosa');
    expect(envios.cola()).toEqual([]);
    http.expectNone(envio);
    expect(leerEnvios()).toEqual({});
  });

  it('al recargar con un archivo ya subido se comprueba con su misma clave; de lo que no terminó de subir se dice qué era (spec 053)', async () => {
    const datos = { archivo_id: 'arch-1', clase: 'image', tipo: 'image/jpeg', nombre: 'playa.jpg', bytes: 3, nota_de_voz: false } as const;
    const base = { datos, leyenda: 'Mira', contenido: null, desde: 0, clave: 'clave-1', estado: 'mandando', avance: 1, motivo: null } as const;
    await abrir();
    const s = abierta.sesion();
    s.archivos.set([base, { ...base, datos: { ...datos, archivo_id: 'arch-2', clase: 'document', nombre: 'Temario.pdf' }, estado: 'subiendo', avance: 0.3 }]);
    void envios.mandarArchivo(s, base);
    const primera = await pedido(envio);

    cargarPagina();
    await abrir();
    expect(envios.error()).toContain('Pulsa «Comprobar»');
    expect(envios.error()).toContain('no se mandó: Temario.pdf');
    expect(abierta.sesion().archivos()).toMatchObject([{ datos: { archivo_id: 'arch-1' }, leyenda: 'Mira', estado: 'mandando' }]);
    http.expectNone(envio);
    void envios.verificar();
    const otra = await pedido(envio);
    expect(otra.request.body).toEqual(primera.request.body);
    expect(otra.request.headers.get('Idempotency-Key')).toBe('clave-1');
    otra.flush({ envio_id: 'e1', execution: 'ACEPTADO', revision: 2 });
    await trasEnvio();
  });

  it('«Descartar» quita el aviso sin mandar nada, y lo que iba detrás vuelve al cuadro', async () => {
    await abrir();
    void envios.mandar(texto('uno'), 'uno');
    void envios.mandar(texto('dos'), 'dos');
    (await pedido(envio)).flush(null, { status: 0, statusText: 'Unknown Error' });
    await espera();
    envios.descartar();
    expect(abierta.envioIncierto()).toBeNull();
    expect(envios.error()).toBeNull();
    expect(abierta.borrador()).toBe('dos');
    expect(leerEnvios()).toEqual({});
    http.expectNone(envio);
  });

  it('al salir de Conversaciones con mensajes en camino, terminan y no queda nada guardado', async () => {
    await abrir();
    void envios.mandar(texto('viaje'), 'viaje');
    const r = await pedido(envio);
    abierta.cerrar();
    r.flush({ envio_id: 'e1', execution: 'ACEPTADO', revision: 2 });
    for (let i = 0; i < 10; i++) {
      await espera();
      http.match(() => true).forEach((x) => !x.cancelled && x.flush({ items: x.request.url === URL_MENSAJES ? [] : [chat()], next_cursor: null }));
    }
    expect(leerEnvios()).toEqual({});
    expect(abierta.porRevisar()).toEqual([]);
  });

  it('«Salir» borra los envíos y los borradores; si la sesión venció, se conservan', async () => {
    const preparar = async () => {
      await abrir();
      void envios.mandar(texto('privado'), 'privado');
      (await pedido(envio)).flush(null, { status: 0, statusText: 'Unknown Error' });
      await espera();
      abierta.escribir('a medias');
      activa.set(false);
    };
    await preparar();
    await TestBed.inject(Router).navigateByUrl('/login?volver=%2Fconversaciones&vencida=1');
    expect(Object.keys(leerEnvios())).toEqual([ID]);
    await TestBed.inject(Router).navigateByUrl('/login');
    expect(sessionStorage.getItem(CLAVE_ENVIOS)).toBeNull();
    expect(sessionStorage.getItem(CLAVE_BORRADORES)).toBeNull();
    expect(abierta.envios()).toEqual({});
  });

  it('un guardado estropeado no rompe nada', () => {
    for (const malo of ['{', '[]', '{"x":null}', `{"${ID}":{"chat":{"conversation_id":"otro"},"cola":[{}]}}`]) {
      sessionStorage.setItem(CLAVE_ENVIOS, malo);
      expect(leerEnvios()).toEqual({});
    }
  });
});
