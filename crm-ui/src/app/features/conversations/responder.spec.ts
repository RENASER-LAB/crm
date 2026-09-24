import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { EnvioConsola, HiloAbierto, Responder, motivoVentanaCerrada } from './responder';
import { CLAVE_RESPUESTAS_RAPIDAS } from './respuestas-rapidas';

const HILO: HiloAbierto = {
  id: 'c1',
  ventanaAbierta: true,
  ventanaExpiraEn: '2026-09-25T10:00:00Z',
  mensajes: [{ direccion: 'ENTRANTE', texto: '¿a qué hora abren?' }],
};

const respuesta = (cuerpo: unknown, status = 200) =>
  Promise.resolve(new Response(JSON.stringify(cuerpo), { status }));

describe('Responder · contestar desde la consola', () => {
  let f: ComponentFixture<Responder>;
  let fetchFalso: ReturnType<typeof vi.fn>;
  let emitidos: EnvioConsola[];

  const raiz = () => f.nativeElement as HTMLElement;
  const campo = () => raiz().querySelector<HTMLTextAreaElement>('textarea[aria-label="Respuesta"]')!;
  const escribir = (texto: string) => {
    campo().value = texto;
    campo().dispatchEvent(new Event('input'));
    f.detectChanges();
  };
  const tecla = (opciones: KeyboardEventInit) => {
    const e = new KeyboardEvent('keydown', { key: 'Enter', cancelable: true, ...opciones });
    campo().dispatchEvent(e);
    return e;
  };
  const listo = async () => {
    await f.whenStable();
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
  };

  beforeEach(() => {
    localStorage.removeItem(CLAVE_RESPUESTAS_RAPIDAS);
    fetchFalso = vi.fn(() => respuesta({ estado: 'ENVIADO', motivo: null }));
    vi.stubGlobal('fetch', fetchFalso);
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    f = TestBed.createComponent(Responder);
    f.componentRef.setInput('conversacion', HILO);
    emitidos = [];
    f.componentInstance.enviado.subscribe((e) => emitidos.push(e));
    f.detectChanges();
  });

  afterEach(() => {
    f.destroy();
    vi.unstubAllGlobals();
  });

  it('Enter envía el texto sin espacios de más y deja el cuadro libre', async () => {
    escribir('  Abrimos a las 9 😊  ');

    const e = tecla({});
    expect(e.defaultPrevented).toBe(true);
    f.detectChanges();
    expect(raiz().textContent).toContain('Enviando…');
    expect(campo().value).toBe('');

    await listo();
    expect(fetchFalso).toHaveBeenCalledTimes(1);
    const [url, opciones] = fetchFalso.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('/api/conversaciones/c1/mensajes');
    expect(opciones.method).toBe('POST');
    expect(JSON.parse(opciones.body as string)).toEqual({ texto: 'Abrimos a las 9 😊' });
    expect(emitidos).toEqual([{ estado: 'ENVIADO', motivo: null }]);
  });

  it('el «Enviando…» se va cuando el hilo recargado ya trae el mensaje', async () => {
    escribir('Abrimos a las 9');
    tecla({});
    await listo();
    expect(raiz().querySelector('.pendiente')).not.toBeNull();

    f.componentRef.setInput('conversacion', {
      ...HILO,
      mensajes: [...HILO.mensajes, { direccion: 'SALIENTE', texto: 'Abrimos a las 9' }],
    });
    f.detectChanges();
    expect(raiz().querySelector('.pendiente')).toBeNull();
  });

  it('Shift+Enter hace una nueva línea y no envía', async () => {
    escribir('Hola');

    const e = tecla({ shiftKey: true });
    await listo();

    expect(e.defaultPrevented).toBe(false);
    expect(fetchFalso).not.toHaveBeenCalled();
  });

  it('un cuadro vacío no envía nada', async () => {
    escribir('   ');
    tecla({});
    await listo();

    expect(fetchFalso).not.toHaveBeenCalled();
    expect(raiz().querySelector<HTMLButtonElement>('button.enviar')!.disabled).toBe(true);
  });

  it('con la ventana cerrada no se puede escribir y se explica por qué', async () => {
    f.componentRef.setInput('conversacion', { ...HILO, ventanaAbierta: false });
    f.detectChanges();

    expect(campo().disabled).toBe(true);
    expect(raiz().querySelector('.cerrada')!.textContent).toContain('Pasaron más de 24 h');
    await f.componentInstance.enviar();
    expect(fetchFalso).not.toHaveBeenCalled();
  });

  it('si el backend lo rechaza, se explica el motivo y el texto vuelve al cuadro', async () => {
    const motivo = 'Pasaron más de 24 h desde su último mensaje: por WhatsApp solo se le puede escribir con una plantilla aprobada.';
    fetchFalso.mockImplementation(() => respuesta({ estado: 'RECHAZADO', motivo }));
    escribir('¿Sigues ahí?');

    tecla({});
    await listo();

    expect(raiz().querySelector('[role="alert"]')!.textContent).toContain(motivo);
    expect(campo().value).toBe('¿Sigues ahí?');
    expect(raiz().querySelector('.pendiente')).toBeNull();
    expect(emitidos).toHaveLength(1); // el intento queda en el hilo: la lista lo recarga
  });

  it('sin conexión avisa con palabras de la consola y no pierde el texto', async () => {
    fetchFalso.mockImplementation(() => Promise.reject(new TypeError('Failed to fetch')));
    escribir('Hola');

    tecla({});
    await listo();

    expect(raiz().querySelector('[role="alert"]')!.textContent).toContain('Revisa tu conexión');
    expect(campo().value).toBe('Hola');
    expect(emitidos).toHaveLength(0);
  });

  it('cuenta los caracteres contra el máximo de WhatsApp', () => {
    escribir('Hola');
    expect(raiz().querySelector('.contador')!.textContent).toContain('4/4096');
  });

  it('una respuesta rápida se inserta en el cuadro', () => {
    raiz().querySelector<HTMLButtonElement>('button.rapido')!.click();
    f.detectChanges();

    const opcion = raiz().querySelector<HTMLButtonElement>('[role="menuitem"]')!;
    expect(opcion.textContent).toContain('Te llamo en 5 minutos');
    opcion.click();
    f.detectChanges();

    expect(campo().value).toBe('Te llamo en 5 minutos 📞');
    expect(raiz().querySelector('[role="menu"]')).toBeNull();
  });
});

describe('Responder · por qué no se puede escribir', () => {
  it('distingue a quien escribió hace más de 24 h de quien nunca escribió', () => {
    expect(motivoVentanaCerrada({ ventanaExpiraEn: '2026-09-20T10:00:00Z' })).toContain('Pasaron más de 24 h');
    expect(motivoVentanaCerrada({ ventanaExpiraEn: null })).toContain('todavía no nos ha escrito');
  });
});
