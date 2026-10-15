import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { campanaDePrueba } from '../../../core/campanas/campanas-prueba';
import { ConversacionBotCampana, RecorridoDefinicion } from '../../../core/recorridos/recorridos-api';
import { ConversacionBot, ESPERA_GUARDAR_MS, datosDeVista, lineaDeVersion, versionAnterior } from './conversacion-bot';

const BASE = '/api/admin/campanas/c1/recorrido';

function definicion(texto = 'Hola, gracias por escribir sobre {{evento}} el {{fecha}}.'): RecorridoDefinicion {
  return {
    tipo: 'GRATUITO', inicio: 'bienvenida',
    pasos: [
      {
        id: 'bienvenida', titulo: 'Bienvenida', estado: 'INTERES', mensaje: { texto },
        opciones: [
          { id: 'o1', texto: 'Quiero inscribirme', accion: { tipo: 'INSCRIBIR' } },
          { id: 'o2', texto: 'Más detalles', accion: { tipo: 'IR_A_PASO', paso: 'detalles' } },
        ],
      },
      { id: 'detalles', titulo: 'Detalles', estado: 'INTERES', mensaje: { texto: 'Es en {{lugar}}.' }, opciones: [] },
    ],
  };
}

function flujo(c: Partial<ConversacionBotCampana> = {}): ConversacionBotCampana {
  return { campanaId: 'c1', borradorRevision: 1, conteoPorEstado: [], versiones: [], borrador: definicion(), tipo: 'GRATUITO', versionVigente: null, ...c };
}

describe('ConversacionBot · utilidades', () => {
  it('la línea del historial: versión, día, quién y por qué', () => {
    expect(lineaDeVersion({ numero: 3, aprobadaEn: '2026-10-15T15:00:00Z', aprobadaPor: 'Ana', motivo: 'Más corto' })).toMatch(/^Versión 3 · 15 oct · Ana · Más corto$/);
    expect(lineaDeVersion({ numero: 1, aprobadaEn: '2026-10-15T15:00:00Z', aprobadaPor: 'Ana', motivo: null })).toBe('Versión 1 · 15 oct · Ana');
  });

  it('la versión anterior es la que sigue hacia atrás de la que usa el bot', () => {
    const v = (numero: number, vigente = false) => ({ numero, vigente, aprobadaEn: '', aprobadaPor: '', huella: '' });
    expect(versionAnterior([v(3, true), v(2), v(1)])?.numero).toBe(2);
    expect(versionAnterior([v(1, true)])).toBeNull();
    expect(versionAnterior([v(2), v(1)])).toBeNull();
  });

  it('llena la vista con los datos de la campaña', () => {
    const d = datosDeVista(campanaDePrueba({ precio: 50, acceso: 'PAGO' }));
    expect(d['lugar']).toContain('Hotel Libertador');
    expect(d['hora']).toBe('19:00');
    expect(d['precio']).toBe('S/ 50');
  });
});

