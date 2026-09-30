import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';
import { MenuBot, RespuestaBot } from '../../core/bot/respuestas-bot';
import { BotPage, cambiarEn, mover } from './bot-page';

const MENU: MenuBot = {
  saludo: '¡Hola{nombre}! 👋 Soy el asistente de RENASER. ¿En qué te ayudo?',
  opciones: [
    { titulo: '📅 Próximos eventos', accion: 'PROXIMOS_EVENTOS', destino: null },
    { titulo: '📍 Ubicación', accion: 'UBICACION', destino: null },
    { titulo: '🙋 Hablar con alguien', accion: 'HABLAR_CON_PERSONA', destino: null },
  ],
  porDefecto: true,
};

const PRECIOS: RespuestaBot = {
  id: 'r1', eventoId: null, titulo: 'Precios', disparadores: ['precio', 'cuánto cuesta'],
  texto: 'La entrada es libre.', botones: [], activo: true, orden: 0,
};

describe('BotPage', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<BotPage>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  const texto = () => (f.nativeElement as HTMLElement).textContent ?? '';
  const boton = (etiqueta: string) =>
    [...(f.nativeElement as HTMLElement).querySelectorAll('button')].find((b) => b.textContent?.trim() === etiqueta)!;
  const escribir = (el: HTMLInputElement | HTMLTextAreaElement, valor: string) => {
    el.value = valor;
    el.dispatchEvent(new Event('input'));
  };
  const listo = async () => {
    await new Promise((r) => setTimeout(r, 0));
    await f.whenStable();
    f.detectChanges();
  };

  async function cargada(): Promise<void> {
    f = TestBed.createComponent(BotPage);
    f.detectChanges();
    http.expectOne('/api/admin/bot/estado').flush({ activo: true, cambiadoPor: null, cambiadoEn: null });
    http.expectOne('/api/admin/bot/menu').flush(MENU);
    http.expectOne('/api/admin/bot/respuestas').flush([PRECIOS]);
    await listo();
    http.expectOne('/api/admin/eventos').flush([]);
    await listo();
  }

  it('enseña el menú como lo verá la persona y las respuestas generales', async () => {
    await cargada();

    expect(texto()).toContain('¡Hola Ana! 👋 Soy el asistente de RENASER.');
    expect(texto()).toContain('🙋 Hablar con alguien');
    expect(texto()).toContain('El que trae el CRM');
    expect(texto()).toContain('Precios');
    expect(texto()).toContain('cuánto cuesta');
    http.verify();
  });

  it('crea una respuesta con lo escrito y la añade a la lista', async () => {
    await cargada();
    boton('+ Nueva respuesta').click();
    f.detectChanges();

    const el = f.nativeElement as HTMLElement;
    escribir(el.querySelector('.editor input')!, 'Horario');
    escribir(el.querySelector<HTMLInputElement>('#palabra')!, 'hora, a qué hora');
    escribir(el.querySelector('.editor textarea')!, 'Empezamos a las 7 pm.');
    f.detectChanges();
    expect(el.querySelectorAll('.editor .chip').length).toBe(1); // «hora» ya es chip; «a qué hora» sigue escribiéndose
    boton('Crear respuesta').click();

    const req = http.expectOne({ method: 'POST', url: '/api/admin/bot/respuestas' });
    expect(req.request.body).toEqual({
      eventoId: null, titulo: 'Horario', disparadores: ['hora', 'a qué hora'],
      texto: 'Empezamos a las 7 pm.', botones: [], activo: true,
    });
    req.flush({ ...PRECIOS, id: 'r2', titulo: 'Horario', disparadores: ['hora', 'a qué hora'], orden: 1 });
    await listo();

    expect(texto()).toContain('«Horario» creada');
    expect(el.querySelector('.editor')).toBeNull();
    http.verify();
  });

  it('no guarda si falta algo: lo dice en la pantalla y no llama al servidor', async () => {
    await cargada();
    boton('+ Nueva respuesta').click();
    f.detectChanges();
    boton('Crear respuesta').click();
    f.detectChanges();

    expect(texto()).toContain('Ponle un título');
    http.expectNone((r) => r.method === 'POST');
    http.verify();
  });

  it('borrar pide confirmación en la misma fila antes de llamar al servidor', async () => {
    await cargada();
    boton('Borrar').click();
    f.detectChanges();
    http.expectNone((r) => r.method === 'DELETE');
    expect(texto()).toContain('¿Borrar «Precios»?');

    boton('Sí, borrar').click();
    http.expectOne({ method: 'DELETE', url: '/api/admin/bot/respuestas/r1' }).flush(null);
    await listo();

    expect(texto()).toContain('«Precios» borrada.');
    expect(texto()).toContain('Todavía no hay respuestas aquí.');
    http.verify();
  });
});

