/// <reference types="node" />
import { existsSync, readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { App } from './app';
import type { ConversacionBandejaApi } from './core/conversaciones/bandeja-api';
import { CLAVE_APARIENCIA } from './core/apariencia/apariencia';
import { Sesion } from './core/auth/sesion';
import { AtencionPendiente } from './core/conversaciones/atencion-pendiente';
import { MenuCrm } from './features/conversations/menu-crm';
import { InformesNuevos } from './core/coach/informes-nuevos';
import { AnalisisHabilitado } from './core/analisis-contenido/analisis-habilitado';
import { CapturasPendientes } from './core/pagos/capturas-pendientes';
import { EventosStore } from './core/eventos/eventos-store';
import { PanelCanales } from './core/panel/panel.service';
import { SettingsStore } from './core/settings/settings-store';

@Component({ template: '' })
class Vacia {}

const CANALES_FAKE: PanelCanales = {
  canales: [
    { canal: 'WHATSAPP', estado: 'PRUEBA' },
    { canal: 'FACEBOOK', estado: 'PROXIMAMENTE' },
    { canal: 'INSTAGRAM', estado: 'PROXIMAMENTE' },
    { canal: 'TIKTOK', estado: 'PROXIMAMENTE' },
    { canal: 'LLAMADAS', estado: 'PROXIMAMENTE' },
  ],
};

describe('App · armazón rediseñado (specs/004, T012 y T013)', () => {
  let f: ComponentFixture<App>;
  let backend: HttpTestingController;
  const activa = signal(true);
  const pendientes = signal(0);
  const items = signal<ConversacionBandejaApi[]>([]);
  const sinConexion = signal(false);
  const listoBot = signal(true);
  const analisisEncendido = signal(false);
  const consultar = vi.fn();
  const salir = vi.fn();

  beforeEach(() => {
    localStorage.clear();
    activa.set(true);
    pendientes.set(0);
    items.set([]);
    sinConexion.set(false);
    listoBot.set(true);
    analisisEncendido.set(false);
    consultar.mockClear();
    salir.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'escaner', component: Vacia, data: { fullscreen: true } },
          { path: 'conversaciones', component: Vacia, data: { plano: true, inmersivo: true } },
          { path: '**', component: Vacia },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: Sesion, useValue: { activa, salir } },
        {
          provide: AtencionPendiente,
          useValue: { total: pendientes, items, sinConexion, listo: listoBot, consultar, iniciar: () => undefined },
        },
        { provide: CapturasPendientes, useValue: { total: signal(0), iniciar: () => undefined } },
        { provide: InformesNuevos, useValue: { total: signal(0), consultar: async () => undefined } },
        { provide: AnalisisHabilitado, useValue: { habilitado: analisisEncendido, consultar: async () => undefined } },
        { provide: EventosStore, useValue: { eventos: { hasValue: () => false, value: () => [] } } },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.verify();
    // Una prueba pone el nombre de quien opera y SettingsStore lo guarda en localStorage. Sin esta
    // limpieza el nombre se quedaba para el siguiente archivo del mismo hilo, y una pantalla que lo
    // lee (Oportunidades manda `autor`) fallaba según el orden en que corrían las pruebas.
    localStorage.clear();
  });

  const raiz = () => f.nativeElement as HTMLElement;
  const lateral = () => raiz().querySelector('.lateral') as HTMLElement | null;
  /** Sin zone.js, whenStable() espera también a las peticiones abiertas: solo se usa tras responderlas. */
  const listo = async () => {
    await new Promise((r) => setTimeout(r, 0));
    await f.whenStable();
    f.detectChanges();
  };
  /** Un paso sin esperar a las peticiones: corre los efectos (el del recurso de canales) y pinta. */
  const paso = async () => {
    TestBed.tick();
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
  };

  async function montar(url = '/inicio'): Promise<void> {
    f = TestBed.createComponent(App);
    f.detectChanges();
    await TestBed.inject(Router).navigateByUrl(url);
    await paso();
  }

  /** El lateral pregunta por los canales y por el estado del bot nuevo (spec 011). */
  async function responderCanales(cuerpo: PanelCanales | null = CANALES_FAKE, bot: object = { disponible: true, botPausado: false }): Promise<void> {
    const pedido = backend.expectOne('/api/admin/panel/canales');
    if (cuerpo) pedido.flush(cuerpo);
    else pedido.flush('caído', { status: 503, statusText: 'Service Unavailable' });
    backend.expectOne('/api/bandeja/estado').flush(bot);
    await listo();
  }

  it('muestra la marca con su subtítulo y los grupos en el orden del trabajo de una campaña', async () => {
    await montar();
    await responderCanales();
    expect(lateral()!.querySelector('.marca-sub')?.textContent).toBe('CRM de eventos');
    const titulos = [...lateral()!.querySelectorAll('.menu .grupo-titulo')].map((t) => t.textContent?.trim());
    expect(titulos).toEqual(['Campaña', 'Personas', 'Puerta', 'Resultados', 'Próximamente']);
  });

  it('«Análisis de contenido» aparece junto a «Redes sociales» solo con el módulo encendido (spec 050)', async () => {
    await montar();
    await responderCanales();
    const etiquetas = () => [...lateral()!.querySelectorAll('.menu a')].map((a) => a.textContent?.trim());
    expect(etiquetas()).not.toContain('Análisis de contenido');

    analisisEncendido.set(true);
    await listo();
    const lista = etiquetas();
    expect(lista[lista.indexOf('Redes sociales') + 1]).toBe('Análisis de contenido');
  });

  it('marca como activo el ítem de la ruta abierta, también en sus subrutas', async () => {
    await montar('/eventos/e1/tablero');
    await responderCanales();
    const activos = [...lateral()!.querySelectorAll('a.activo')].map((a) => a.textContent?.trim());
    expect(activos).toEqual(['Marcas']);
    expect(lateral()!.querySelector('a.activo')?.getAttribute('aria-current')).toBe('page');
  });

  it('el contador de Conversaciones sigue a las que esperan a una persona, sin recargar, y con 0 no se pinta', async () => {
    await montar();
    await responderCanales();
    const conversaciones = () => [...lateral()!.querySelectorAll('a')].find((a) => a.textContent?.includes('Conversaciones'))!;
    expect(conversaciones().querySelector('.cont')).toBeNull();

    pendientes.set(3);
    await listo();
    const cont = conversaciones().querySelector('.cont')!;
    expect(cont.textContent?.trim()).toBe('3');
    expect(cont.classList).toContain('urgente');
    expect(cont.getAttribute('aria-label')).toBe('3 necesitan a una persona');
  });

  it('los «Próximamente» son botones sin enlace que no navegan', async () => {
    await montar();
    await responderCanales();
    const proximos = [...lateral()!.querySelectorAll('.proximos button')] as HTMLButtonElement[];
    expect(proximos.map((b) => b.textContent?.trim())).toEqual([
      'Llamadas',
      'Tickets',
      'Gestión de equipo',
    ]);
    expect(lateral()!.querySelectorAll('.proximos a')).toHaveLength(0);
    for (const b of proximos) expect(b.getAttribute('aria-disabled')).toBe('true');

    proximos[0].click();
    await listo();
    expect(TestBed.inject(Router).url).toBe('/inicio');
  });

  it('«Canales conectados» muestra el estado real de WhatsApp y el resto como «Próximamente»', async () => {
    await montar();
    await responderCanales();
    const filas = [...lateral()!.querySelectorAll('.canal')] as HTMLElement[];
    expect(filas.map((c) => [c.querySelector('.texto')?.textContent, c.querySelector('.estado-texto')?.textContent])).toEqual([
      ['WhatsApp', 'En prueba'],
      ['Facebook', 'Próximamente'],
      ['Instagram', 'Próximamente'],
      ['TikTok', 'Próximamente'],
      ['Llamadas', 'Próximamente'],
    ]);
    expect(filas[0].dataset['estado']).toBe('PRUEBA');
    expect(filas[0].querySelector('.punto')).not.toBeNull();
    expect(filas[1].querySelector('.punto')).toBeNull();
  });

  it('si el estado no llega, WhatsApp queda «Sin comprobar»: nunca se da por conectado', async () => {
    await montar();
    await responderCanales(null);
    const whatsapp = lateral()!.querySelector('.canal') as HTMLElement;
    expect(whatsapp.textContent).toContain('Sin comprobar');
    expect(whatsapp.dataset['estado']).toBe('DESCONOCIDO');
  });

  it('sin sesión o en una pantalla completa no pregunta por los canales', async () => {
    activa.set(false);
    await montar();
    backend.expectNone('/api/admin/panel/canales');
    backend.expectNone('/api/bandeja/estado');

    await TestBed.inject(Router).navigateByUrl('/escaner');
    activa.set(true);
    await paso();
    expect(lateral()).toBeNull();
    backend.expectNone('/api/admin/panel/canales');
    backend.expectNone('/api/bandeja/estado');
  });

  it('en Conversaciones el menú se guarda, con «Salir» dentro, sin las barras ni cambiar lo guardado', async () => {
    await montar('/conversaciones');
    await responderCanales();
    const consola = () => raiz().querySelector('.consola')!.classList;
    expect(consola()).toContain('inmersiva');
    expect(consola()).not.toContain('colapsada'); // abierto enseña el nombre de cada sección, no solo iconos
    expect(raiz().querySelector('.barra')).toBeNull();
    expect(raiz().querySelector('app-menu-movil')).toBeNull();
    expect(lateral()!.hasAttribute('inert')).toBe(true);
    expect(lateral()!.querySelector('button.colapsar')).toBeNull();
    expect(lateral()!.querySelector('button.salir')?.textContent?.trim()).toBe('Salir');
    await TestBed.inject(Router).navigateByUrl('/asistentes');
    await listo();
    expect(consola()).not.toContain('inmersiva');
    expect(lateral()!.hasAttribute('inert')).toBe(false);
    expect(raiz().querySelector('.barra')).not.toBeNull();
    expect(raiz().querySelector('.velo')).toBeNull();
  });

  it('desde Conversaciones, «Menú del CRM» abre el menú encima; Escape, el velo o elegir una sección lo cierran', async () => {
    await montar('/conversaciones');
    await responderCanales();
    const menu = TestBed.inject(MenuCrm);
    const area = () => raiz().querySelector('.area')!;
    menu.abrir();
    await listo();
    expect(lateral()!.hasAttribute('inert')).toBe(false);
    expect(area().hasAttribute('inert')).toBe(true); // lo de atrás no se toca ni recibe el foco
    lateral()!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await listo();
    expect(menu.abierto()).toBe(false);
    expect(lateral()!.hasAttribute('inert')).toBe(true);
    expect(area().hasAttribute('inert')).toBe(false);

    menu.abrir();
    await listo();
    (raiz().querySelector('.velo') as HTMLElement).click();
    await listo();
    expect(menu.abierto()).toBe(false);

    menu.abrir();
    await listo();
    [...lateral()!.querySelectorAll('a')].find((a) => a.textContent?.includes('Contactos'))!.click();
    await listo();
    expect(menu.abierto()).toBe(false);
    expect(TestBed.inject(Router).url).toBe('/contactos');
  });

  it('se pliega a iconos y lo recuerda en el navegador', async () => {
    await montar();
    await responderCanales();
    const plegar = lateral()!.querySelector('button.colapsar') as HTMLButtonElement;
    plegar.click();
    await listo();
    expect(raiz().querySelector('.consola')?.classList).toContain('colapsada');
    expect(plegar.getAttribute('aria-pressed')).toBe('true');
    expect(JSON.parse(localStorage.getItem(CLAVE_APARIENCIA)!).lateralColapsado).toBe(true);
  });

  // ---- Barra superior (T013)

  const barra = () => raiz().querySelector('.barra') as HTMLElement;
  /** Los desplegables viven en el overlay del CDK, fuera del componente. */
  const desplegable = () => [...document.querySelectorAll('.desplegable')].pop() as HTMLElement | undefined;

  it('lleva el botón del menú, las migas, el buscador, el evento, la campana y el usuario', async () => {
    await montar('/asistentes');
    await responderCanales();
    expect(barra().querySelector('.plegar')).not.toBeNull();
    const migas = [...barra().querySelectorAll('.migas span:not(.sep)')].map((m) => m.textContent);
    expect(migas).toEqual(['Personas', 'Asistentes']);
    expect((barra().querySelector('#buscador') as HTMLInputElement).placeholder).toBe('Buscar por nombre, teléfono, correo…');
    expect(barra().querySelector('select')?.textContent).toContain('Todos los eventos');
    expect(barra().querySelector('.campana')).not.toBeNull();
    expect(barra().querySelector('.usuario')).not.toBeNull();
    // «Salir» ya no está a la vista: va en el menú del usuario.
    expect(barra().textContent).not.toContain('Salir');
  });

  it('el botón del menú de la barra pliega el lateral igual que el del pie', async () => {
    await montar();
    await responderCanales();
    const boton = barra().querySelector('.plegar') as HTMLButtonElement;
    expect(boton.getAttribute('aria-label')).toBe('Plegar el menú a iconos');
    boton.click();
    await listo();
    expect(raiz().querySelector('.consola')?.classList).toContain('colapsada');
    expect(boton.getAttribute('aria-label')).toBe('Desplegar el menú');
  });

  it('el buscador lleva a Contactos con lo escrito; vacío no hace nada', async () => {
    await montar();
    await responderCanales();
    const router = TestBed.inject(Router);
    const campo = barra().querySelector('#buscador') as HTMLInputElement;

    campo.value = '   ';
    campo.form!.dispatchEvent(new Event('submit', { cancelable: true }));
    await listo();
    expect(router.url).toBe('/inicio');

    campo.value = ' Ana Torres ';
    campo.form!.dispatchEvent(new Event('submit', { cancelable: true }));
    await listo();
    expect(router.url).toBe('/contactos?q=Ana%20Torres');
  });

  it('Ctrl+K y ⌘K llevan al buscador', async () => {
    await montar();
    await responderCanales();
    const ctrl = new KeyboardEvent('keydown', { key: 'k', ctrlKey: true, cancelable: true });
    document.dispatchEvent(ctrl);
    expect(document.activeElement?.id).toBe('buscador');
    expect(ctrl.defaultPrevented).toBe(true);

    (document.activeElement as HTMLElement).blur();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'K', metaKey: true, cancelable: true }));
    expect(document.activeElement?.id).toBe('buscador');

    (document.activeElement as HTMLElement).blur();
    const sola = new KeyboardEvent('keydown', { key: 'k', cancelable: true });
    document.dispatchEvent(sola);
    expect(sola.defaultPrevented).toBe(false);
  });

  it('«Canales conectados» dice «Bot pausado» si el bot nuevo está pausado', async () => {
    await montar();
    await responderCanales(CANALES_FAKE, { disponible: true, botPausado: true });
    const whatsapp = lateral()!.querySelector('.canal') as HTMLElement;
    expect(whatsapp.querySelector('.estado-texto')?.textContent).toBe('Bot pausado');
    expect(whatsapp.dataset['bot']).toBe('pausado');
    const facebook = lateral()!.querySelectorAll('.canal')[1] as HTMLElement;
    expect(facebook.dataset['bot']).toBeUndefined();
  });

  const conversacion = (id: string, extra: Partial<ConversacionBandejaApi> = {}): ConversacionBandejaApi => ({
    conversation_id: id, interlocutor: '51999888777', state: 'PENDIENTE_HUMANO', revision: 1, pending: true,
    last_activity: new Date(Date.now() - 2 * 60_000).toISOString(), contacto: null, ...extra,
  });

  it('la campana cuenta las que esperan y, al abrirla, lista las del bot nuevo con su enlace a «Bandeja»', async () => {
    pendientes.set(2);
    items.set([
      conversacion('c1', { contacto: { id: 'k1', nombre: 'Ana Torres' }, last_activity: new Date(Date.now() - 40 * 60_000).toISOString() }),
      conversacion('c2', { interlocutor: '51999000222' }),
    ]);
    await montar();
    await responderCanales();
    const campana = barra().querySelector('.campana') as HTMLButtonElement;
    expect(campana.getAttribute('aria-label')).toBe('Avisos: 2 necesitan a una persona');
    expect(campana.querySelector('.cont')?.textContent?.trim()).toBe('2');

    campana.click();
    await listo();
    // Al abrirla pregunta otra vez, pero la lista ya está: no hay «Cargando…».
    expect(consultar).toHaveBeenCalled();
    const avisos = [...desplegable()!.querySelectorAll('a.aviso')] as HTMLAnchorElement[];
    expect(avisos.map((a) => a.querySelector('.aviso-nombre')?.textContent)).toEqual(['Ana Torres', '+51 999 000 222']);
    expect(avisos[0].querySelector('.aviso-detalle')?.textContent).toContain('Espera hace 40 min');
    expect(avisos[0].querySelector('.aviso-detalle')?.classList).toContain('demorada');
    expect(avisos[1].querySelector('.aviso-detalle')?.textContent).toContain('Pidió una persona · hace 2 min');
    expect(avisos[0].getAttribute('href')).toBe('/conversaciones?pestana=bandeja&id=c1&tel=51999888777');
    expect(desplegable()!.querySelector('.franja-campana')?.textContent).toContain('1 con más de 15 min esperando');
    expect(desplegable()!.querySelector('a.ver-todo')?.getAttribute('href')).toBe('/conversaciones?vista=esperan');
  });

  it('la campana avisa fuera del horario de atención (hora de Lima) y cuántas más hay', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-10-11T15:00:00Z')); // domingo, 10:00 en Lima
    try {
      pendientes.set(12);
      items.set([conversacion('c1')]);
      await montar();
      await responderCanales();
      (barra().querySelector('.campana') as HTMLButtonElement).click();
      await listo();
      expect(desplegable()!.querySelector('.franja-campana')?.textContent)
        .toContain('Fuera del horario de atención (08:00–20:00, hora de Lima)');
      expect(desplegable()!.textContent).toContain('Y 11 más en Conversaciones.');
    } finally {
      vi.useRealTimers();
    }
  });

  it('la campana sin nadie esperando lo dice, y si el bot no contesta lo avisa sin inventar la lista', async () => {
    await montar();
    await responderCanales();
    const campana = barra().querySelector('.campana') as HTMLButtonElement;
    expect(campana.getAttribute('aria-label')).toBe('Avisos');
    expect(campana.querySelector('.cont')).toBeNull();

    campana.click();
    await listo();
    expect(desplegable()!.textContent).toContain('Nadie espera a una persona ahora mismo.');

    campana.click();
    await listo();
    listoBot.set(false);
    sinConexion.set(true);
    campana.click();
    await listo();
    expect(desplegable()!.textContent).toContain('No pudimos preguntar al bot.');
    expect(desplegable()!.querySelectorAll('a.aviso')).toHaveLength(0);
  });

  it('el usuario sale con el nombre de Ajustes, sin inventar uno, y su menú lleva Ajustes y Salir', async () => {
    await montar();
    await responderCanales();
    const usuario = () => barra().querySelector('.usuario') as HTMLButtonElement;
    expect(usuario().querySelector('.usuario-nombre')?.textContent).toBe('Sin nombre');
    expect(usuario().getAttribute('title')).toBe('Pon tu nombre en Ajustes');

    TestBed.inject(SettingsStore).staffUsuario.set('  Ana Torres ');
    await listo();
    expect(usuario().querySelector('.usuario-nombre')?.textContent).toBe('Ana Torres');
    expect(usuario().querySelector('app-avatar')?.textContent?.trim()).toBe('AT');

    usuario().click();
    await listo();
    const opciones = [...desplegable()!.querySelectorAll('[role="menuitem"]')] as HTMLElement[];
    expect(opciones.map((o) => o.textContent?.trim())).toEqual(['Ajustes', 'Salir']);
    expect(opciones[0].getAttribute('href')).toBe('/ajustes');
    opciones[1].click();
    expect(salir).toHaveBeenCalledOnce();
  });

  it('sin sesión no hay campana ni usuario', async () => {
    activa.set(false);
    await montar();
    expect(barra().querySelector('.campana')).toBeNull();
    expect(barra().querySelector('.usuario')).toBeNull();
  });
});

