import { HttpErrorResponse } from '@angular/common/http';
import { effect, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { guardarMaquetacionAlSalir, routes } from '../../../app.routes';
import type { Maquetacion, VersionFlyer } from '../../../core/api/models';
import { SettingsStore } from '../../../core/settings/settings-store';
import {
  ESPERA_GUARDADO_MS,
  ESPERA_REINTENTO_MS,
  EditorMaquetacion,
  PASOS_DESHACER,
} from './editor-maquetacion';
import { FlyerService } from './flyer.service';
import type { FormatoFlyer } from './svg-flyer';

const C = 'c1';
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

/** La v1 con el titular movido en historia (revisión 3); vertical y cuadrado, sin fila. */
const V1: VersionFlyer = {
  id: 'v1',
  numero: 1,
  maquetaciones: [
    { formato: 'HISTORIA', bloques: { titular: { x: 10, y: 20 } }, fondo: null, revision: 3 },
  ],
};

/** Un guardado que la prueba responde cuando quiere. */
interface Llamada {
  campanaId: string;
  versionId: string;
  formato: string;
  cuerpo: { revision: number; bloques: object; fondo: string | null };
  actor: string | null;
  idPeticion: string;
  resolver(m: Partial<Maquetacion>): void;
  fallar(e: unknown): void;
}

const sinRed = () => new HttpErrorResponse({ status: 0, statusText: 'Unknown Error' });
const otraPersona = (actual: Partial<Maquetacion>) =>
  new HttpErrorResponse({
    status: 409,
    error: { title: 'La maquetación cambió', actual: { formato: 'HISTORIA', ...actual } },
  });

/**
 * El estado de la maquetación de la versión abierta (specs/005, T027; R3, R4, FR-113, FR-114,
 * FR-126, FR-127), con temporizadores falsos y un `FlyerService` que responde cuando se le dice.
 */
describe('EditorMaquetacion', () => {
  let llamadas: Llamada[];
  let editor: EditorMaquetacion;

  beforeEach(() => {
    vi.useFakeTimers();
    llamadas = [];
    const guardarMaquetacion = vi.fn(
      (
        campanaId: string,
        versionId: string,
        formato: string,
        cuerpo: Llamada['cuerpo'],
        actor: string | null,
        idPeticion: string,
      ) =>
        new Promise<Partial<Maquetacion>>((resolver, fallar) =>
          llamadas.push({
            campanaId,
            versionId,
            formato,
            cuerpo,
            actor,
            idPeticion,
            resolver,
            fallar,
          }),
        ),
    );
    TestBed.configureTestingModule({
      providers: [EditorMaquetacion, { provide: FlyerService, useValue: { guardarMaquetacion } }],
    });
    TestBed.inject(SettingsStore).staffUsuario.set('  Ana Torres ');
    editor = TestBed.inject(EditorMaquetacion);
  });

  afterEach(() => vi.useRealTimers());

  /** Deja correr las promesas pendientes. */
  const correr = () => vi.advanceTimersByTimeAsync(0);

  it('guarda solo a los 1,5 s del último cambio, con la revisión vista, el actor y el formato', async () => {
    editor.abrir(C, V1, 'historia', false);
    expect(editor.maquetacion()).toEqual({ bloques: { titular: { x: 10, y: 20 } }, fondo: null });
    expect(editor.revision()).toBe(3);
    expect(editor.estado()).toBe('GUARDADO');

    expect(editor.ajustar('titular', { x: 50 })).toBe(true);
    expect(editor.estado()).toBe('GUARDANDO');
    await vi.advanceTimersByTimeAsync(1000);
    editor.ajustar('titular', { y: 60 });
    await vi.advanceTimersByTimeAsync(ESPERA_GUARDADO_MS - 1);
    expect(llamadas).toHaveLength(0);
    await vi.advanceTimersByTimeAsync(1);
    expect(llamadas).toHaveLength(1);
    expect(llamadas[0]).toMatchObject({
      campanaId: C,
      versionId: 'v1',
      formato: 'HISTORIA',
      cuerpo: { revision: 3, bloques: { titular: { x: 50, y: 60 } }, fondo: null },
      actor: 'Ana Torres',
      idPeticion: expect.stringMatching(UUID),
    });

    llamadas[0].resolver({ revision: 4 });
    await correr();
    expect(editor.estado()).toBe('GUARDADO');
    expect(editor.revision()).toBe(4);
    expect(editor.pendiente()).toBe(false);
    // Lo mismo otra vez no es un cambio: ni paso ni guardado.
    expect(editor.ajustar('titular', { x: 50 })).toBe(false);
  });

  it('vaciar guarda ya; cambiar de formato guarda el anterior sin esperar, y cada formato es suyo', async () => {
    editor.abrir(C, V1, 'vertical', false);
    editor.cambiarFondo('#AABBCC');
    const vaciado = editor.vaciar();
    expect(llamadas).toHaveLength(1);
    expect(llamadas[0].formato).toBe('VERTICAL');
    expect(llamadas[0].cuerpo).toEqual({ revision: 0, bloques: {}, fondo: '#aabbcc' });
    llamadas[0].resolver({ revision: 1 });
    expect(await vaciado).toBe(true);

    editor.ajustar('titular', { x: 5 });
    editor.abrir(C, V1, 'cuadrado', false);
    expect(llamadas).toHaveLength(2);
    expect(llamadas[1].formato).toBe('VERTICAL');
    expect(llamadas[1].cuerpo.revision).toBe(1);
    expect(editor.maquetacion()).toEqual({ bloques: {}, fondo: null });
    expect(editor.maquetacionDel('vertical')).toEqual({
      bloques: { titular: { x: 5 } },
      fondo: '#aabbcc',
    });
    expect(editor.maquetacionDel('historia').bloques.titular).toEqual({ x: 10, y: 20 });
    llamadas[1].resolver({ revision: 2 });
    await correr();
    expect(editor.pendiente()).toBe(false);

    // Abrir otra versión también guarda lo del formato que se deja.
    editor.ajustar('bajada', { y: 400 });
    editor.abrir(C, { id: 'v2', numero: 2 }, 'cuadrado', false);
    expect(llamadas).toHaveLength(3);
    expect(llamadas[2]).toMatchObject({ versionId: 'v1', formato: 'CUADRADO' });
  });

  it('releer la versión no pisa lo que se edita; una revisión nueva entra si no hay nada pendiente', async () => {
    editor.abrir(C, V1, 'historia', false);
    editor.ajustar('titular', { x: 99 });
    const otra = (revision: number): VersionFlyer => ({
      ...V1,
      maquetaciones: [{ formato: 'HISTORIA', bloques: { pie: { y: 1 } }, revision }],
    });
    editor.abrir(C, otra(5), 'historia', false);
    expect(editor.maquetacion().bloques.titular).toEqual({ x: 99, y: 20 });
    expect(llamadas).toHaveLength(0);

    await vi.advanceTimersByTimeAsync(ESPERA_GUARDADO_MS);
    llamadas[0].resolver({ revision: 4 });
    await correr();
    editor.abrir(C, otra(9), 'historia', false);
    expect(editor.maquetacion()).toEqual({ bloques: { pie: { y: 1 } }, fondo: null });
    expect(editor.revision()).toBe(9);
  });

  it('deshace y rehace paso a paso; un cambio nuevo borra lo rehecho y cada paso se guarda', async () => {
    editor.abrir(C, V1, 'historia', false);
    const x = () => editor.maquetacion().bloques.titular?.x;
    expect(editor.puedeDeshacer()).toBe(false);
    editor.ajustar('titular', { x: 1 });
    editor.ajustar('titular', { x: 2 });
    editor.ajustar('titular', { x: 3 });
    expect(editor.deshacer()).toBe(true);
    expect(x()).toBe(2);
    editor.deshacer();
    expect(x()).toBe(1);
    expect(editor.rehacer()).toBe(true);
    expect(x()).toBe(2);
    expect(editor.puedeRehacer()).toBe(true);
    editor.ajustar('titular', { x: 9 });
    expect(editor.puedeRehacer()).toBe(false);
    expect(editor.rehacer()).toBe(false);
    editor.deshacer();
    expect(x()).toBe(2);

    editor.restablecerBloque('titular');
    expect(editor.maquetacion().bloques).toEqual({});
    editor.deshacer();
    expect(editor.maquetacion().bloques.titular).toEqual({ x: 2, y: 20 });
    editor.restablecerFormato();
    expect(editor.maquetacion()).toEqual({ bloques: {}, fondo: null });
    editor.deshacer();

    await vi.advanceTimersByTimeAsync(ESPERA_GUARDADO_MS);
    expect(llamadas).toHaveLength(1);
    expect(llamadas[0].cuerpo.bloques).toEqual({ titular: { x: 2, y: 20 } });
  });

  it('la pantalla puede abrir desde un effect sobre la versión y el formato sin dar vueltas', () => {
    const formato = signal<FormatoFlyer>('vertical');
    let veces = 0;
    TestBed.runInInjectionContext(() =>
      effect(() => {
        veces++;
        editor.abrir(C, V1, formato(), false);
      }),
    );
    TestBed.tick();
    formato.set('historia');
    TestBed.tick();
    expect(veces).toBe(2);
    expect(editor.formato()).toBe('historia');
    expect(editor.revision()).toBe(3);
  });

  it(`la pila guarda hasta ${PASOS_DESHACER} pasos por versión y formato`, () => {
    editor.abrir(C, V1, 'vertical', false);
    for (let i = 1; i <= 60; i++) {
      editor.ajustar('titular', { x: i });
    }
    let pasos = 0;
    while (editor.deshacer()) {
      pasos++;
    }
    expect(pasos).toBe(PASOS_DESHACER);
    expect(editor.maquetacion().bloques.titular?.x).toBe(10);

    // La de otro formato empieza vacía.
    editor.abrir(C, V1, 'cuadrado', false);
    expect(editor.puedeDeshacer()).toBe(false);
  });

  it('el 409 por revisión pasa a CONFLICTO y «Cargar la suya» la deja sin guardar nada', async () => {
    editor.abrir(C, V1, 'historia', false);
    editor.ajustar('titular', { x: 300 });
    await vi.advanceTimersByTimeAsync(ESPERA_GUARDADO_MS);
    llamadas[0].fallar(
      otraPersona({
        bloques: { bajada: { y: 900 } },
        fondo: '#000000',
        revision: 7,
        actualizadoPor: 'Luis',
      }),
    );
    await correr();
    expect(editor.estado()).toBe('CONFLICTO');
    expect(editor.conflicto()).toMatchObject({ revision: 7, actualizadoPor: 'Luis' });
    expect(editor.pendiente()).toBe(true);

    // Mientras dura el conflicto no se guarda nada en silencio.
    editor.ajustar('titular', { x: 301 });
    await vi.advanceTimersByTimeAsync(ESPERA_GUARDADO_MS * 2);
    expect(llamadas).toHaveLength(1);

    editor.cargarLaSuya();
    expect(editor.maquetacion()).toEqual({ bloques: { bajada: { y: 900 } }, fondo: '#000000' });
    expect(editor.revision()).toBe(7);
    expect(editor.estado()).toBe('GUARDADO');
    expect(editor.conflicto()).toBeNull();
    expect(llamadas).toHaveLength(1);
    // La propia queda un paso atrás.
    editor.deshacer();
    expect(editor.maquetacion().bloques.titular).toEqual({ x: 301, y: 20 });
  });

  it('«Quedarme con la mía» reenvía la propia sobre la revisión nueva, con otro idPeticion', async () => {
    editor.abrir(C, V1, 'historia', false);
    editor.ajustar('titular', { x: 300 });
    await vi.advanceTimersByTimeAsync(ESPERA_GUARDADO_MS);
    llamadas[0].fallar(otraPersona({ bloques: {}, revision: 7 }));
    await correr();

    const quedarme = editor.quedarmeConLaMia();
    expect(llamadas).toHaveLength(2);
    expect(llamadas[1].cuerpo).toEqual({
      revision: 7,
      bloques: { titular: { x: 300, y: 20 } },
      fondo: null,
    });
    expect(llamadas[1].idPeticion).not.toBe(llamadas[0].idPeticion);
    llamadas[1].resolver({ revision: 8 });
    expect(await quedarme).toBe(true);
    expect(editor.estado()).toBe('GUARDADO');
    expect(editor.revision()).toBe(8);
  });

  it('sin red queda SIN_GUARDAR y reintenta con el mismo idPeticion; otro cambio usa uno nuevo', async () => {
    editor.abrir(C, V1, 'historia', false);
    editor.ajustar('titular', { x: 40 });
    await vi.advanceTimersByTimeAsync(ESPERA_GUARDADO_MS);
    llamadas[0].fallar(sinRed());
    await correr();
    expect(editor.estado()).toBe('SIN_GUARDAR');
    expect(editor.aviso()).toMatchObject({ tono: 'mal' });
    expect(editor.maquetacion().bloques.titular?.x).toBe(40);

    // Solo, a los 5 s.
    await vi.advanceTimersByTimeAsync(ESPERA_REINTENTO_MS);
    expect(llamadas).toHaveLength(2);
    expect(editor.estado()).toBe('GUARDANDO');
    expect(llamadas[1].idPeticion).toBe(llamadas[0].idPeticion);
    llamadas[1].fallar(sinRed());
    await correr();

    // A mano, igual.
    const reintento = editor.reintentar();
    expect(llamadas[2].idPeticion).toBe(llamadas[0].idPeticion);
    llamadas[2].fallar(new HttpErrorResponse({ status: 503 }));
    expect(await reintento).toBe(false);

    // Otro cambio es otro guardado.
    editor.ajustar('titular', { x: 41 });
    await vi.advanceTimersByTimeAsync(ESPERA_GUARDADO_MS);
    expect(llamadas).toHaveLength(4);
    expect(llamadas[3].idPeticion).not.toBe(llamadas[0].idPeticion);
    expect(llamadas[3].cuerpo.bloques).toEqual({ titular: { x: 41, y: 20 } });
    llamadas[3].resolver({ revision: 4 });
    await correr();
    expect(editor.estado()).toBe('GUARDADO');
    expect(editor.aviso()).toBeNull();
    await vi.advanceTimersByTimeAsync(ESPERA_REINTENTO_MS * 2);
    expect(llamadas).toHaveLength(4);
  });

  it('un cambio mientras se guarda espera su turno y se guarda después con la revisión nueva', async () => {
    editor.abrir(C, V1, 'historia', false);
    editor.ajustar('titular', { x: 1 });
    await vi.advanceTimersByTimeAsync(ESPERA_GUARDADO_MS);
    editor.ajustar('titular', { x: 2 });
    await vi.advanceTimersByTimeAsync(ESPERA_GUARDADO_MS);
    expect(llamadas).toHaveLength(1);
    llamadas[0].resolver({ revision: 4 });
    await correr();
    expect(llamadas).toHaveLength(2);
    expect(llamadas[1].cuerpo).toMatchObject({
      revision: 4,
      bloques: { titular: { x: 2, y: 20 } },
    });
    llamadas[1].resolver({ revision: 5 });
    await correr();
    expect(editor.estado()).toBe('GUARDADO');
  });

  it('al salir con el guardado bueno no pregunta', async () => {
    editor.abrir(C, V1, 'historia', false);
    expect(await editor.salir()).toBe(true);
    expect(llamadas).toHaveLength(0);

    editor.ajustar('titular', { x: 7 });
    const salida = editor.salir();
    expect(llamadas).toHaveLength(1);
    llamadas[0].resolver({ revision: 4 });
    expect(await salida).toBe(true);
    expect(editor.preguntaSalida()).toBe(false);
  });

  it('al salir con el guardado fallido pregunta y espera la respuesta', async () => {
    editor.abrir(C, V1, 'historia', false);
    editor.ajustar('titular', { x: 7 });
    const quedarse = editor.salir();
    llamadas[0].fallar(sinRed());
    await correr();
    expect(editor.preguntaSalida()).toBe(true);
    editor.responderSalida(false);
    expect(await quedarse).toBe(false);
    expect(editor.preguntaSalida()).toBe(false);

    const irse = editor.salir();
    expect(llamadas).toHaveLength(2);
    llamadas[1].fallar(sinRed());
    await correr();
    editor.responderSalida(true);
    expect(await irse).toBe(true);
  });

  it('la ruta del flyer pide salir a su pantalla, que primero guarda', async () => {
    const ruta = routes.find((r) => r.path === 'campanas/:id/flyer');
    expect(ruta?.canDeactivate).toContain(guardarMaquetacionAlSalir);
    const salir = (pantalla: unknown) =>
      guardarMaquetacionAlSalir(pantalla as never, null as never, null as never, null as never);

    editor.abrir(C, V1, 'historia', false);
    editor.ajustar('titular', { x: 7 });
    const salida = salir({ editorMaquetacion: editor }) as Promise<boolean>;
    expect(llamadas).toHaveLength(1);
    llamadas[0].resolver({ revision: 4 });
    expect(await salida).toBe(true);
    // Sin editor (o sin pantalla) no hay nada que guardar.
    expect(salir({})).toBe(true);
    expect(salir(null)).toBe(true);
  });

  it('al cerrar la pestaña avisa el navegador solo con cambios sin guardar', () => {
    editor.abrir(C, V1, 'historia', false);
    const cerrar = () => {
      const ev = new Event('beforeunload', { cancelable: true });
      window.dispatchEvent(ev);
      return ev.defaultPrevented;
    };
    expect(cerrar()).toBe(false);
    editor.ajustar('titular', { x: 7 });
    expect(cerrar()).toBe(true);
    // Y de paso intenta guardarlo ya.
    expect(llamadas).toHaveLength(1);
  });

  it('en una campaña archivada se ve pero no se cambia; un 409 sin «actual» la deja archivada', async () => {
    editor.abrir(C, V1, 'historia', true);
    expect(editor.editable()).toBe(false);
    expect(editor.ajustar('titular', { x: 7 })).toBe(false);
    expect(editor.restablecerFormato()).toBe(false);
    expect(editor.deshacer()).toBe(false);
    expect(editor.maquetacion().bloques.titular).toEqual({ x: 10, y: 20 });
    expect(await editor.vaciar()).toBe(true);
    expect(llamadas).toHaveLength(0);

    // Archivada mientras se editaba: el servidor responde 409 sin la maquetación de nadie.
    editor.abrir(C, V1, 'historia', false);
    editor.ajustar('titular', { x: 7 });
    await vi.advanceTimersByTimeAsync(ESPERA_GUARDADO_MS);
    llamadas[0].fallar(new HttpErrorResponse({ status: 409, error: { title: 'Archivada' } }));
    await correr();
    expect(editor.archivada()).toBe(true);
    expect(editor.editable()).toBe(false);
    expect(editor.estado()).toBe('SIN_GUARDAR');
    expect(editor.aviso()?.texto).toContain('archivada');
    expect(editor.ajustar('titular', { x: 8 })).toBe(false);
    await vi.advanceTimersByTimeAsync(ESPERA_REINTENTO_MS * 3);
    expect(llamadas).toHaveLength(1);
  });

  it('un 422 dice por qué y no se reintenta solo', async () => {
    editor.abrir(C, V1, 'historia', false);
    editor.ajustar('titular', { x: 7 });
    await vi.advanceTimersByTimeAsync(ESPERA_GUARDADO_MS);
    llamadas[0].fallar(
      new HttpErrorResponse({
        status: 422,
        error: { detail: 'La maquetación no es válida', fallas: ['titular.escala'] },
      }),
    );
    await correr();
    expect(editor.estado()).toBe('SIN_GUARDAR');
    expect(editor.aviso()).toEqual({ tono: 'aviso', texto: 'La maquetación no es válida' });
    await vi.advanceTimersByTimeAsync(ESPERA_REINTENTO_MS * 3);
    expect(llamadas).toHaveLength(1);
  });
});