describe('BotPage · ruta de una campaña', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<BotPage>;
  const listo = async () => {
    await new Promise((r) => setTimeout(r, 0));
    await f.whenStable();
    f.detectChanges();
  };
  const boton = (etiqueta: string) =>
    [...(f.nativeElement as HTMLElement).querySelectorAll('button')].find((b) => b.textContent?.trim() === etiqueta)!;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({ evento: 'e1', campana: 'c1' }) } } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  it('abre /bot?evento&campana en la ruta de esa campaña y crea respuestas con su campanaId', async () => {
    f = TestBed.createComponent(BotPage);
    f.detectChanges();
    http.expectOne('/api/admin/bot/estado').flush({ activo: true, cambiadoPor: null, cambiadoEn: null });
    http.expectOne('/api/admin/bot/menu').flush(MENU);
    http.expectOne('/api/admin/bot/respuestas').flush([PRECIOS]);
    await listo();
    http.expectOne('/api/admin/eventos').flush([{ id: 'e1', nombre: 'RENASER WEEK' }]);
    await listo();
    http.expectOne((r) => r.url === '/api/admin/bot/respuestas' && r.params.get('eventoId') === 'e1').flush([]);
    await listo();
    http.expectOne('/api/admin/eventos/e1/campanas').flush([
      { id: 'c1', eventoId: 'e1', nombre: 'Riqueza · Mié 16', estado: 'ACTIVA', variantes: [] },
    ]);
    await listo();
    const ruta = http.expectOne((r) => r.url === '/api/admin/bot/respuestas' && r.params.get('campanaId') === 'c1');
    expect(ruta.request.params.has('eventoId')).toBe(false);
    ruta.flush([]);
    await listo();
    // FlujosEvento en modo campaña pregunta si la ruta está activa.
    http.expectOne('/api/admin/campanas/c1').flush({ id: 'c1', rutaActiva: false });
    await listo();

    const texto = (f.nativeElement as HTMLElement).textContent ?? '';
    expect(texto).toContain('Ruta de la campaña');
    expect(texto).toContain('Copiar la ruta del evento');
    expect(texto).toContain('Ruta activa');

    boton('+ Nueva respuesta').click();
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const escribir = (x: HTMLInputElement | HTMLTextAreaElement, v: string) => { x.value = v; x.dispatchEvent(new Event('input')); };
    escribir(el.querySelector('.editor input')!, 'Bienvenida Riqueza');
    escribir(el.querySelector<HTMLInputElement>('#palabra')!, 'hola');
    escribir(el.querySelector('.editor textarea')!, '¡Hola! Esto es Riqueza.');
    f.detectChanges();
    boton('Crear respuesta').click();
    const req = http.expectOne({ method: 'POST', url: '/api/admin/bot/respuestas' });
    expect(req.request.body.campanaId).toBe('c1');
    expect(req.request.body.eventoId).toBe('e1');
    req.flush({ ...PRECIOS, id: 'r9', eventoId: 'e1', campanaId: 'c1', titulo: 'Bienvenida Riqueza' });
    await listo();
    expect((f.nativeElement as HTMLElement).textContent).toContain('«Bienvenida Riqueza» creada');
    // Mientras llegaban las campañas se vio un instante la ruta del evento, que pregunta por su IA.
    http.match('/api/admin/bot/eventos/e1/respuesta-ia').forEach((r) => r.flush({ activo: false }));
    http.verify();
  });
});

describe('ayudas del formulario', () => {
  it('cambiar la acción a otra que no muestra respuesta quita el destino', () => {
    const botones = [{ titulo: 'Ver', accion: 'RESPUESTA' as const, destino: 'r1' }];
    expect(cambiarEn(botones, 0, 'accion', 'MENU')[0]).toEqual({ titulo: 'Ver', accion: 'MENU', destino: null });
    expect(cambiarEn(botones, 0, 'destino', '')[0].destino).toBeNull();
  });

  it('mover sube y baja sin salirse de la lista', () => {
    expect(mover(['a', 'b', 'c'], 1, -1)).toEqual(['b', 'a', 'c']);
    expect(mover(['a', 'b', 'c'], 2, 1)).toEqual(['a', 'b', 'c']);
  });
});