/**
 * Reglas de interacción de la spec 011 (research R13, criterios de Emil Kowalski) en los estilos
 * globales: se leen de styles.scss, como hace la prueba de contraste, para que nadie las pierda
 * sin darse cuenta al tocar un botón.
 */
describe('Interacción de la consola (specs/011, R13)', () => {
  function leerEstilos(): string {
    const candidatos = [resolve(process.cwd(), 'src/styles.scss'), resolve(process.cwd(), 'crm-ui/src/styles.scss')];
    const ruta = candidatos.find((c) => existsSync(c));
    if (!ruta) throw new Error(`No encuentro styles.scss desde ${process.cwd()}`);
    return readFileSync(ruta, 'utf8').replace(/\/\*[\s\S]*?\*\//g, '');
  }
  const css = leerEstilos();

  /** El cuerpo de la primera regla `@media <condicion> { … }`, con sus llaves anidadas. */
  function media(condicion: string): string {
    const inicio = css.indexOf(`@media ${condicion}`);
    if (inicio < 0) throw new Error(`Falta @media ${condicion}`);
    let profundidad = 0;
    for (let i = css.indexOf('{', inicio); i < css.length; i++) {
      if (css[i] === '{') profundidad++;
      if (css[i] === '}' && --profundidad === 0) return css.slice(inicio, i + 1);
    }
    throw new Error('Llaves sin cerrar');
  }

  it('define las curvas y duraciones de la consola, sin ease-in', () => {
    expect(css).toContain('--ease-out: cubic-bezier(0.23, 1, 0.32, 1);');
    expect(css).toContain('--ease-in-out: cubic-bezier(0.77, 0, 0.175, 1);');
    expect(css).toContain('--dur-rapida: 120ms;');
    expect(css).toContain('--dur-media: 200ms;');
    expect(css).not.toMatch(/\bease-in[^-]/);
    expect(css).not.toContain('transition: all');
  });

  it('los botones y las filas que se pulsan se hunden a 0.97, y nada aparece desde scale(0)', () => {
    expect(css).toMatch(/\.fila-clicable\):active\s*\{\s*transform: scale\(0\.97\);/);
    expect(css).not.toContain('scale(0.98)');
    expect(css).not.toMatch(/scale\(0\)/);
  });

  it('el realce al pasar el puntero solo existe con ratón', () => {
    const fuera = css.replace(/@media \(hover: hover\) and \(pointer: fine\)\s*\{(?:[^{}]|\{[^{}]*\})*\}/g, '');
    expect(fuera).not.toMatch(/button[^{,]*:hover/);
    expect(fuera).not.toMatch(/tbody tr:hover/);
    expect(css).toMatch(/@media \(hover: hover\) and \(pointer: fine\) \{\s*button:hover:not\(:disabled\)/);
  });

  it('con «reducir movimiento» se quita el movimiento pero se conservan opacidad y color', () => {
    const reducir = media('(prefers-reduced-motion: reduce)');
    expect(reducir).toMatch(/transition-property: opacity, color, background-color/);
    expect(reducir).not.toContain('transition-duration: 0.01ms');
    expect(reducir).toMatch(/:active\s*\{\s*transform: none !important;/);
  });
});
