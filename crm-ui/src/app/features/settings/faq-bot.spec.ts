import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Faq, FaqApi } from '../../core/conocimiento/faq-api';
import { FaqBot, SONDEO_MS } from './faq-bot';
import { RecorridosApi } from '../../core/recorridos/recorridos-api';
import { SettingsPage } from './settings-page';

const FAQ: Faq = {
  id: '0199a5c4-1234-7abc-8def-0123456789ab', pregunta: '¿Dónde quedan?', palabras: ['dónde quedan', 'dirección'],
  respuesta: 'Av. Ejército 101, Arequipa.', revision: 1, retirada: false, aprobadaPor: 'consola', elBotLaConoce: true,
};

describe('FaqBot', () => {
  const api = { listar: vi.fn(), crear: vi.fn(), cambiar: vi.fn(), retirar: vi.fn() };
  let fixture: ComponentFixture<FaqBot>;
  let el: HTMLElement;

  async function montar() {
    TestBed.configureTestingModule({ providers: [{ provide: FaqApi, useValue: api }] });
    fixture = TestBed.createComponent(FaqBot);
    el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  const texto = () => el.textContent?.replace(/\s+/g, ' ') ?? '';
  const boton = (t: string) => [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === t) as HTMLButtonElement | undefined;
  const escribir = (selector: string, valor: string) => {
    const campo = el.querySelector<HTMLInputElement | HTMLTextAreaElement>(selector)!;
    campo.value = valor;
    campo.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };
  const listo = async () => {
    await fixture.whenStable();
    fixture.detectChanges();
  };

  beforeEach(() => {
    vi.resetAllMocks();
    api.listar.mockResolvedValue([FAQ, { ...FAQ, id: 'r1', pregunta: '¿Hay becas?', retirada: true }]);
  });

  afterEach(() => vi.useRealTimers());

  it('muestra lo que sabe el bot, si ya lo conoce, y esconde las retiradas', async () => {
    await montar();
    expect(texto()).toContain('¿Dónde quedan?');
    expect(texto()).toContain('Responde si le escriben: dónde quedan · dirección');
    expect(texto()).toContain('El bot ya la conoce');
    expect(texto()).not.toContain('¿Hay becas?');
    boton('Ver las retiradas (1)')!.click();
    fixture.detectChanges();
    expect(texto()).toContain('¿Hay becas?');
    expect(texto()).toContain('Retirada');
  });

  it('agrega una pregunta con su clave; repetir tras un corte usa la misma', async () => {
    await montar();
    boton('Agregar una pregunta')!.click();
    fixture.detectChanges();
    escribir('form input[type=text]', '¿Cómo pago?');
    escribir('form input[placeholder^="Ej.: dónde"]', 'pago, yape,  Yape , transferencia');
    escribir('form textarea', 'Por Yape al 999 888 777 o en el local.');
    expect(texto()).toContain('Van 3.');

    api.crear.mockRejectedValueOnce(new HttpErrorResponse({ status: 0 }));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await listo();
    const [cuerpo, clave] = api.crear.mock.calls[0]!;
    expect(cuerpo).toEqual({
      pregunta: '¿Cómo pago?', palabras: ['pago', 'yape', 'transferencia'], respuesta: 'Por Yape al 999 888 777 o en el local.', publico: 'GENERAL',
    });
    expect(clave).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-7/);
    expect(texto()).toContain('No sabemos si se guardó');

    api.crear.mockResolvedValueOnce({ ...FAQ, id: 'n1', pregunta: '¿Cómo pago?', elBotLaConoce: false });
    boton('Verificar')!.click();
    await listo();
    expect(api.crear.mock.calls[1]).toEqual([cuerpo, clave]);
    expect(texto()).toContain('Guardado. El bot la aprende en un minuto.');
    expect(texto()).toContain('El bot la aprende en un minuto');
    expect(el.querySelector('form')).toBeNull();
  });

  it('los errores salen junto a su campo y no borran lo escrito', async () => {
    await montar();
    boton('Agregar una pregunta')!.click();
    fixture.detectChanges();
    escribir('form input[type=text]', '¿Y?');
    api.crear.mockRejectedValueOnce(new HttpErrorResponse({
      status: 422, error: { detail: 'Revisa lo marcado: no se guardó nada.', campos: { pregunta: 'Escribe la pregunta como la diría alguien (al menos 5 letras).' } },
    }));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await listo();
    expect(el.querySelector('.error-campo')?.textContent).toContain('al menos 5 letras');
    expect(el.querySelector<HTMLInputElement>('form input[type=text]')!.value).toBe('¿Y?');
    expect(el.querySelector('form input[type=text]')!.getAttribute('aria-invalid')).toBe('true');
    // Al corregir, la marca se va.
    escribir('form input[type=text]', '¿Y si llego tarde?');
    expect(el.querySelector('.error-campo')).toBeNull();
  });

  it('si otra persona la cambió, muestra la suya y conserva el texto propio', async () => {
    await montar();
    boton('Cambiar')!.click();
    fixture.detectChanges();
    escribir('form textarea', 'Mi versión de la respuesta.');
    api.cambiar.mockRejectedValueOnce(new HttpErrorResponse({
      status: 409, error: { code: 'revision_obsoleta', detail: 'Otra persona cambió esta pregunta', actual: { ...FAQ, revision: 2, respuesta: 'La de la otra persona.' } },
    }));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await listo();
    expect(api.cambiar.mock.calls[0]![2]).toBe(1);
    expect(texto()).toContain('Otra persona la cambió mientras escribías');
    expect(el.querySelector<HTMLTextAreaElement>('form textarea')!.value).toBe('Mi versión de la respuesta.');
    // Guardar otra vez es a propósito: va con la revisión que ahora se ve.
    api.cambiar.mockResolvedValueOnce({ ...FAQ, revision: 3, respuesta: 'Mi versión de la respuesta.' });
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await listo();
    expect(api.cambiar.mock.calls[1]![2]).toBe(2);
    expect(texto()).toContain('Mi versión de la respuesta.');
  });

  it('retirar se confirma dentro de la página y la pasa a retiradas', async () => {
    const confirmar = vi.spyOn(window, 'confirm');
    await montar();
    boton('Retirar')!.click();
    fixture.detectChanges();
    expect(api.retirar).not.toHaveBeenCalled();
    expect(texto()).toContain('¿Retirar esta pregunta?');
    api.retirar.mockResolvedValueOnce(undefined);
    boton('Sí, retirar')!.click();
    await listo();
    expect(api.retirar).toHaveBeenCalledWith(FAQ.id);
    expect(confirmar).not.toHaveBeenCalled();
    expect(texto()).toContain('Ver las retiradas (2)');
    expect(texto()).toContain('El bot todavía no sabe nada general');
  });

  it('tras guardar mira cada 15 s hasta que el bot la conoce', async () => {
    vi.useFakeTimers();
    api.listar.mockResolvedValue([]);
    await montar();
    boton('Agregar una pregunta')!.click();
    fixture.detectChanges();
    escribir('form input[type=text]', '¿Atienden domingos?');
    escribir('form input[placeholder^="Ej.: dónde"]', 'domingo');
    escribir('form textarea', 'No, de lunes a sábado.');
    const nueva = { ...FAQ, id: 'n2', pregunta: '¿Atienden domingos?', elBotLaConoce: false };
    api.crear.mockResolvedValueOnce(nueva);
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await vi.advanceTimersByTimeAsync(0);
    expect(api.listar).toHaveBeenCalledTimes(1);

    api.listar.mockResolvedValue([{ ...nueva, elBotLaConoce: true }]);
    await vi.advanceTimersByTimeAsync(SONDEO_MS);
    fixture.detectChanges();
    expect(api.listar).toHaveBeenCalledTimes(2);
    expect(texto()).toContain('El bot ya la conoce');
    // Ya lo sabe todo: deja de mirar.
    await vi.advanceTimersByTimeAsync(SONDEO_MS * 3);
    expect(api.listar).toHaveBeenCalledTimes(2);
  });

  it('marca las de postulantes de EX con su etiqueta y las filtra (spec 014)', async () => {
    const tarda: Faq = { ...FAQ, id: 'p1', pregunta: '¿Cuánto tarda el proceso?', publico: 'POSTULANTES' };
    api.listar.mockResolvedValue([FAQ, tarda]);
    await montar();
    const filas = [...el.querySelectorAll('li.faq')];
    expect(filas).toHaveLength(2);
    expect(filas[1]!.textContent).toContain('Postulantes de EX');
    expect(filas[0]!.textContent).not.toContain('Postulantes de EX');
    expect(texto()).toContain('Todas 2');
    const filtro = [...el.querySelectorAll('button.chip')].find((b) => b.textContent?.includes('Postulantes'))!;
    expect(filtro.textContent?.replace(/\s+/g, ' ').trim()).toBe('Postulantes 1');
    (filtro as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(filtro.getAttribute('aria-pressed')).toBe('true');
    expect([...el.querySelectorAll('li.faq')].map((f) => f.querySelector('.pregunta')?.textContent)).toEqual(['¿Cuánto tarda el proceso?']);
    // Una nueva con el filtro puesto nace para postulantes.
    boton('Agregar una pregunta')!.click();
    fixture.detectChanges();
    expect(el.querySelector<HTMLInputElement>('input[name=publico-faq][value=POSTULANTES]')!.checked).toBe(true);
  });

  it('sin preguntas de postulantes no hay filtro', async () => {
    api.listar.mockResolvedValue([FAQ]);
    await montar();
    expect(el.querySelector('.filtros')).toBeNull();
  });

  it('«Para quién» se elige en el formulario y viaja al guardar; cambiar conserva el de la pregunta', async () => {
    const tarda: Faq = { ...FAQ, id: 'p1', pregunta: '¿Cuánto tarda el proceso?', publico: 'POSTULANTES' };
    api.listar.mockResolvedValue([tarda]);
    await montar();
    boton('Cambiar')!.click();
    fixture.detectChanges();
    expect(el.querySelector('legend')?.textContent).toBe('Para quién');
    const opciones = [...el.querySelectorAll<HTMLInputElement>('input[name=publico-faq]')];
    expect(opciones.map((o) => o.parentElement?.textContent?.trim())).toEqual(['Todos', 'Postulantes de EX']);
    expect(opciones[1]!.checked).toBe(true);
    opciones[0]!.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    api.cambiar.mockResolvedValueOnce({ ...tarda, revision: 2, publico: 'GENERAL' });
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await listo();
    expect(api.cambiar.mock.calls[0]![1]).toMatchObject({ publico: 'GENERAL' });
    expect(texto()).not.toContain('Postulantes de EX');
  });

  it('un error de «Para quién» sale junto al selector', async () => {
    await montar();
    boton('Agregar una pregunta')!.click();
    fixture.detectChanges();
    api.crear.mockRejectedValueOnce(new HttpErrorResponse({
      status: 422, error: { detail: 'Revisa lo marcado: no se guardó nada.', campos: { publico: 'Elige para quién es: «Todos» o «Postulantes de EX».' } },
    }));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    await listo();
    expect(el.querySelector('.para-quien .error-campo')?.textContent).toContain('Elige para quién es');
    el.querySelector<HTMLInputElement>('input[name=publico-faq][value=POSTULANTES]')!.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(el.querySelector('.para-quien .error-campo')).toBeNull();
  });

  it('si no carga, lo dice y deja reintentar', async () => {
    api.listar.mockRejectedValueOnce(new HttpErrorResponse({ status: 500 }));
    await montar();
    expect(texto()).toContain('No pudimos cargar lo que sabe el bot.');
    api.listar.mockResolvedValueOnce([FAQ]);
    boton('Reintentar')!.click();
    await listo();
    expect(texto()).toContain('¿Dónde quedan?');
  });
});

describe('SettingsPage', () => {
  it('pone «Lo que el bot sabe en general» en Ajustes', async () => {
    TestBed.configureTestingModule({
      providers: [
        { provide: FaqApi, useValue: { listar: vi.fn().mockResolvedValue([]) } },
        { provide: RecorridosApi, useValue: { calendario: vi.fn().mockResolvedValue({ hora_inicio: '08:00', hora_fin: '20:00', revision: 1, tope_comercial_dia: 1, tope_comercial_semana: 3, tope_transaccional_dia: 3, zona: 'America/Lima' }) } },
      ],
    });
    const f = TestBed.createComponent(SettingsPage);
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('h1')?.textContent).toBe('Ajustes');
    expect(el.querySelector('#t-faq')?.textContent).toBe('Lo que el bot sabe en general');
    expect(el.querySelector('app-faq-bot')).not.toBeNull();
    expect(el.querySelector('#t-calendario')?.textContent).toBe('Calendario de contacto');
    expect(el.querySelector('app-calendario-contacto')).not.toBeNull();
  });
});
