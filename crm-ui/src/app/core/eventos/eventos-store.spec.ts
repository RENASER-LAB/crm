import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { SettingsStore } from '../settings/settings-store';
import { EventosStore } from './eventos-store';

/**
 * El caso que motiva esto ocurrió de verdad: se recreó la base, el evento salió
 * con otro id y la consola mostró «todavía no hay asistentes registrados» con
 * ocho personas dentro. El desplegable, que tampoco encontraba ese id, decía
 * «Todos los eventos»: las dos cosas mentían a la vez.
 */
describe('EventosStore · evento elegido que ya no existe', () => {
  let http: HttpTestingController;
  let settings: SettingsStore;

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    settings = TestBed.inject(SettingsStore);
  });

  /** Crea el store, responde la lista de eventos y deja correr el efecto. */
  async function conEventos(ids: string[]): Promise<void> {
    const store = TestBed.inject(EventosStore);
    // El resource no pide nada hasta que alguien lee su valor.
    store.eventos.value();
    TestBed.tick();

    http.expectOne('/api/eventos').flush(ids.map((id) => ({ id, nombre: id })));
    // El resource resuelve en una microtarea; el efecto corre en el siguiente
    // ciclo de sincronización, así que hacen falta las dos cosas.
    await new Promise((listo) => setTimeout(listo, 0));
    TestBed.tick();
  }

  it('descarta el id guardado cuando no está en la lista', async () => {
    settings.eventoId.set('fantasma-1234');
    await conEventos(['evento-real']);

    expect(settings.eventoId()).toBeNull();
  });

  it('conserva el id guardado cuando sí existe', async () => {
    settings.eventoId.set('evento-real');
    await conEventos(['evento-real', 'otro']);

    expect(settings.eventoId()).toBe('evento-real');
  });

  it('sin evento elegido no hay nada que descartar', async () => {
    await conEventos(['evento-real']);

    expect(settings.eventoId()).toBeNull();
  });
});

/** El selector de arriba tiene que mostrar los eventos que el equipo prepara sin publicar. */
describe('EventosStore · con sesión en la consola', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    sessionStorage.setItem('renaser.sesion', 'Basic cHVlcnRhOng=');
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  async function cargar(): Promise<EventosStore> {
    const store = TestBed.inject(EventosStore);
    store.eventos.value();
    TestBed.tick();
    return store;
  }

  const listo = async () => {
    await new Promise((r) => setTimeout(r, 0));
    TestBed.tick();
  };

  it('lee la lista de gestión, con los no publicados marcados', async () => {
    const store = await cargar();
    http.expectOne('/api/admin/eventos').flush([
      { id: 'a', nombre: 'Mié 30', publicado: false },
      { id: 'b', nombre: 'Sáb 26', publicado: true },
    ]);
    await listo();

    expect(store.eventos.value()).toEqual([
      { id: 'a', nombre: 'Mié 30 · sin publicar' },
      { id: 'b', nombre: 'Sáb 26' },
    ]);
    http.expectNone('/api/eventos');
  });

  it('si la gestión no está, vuelve a la lista pública', async () => {
    const store = await cargar();
    http.expectOne('/api/admin/eventos').flush(null, { status: 404, statusText: 'Not Found' });
    await listo();
    http.expectOne('/api/eventos').flush([{ id: 'b', nombre: 'Sáb 26' }]);
    await listo();

    expect(store.eventos.value()).toEqual([{ id: 'b', nombre: 'Sáb 26' }]);
  });
});