describe('ConversacionBot', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<ConversacionBot>;
  let el: HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => {
    http.verify();
    vi.useRealTimers();
  });

  async function asentar() {
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  }

  async function montar(respuesta: ConversacionBotCampana, campana = campanaDePrueba()) {
    f = TestBed.createComponent(ConversacionBot);
    el = f.nativeElement as HTMLElement;
    f.componentRef.setInput('campana', campana);
    f.detectChanges();
    http.expectOne(`${BASE}/flujo`).flush(respuesta);
    await asentar();
  }

  const boton = (t: string) => [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === t)!;
  const texto = () => el.textContent?.replace(/\s+/g, ' ') ?? '';

  function escribir(selector: string, valor: string) {
    const c = el.querySelector<HTMLInputElement | HTMLTextAreaElement>(selector)!;
    c.value = valor;
    c.dispatchEvent(new Event('input'));
    f.detectChanges();
  }

  it('sin conversación propia dice que el bot responde como siempre y sugiere la plantilla según el acceso', async () => {
    await montar(flujo({ borrador: null, tipo: null, tipoSugerido: 'PAGADO' }));
    expect(texto()).toContain('el bot responde como siempre');
    expect(boton('Empezar con la plantilla de evento de pago').classList).toContain('primary');
    expect(boton('Empezar con la plantilla de evento gratuito').classList).not.toContain('primary');
  });

  it('empezar con la plantilla manda el tipo con su clave y muestra los pasos', async () => {
    await montar(flujo({ borrador: null, tipo: null, tipoSugerido: 'GRATUITO' }));
    boton('Empezar con la plantilla de evento gratuito').click();
    f.detectChanges();
    expect(boton('Creando…')).toBeTruthy();
    const r = http.expectOne({ method: 'POST', url: `${BASE}/plantilla` });
    expect(r.request.body).toEqual({ tipo: 'GRATUITO' });
    expect(r.request.headers.get('Idempotency-Key')).toBeTruthy();
    r.flush(flujo());
    await asentar();
    expect(texto()).toContain('1. Bienvenida');
    expect(texto()).toContain('2. Detalles');
  });

  it('cada paso: mensaje con contador, botones y «¿Qué hace?» en llano', async () => {
    await montar(flujo());
    expect(el.querySelector<HTMLTextAreaElement>('#msg-bienvenida')!.value).toContain('{{evento}}');
    expect(texto()).toMatch(/\d+ de 1024/);
    expect(texto()).toContain('¿Qué hace? Pide la inscripción');
    expect(texto()).toContain('¿Qué hace? Manda el mensaje «Detalles».');
    expect(texto()).not.toContain('Insertar precio');
  });

  it('en una de pago se puede insertar el precio y el enlace de pago', async () => {
    await montar(flujo({ borrador: { ...definicion(), tipo: 'PAGADO' }, tipo: 'PAGADO' }));
    expect(texto()).toContain('Insertar precio');
    expect(texto()).toContain('Insertar enlace de pago');
  });

  it('insertar un dato lo pone en el mensaje; escribir guarda el borrador solo, con «Guardando…» y «Guardado»', async () => {
    await montar(flujo());
    vi.useFakeTimers();
    boton('Insertar lugar').click();
    f.detectChanges();
    expect(el.querySelector<HTMLTextAreaElement>('#msg-bienvenida')!.value).toMatch(/\{\{lugar\}\}$/);
    expect(texto()).toContain('Cambios sin guardar…');
    vi.advanceTimersByTime(ESPERA_GUARDAR_MS + 1);
    vi.useRealTimers();
    f.detectChanges();
    expect(texto()).toContain('Guardando…');
    const r = http.expectOne({ method: 'PUT', url: `${BASE}/borrador` });
    expect(r.request.body.borradorRevision).toBe(1);
    expect(r.request.body.definicion.pasos[0].mensaje.texto).toContain('{{lugar}}');
    r.flush(flujo({ borradorRevision: 2 }));
    await asentar();
    expect(texto()).toContain('Guardado');
  });

  it('avisa al instante si el texto no cabe en WhatsApp o un botón no dice a dónde va', async () => {
    await montar(flujo());
    vi.useFakeTimers();
    escribir('#msg-bienvenida', 'x'.repeat(1030));
    expect(texto()).toContain('1030 de 1024');
    expect(texto()).toContain('El mensaje es muy largo para WhatsApp');
    vi.useRealTimers();
    vi.clearAllTimers();
  });

  it('muestra los avisos del servidor junto al paso', async () => {
    await montar(flujo({ avisos: [{ campo: 'mensaje', paso: 'detalles', mensaje: 'El precio que escribiste no es el de la campaña: S/ 50.' }] }));
    const paso = el.querySelector('[data-paso="detalles"]')!;
    expect(paso.textContent).toContain('no es el de la campaña');
  });

  it('agregar y quitar un botón; con 3 ya no cabe otro', async () => {
    await montar(flujo());
    vi.useFakeTimers();
    boton('+ Agregar un botón').click();
    f.detectChanges();
    expect(el.querySelectorAll('[data-paso="bienvenida"] .boton-fila')).toHaveLength(3);
    expect(texto()).toContain('WhatsApp admite hasta 3 botones');
    el.querySelector<HTMLButtonElement>('[data-paso="bienvenida"] button[aria-label^="Quitar el botón"]')!.click();
    f.detectChanges();
    expect(el.querySelectorAll('[data-paso="bienvenida"] .boton-fila')).toHaveLength(2);
    vi.useRealTimers();
    vi.clearAllTimers();
  });

  it('«Ver como en WhatsApp» cambia los datos por los de la campaña', async () => {
    await montar(flujo());
    boton('Ver como en WhatsApp').click();
    f.detectChanges();
    const wa = el.querySelector('.wa')!;
    expect(wa.textContent).toContain('Riqueza · Mié 16');
    expect(wa.textContent).toContain('Quiero inscribirme');
  });

  it('publicar pide confirmación en la página, guarda lo pendiente y dice qué versión quedó', async () => {
    await montar(flujo());
    boton('Publicar cambios').click();
    f.detectChanges();
    expect(texto()).toContain('Quien ya va a la mitad termina con la que empezó');
    escribir('.confirmar input', 'Textos más cortos');
    boton('Sí, publicar').click();
    f.detectChanges();
    expect(boton('Publicando…')).toBeTruthy();
    await new Promise((r) => setTimeout(r));
    const p = http.expectOne({ method: 'POST', url: `${BASE}/publicaciones` });
    expect(p.request.body).toEqual({ motivo: 'Textos más cortos' });
    p.flush({ numero: 1, vigente: true, aprobadaEn: '2026-10-15T15:00:00Z', aprobadaPor: 'Ana', huella: 'h' });
    await new Promise((r) => setTimeout(r));
    http.expectOne(`${BASE}/flujo`).flush(flujo({ borrador: null, versionVigente: 1, versiones: [{ numero: 1, vigente: true, aprobadaEn: '2026-10-15T15:00:00Z', aprobadaPor: 'Ana', huella: 'h', definicion: definicion() }] }));
    await asentar();
    expect(texto()).toContain('la versión 1 es la que usa el bot');
    expect(texto()).toContain('La que usa el bot');
    expect(boton('Publicar cambios').disabled).toBe(true);
  });

  it('si no está lista, el 422 enseña lo que falta en llano', async () => {
    await montar(flujo());
    boton('Publicar cambios').click();
    f.detectChanges();
    boton('Sí, publicar').click();
    await new Promise((r) => setTimeout(r));
    http.expectOne(`${BASE}/publicaciones`).flush(
      { detail: 'Falta', faltas: [{ campo: 'mensaje', paso: 'detalles', mensaje: 'Escribe el mensaje de «Detalles».' }] }, { status: 422, statusText: 'x' });
    await asentar();
    http.expectOne(`${BASE}/flujo`).flush(flujo());
    await asentar();
    expect(el.querySelector('.faltas')!.textContent).toContain('Escribe el mensaje de «Detalles».');
  });

  describe('con versiones publicadas', () => {
    const v = (numero: number, vigente: boolean) => ({
      numero, vigente, aprobadaEn: '2026-10-1' + numero + 'T15:00:00Z', aprobadaPor: 'Ana', huella: 'h' + numero, motivo: numero === 2 ? 'Cambié el saludo' : null,
      definicion: definicion('Versión ' + numero),
    });
    const conVersiones = () => flujo({ borrador: null, versionVigente: 2, versiones: [v(2, true), v(1, false)] });

    it('el historial dice versión, día, quién y motivo, y marca la que usa el bot', async () => {
      await montar(conVersiones());
      expect(texto()).toContain('Versión 2 · 12 oct · Ana · Cambié el saludo');
      expect(texto()).toContain('Versión 1 · 11 oct · Ana');
      expect(texto()).toContain('El bot usa la versión 2');
    });

    it('volver a la versión anterior pide motivo, confirma dentro de la página y no usa confirm()', async () => {
      const confirmar = vi.spyOn(window, 'confirm');
      await montar(conVersiones());
      boton('Volver a la versión anterior').click();
      f.detectChanges();
      expect(texto()).toContain('El bot volverá a usar la Versión 1');
      expect(boton('Sí, volver a esa').disabled).toBe(true);
      escribir('.confirmar input', 'Confundía a la gente');
      boton('Sí, volver a esa').click();
      const r = http.expectOne({ method: 'PUT', url: `${BASE}/vigente` });
      expect(r.request.body).toEqual({ version: 1, motivo: 'Confundía a la gente' });
      r.flush(flujo({ borrador: null, versionVigente: 1, versiones: [v(2, false), v(1, true)] }));
      await asentar();
      expect(texto()).toContain('el bot vuelve a usar la versión 1');
      expect(confirmar).not.toHaveBeenCalled();
    });

    it('«Que el bot responda como siempre» quita la conversación propia con su motivo', async () => {
      await montar(conVersiones());
      boton('Que el bot responda como siempre').click();
      f.detectChanges();
      escribir('.confirmar input', 'Prueba terminada');
      boton('Sí, que responda como siempre').click();
      const r = http.expectOne((x) => x.method === 'DELETE' && x.url === `${BASE}/vigente`);
      expect(r.request.params.get('motivo')).toBe('Prueba terminada');
      r.flush(null, { status: 204, statusText: 'No Content' });
      await asentar();
      http.expectOne(`${BASE}/flujo`).flush(flujo({ borrador: null, tipo: null, versiones: [] }));
      await asentar();
      expect(texto()).toContain('responde como siempre');
    });

    it('cuenta a las personas por etapa, sin afirmar pagos que no se confirmaron', async () => {
      await montar({ ...conVersiones(), conteoPorEstado: [{ estado: 'CHECKOUT', total: 4, abiertos: 3 }, { estado: 'PAGO_CONFIRMADO', total: 1, abiertos: 0 }] });
      expect(texto()).toContain('Hizo clic en pagar, sin pago aún4 personas · 3 en curso');
      expect(texto()).toContain('Pagó · confirmado por Hotmart1 persona');
    });
  });
});
