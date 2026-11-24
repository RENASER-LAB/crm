import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { RecorridoFlujo, contarPasos, enmascarar, esperaLlana, totalMinutos, unidadDe } from '../../../core/recorridos/flujos-api';
import { RecorridoPaso } from '../../../core/recorridos/recorridos-api';
import { Automatizaciones } from './automatizaciones';

const BASE = '/api/admin/campanas/c1/recorrido';
const PASOS: RecorridoPaso[] = [
  { id: 'bienvenida', titulo: 'Bienvenida', estado: 'INTERES', mensaje: { texto: 'Hola' }, opciones: [] },
  { id: 'detalles', titulo: 'Detalles', estado: 'INTERES', mensaje: { texto: 'Es en {{lugar}}' }, opciones: [] },
];

function flujo(c: Partial<RecorridoFlujo> = {}): RecorridoFlujo {
  return { id: 'flujo-1', nombre: 'Gracias', activo: false, disparador: { tipo: 'INSCRIPCION_CONFIRMADA' }, pasos: [], ...c };
}

describe('Flujos · reglas', () => {
  it('cuenta los pasos con los de cada rama y el camino más largo de esperas', () => {
    const pasos = [
      { tipo: 'ESPERAR' as const, minutos: 15 },
      { tipo: 'CONDICION' as const, condicion: 'RESPONDIO' as const,
        si: [{ tipo: 'ENVIAR_BIENVENIDA' as const }],
        no: [{ tipo: 'ESPERAR' as const, minutos: 1440 }, { tipo: 'ENVIAR_PLANTILLA' as const, plantilla: 'x' }] },
    ];
    expect(contarPasos(pasos)).toBe(5);
    expect(totalMinutos(pasos)).toBe(15 + 1440);
  });

  it('dice las esperas en minutos, horas o días y enmascara los teléfonos completos', () => {
    expect([15, 180, 1440, 4320].map(esperaLlana)).toEqual(['15 min', '3 h', '1 día', '3 días']);
    expect([15, 90, 180, 2880].map(unidadDe)).toEqual(['min', 'min', 'h', 'd']);
    expect(enmascarar('+51 987 654 321')).toBe('••••••321');
    expect(enmascarar('••• 321')).toBe('••• 321');
    expect(enmascarar(null)).toBe('—');
  });
});

describe('Automatizaciones', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<Automatizaciones>;
  let el: HTMLElement;
  let emitidos: RecorridoFlujo[][];

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    emitidos = [];
  });
  afterEach(() => {
    http.match('/api/admin/plantillas').forEach((r) => r.flush([]));
    http.verify();
  });

  async function asentar() {
    await f.whenStable();
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  }

  /** El padre guarda lo que emite la pantalla y se lo devuelve: aquí se hace igual. */
  function montar(flujos: RecorridoFlujo[], extra: Record<string, unknown> = {}) {
    f = TestBed.createComponent(Automatizaciones);
    el = f.nativeElement as HTMLElement;
    f.componentRef.setInput('campanaId', 'c1');
    f.componentRef.setInput('flujos', flujos);
    f.componentRef.setInput('pasos', PASOS);
    for (const [k, v] of Object.entries(extra)) f.componentRef.setInput(k, v);
    f.componentInstance.cambio.subscribe((n) => {
      emitidos.push(n);
      f.componentRef.setInput('flujos', n);
    });
    f.detectChanges();
  }

  const boton = (t: string) => [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === t)!;
  const texto = () => el.textContent?.replace(/\s+/g, ' ') ?? '';
  const ultimo = () => emitidos.at(-1)!;

  function agregarPaso(valor: string, indice = 0) {
    const s = el.querySelectorAll<HTMLSelectElement>('.agregar select')[indice];
    s.value = valor;
    s.dispatchEvent(new Event('change'));
    f.detectChanges();
  }

  it('crea una automatización apagada, con el disparador que corresponde al tipo, sin pasos', () => {
    montar([], { tipo: 'PAGADO' });
    expect(texto()).toContain('Todavía no hay automatizaciones');
    boton('Nueva automatización').click();
    f.detectChanges();
    expect(ultimo()).toHaveLength(1);
    expect(ultimo()[0]).toMatchObject({ id: 'flujo-1', activo: false, disparador: { tipo: 'PAGO_CONFIRMADO' }, pasos: [] });
    expect(texto()).toContain('Apagada');
    expect(texto()).toContain('Agrega al menos un paso.');
  });

  it('agrega una espera, una condición con sus dos ramas y acciones dentro; la condición no se ofrece en una rama', () => {
    montar([flujo()], { tipo: 'GRATUITO' });
    boton('Abrir').click();
    f.detectChanges();
    agregarPaso('ESPERAR');
    expect(ultimo()[0].pasos).toEqual([{ tipo: 'ESPERAR', minutos: 60 }]);
    agregarPaso('CONDICION');
    expect(ultimo()[0].pasos[1]).toMatchObject({ tipo: 'CONDICION', condicion: 'RESPONDIO', si: [], no: [] });
    expect(texto()).toContain('Si respondió');
    expect(texto()).toContain('Si no respondió');

    // selects de agregar, en orden del documento: 0 = rama «si», 1 = rama «no», 2 = el del flujo
    const enRama = el.querySelectorAll<HTMLSelectElement>('.agregar select')[0];
    expect([...enRama.options].map((o) => o.value)).not.toContain('CONDICION');
    agregarPaso('ENVIAR_TEXTO', 0);
    agregarPaso('ENVIAR_PLANTILLA', 1);
    const c = ultimo()[0].pasos[1];
    expect(c.tipo === 'CONDICION' && c.si[0]).toEqual({ tipo: 'ENVIAR_TEXTO', variantes: [''] });
    expect(c.tipo === 'CONDICION' && c.no[0]).toEqual({ tipo: 'ENVIAR_PLANTILLA', plantilla: '' });
  });

  it('la espera se escribe en la unidad que se elige y se guarda en minutos', () => {
    montar([flujo({ pasos: [{ tipo: 'ESPERAR', minutos: 15 }] })]);
    boton('Abrir').click();
    f.detectChanges();
    const n = el.querySelector<HTMLInputElement>('.espera input')!;
    n.value = '3';
    n.dispatchEvent(new Event('change'));
    expect(ultimo()[0].pasos[0]).toEqual({ tipo: 'ESPERAR', minutos: 3 });
    f.detectChanges();
    const u = el.querySelector<HTMLSelectElement>('.espera select')!;
    u.value = 'h';
    u.dispatchEvent(new Event('change'));
    expect(ultimo()[0].pasos[0]).toEqual({ tipo: 'ESPERAR', minutos: 180 });
  });

  it('dice junto a cada paso lo que está mal: espera fuera de rango, texto vacío, plantilla sin elegir y paso inexistente', () => {
    montar([flujo({ pasos: [
      { tipo: 'ESPERAR', minutos: 5 },
      { tipo: 'ENVIAR_TEXTO', variantes: [' '] },
      { tipo: 'ENVIAR_PLANTILLA', plantilla: '' },
      { tipo: 'ENVIAR_PASO', paso: 'no-existe' },
    ] })]);
    boton('Abrir').click();
    f.detectChanges();
    const t = texto();
    expect(t).toContain('Paso 1: La espera va de 15 minutos a 7 días.');
    expect(t).toContain('Paso 2: Escribe el texto.');
    expect(t).toContain('Paso 3: Elige una plantilla.');
    expect(t).toContain('Paso 4: Elige un mensaje de la conversación que exista.');
  });

  it('un disparador que no corresponde al tipo y lo que dice el servidor de ese flujo salen como avisos', () => {
    montar([flujo({ disparador: { tipo: 'PAGO_CONFIRMADO' }, pasos: [{ tipo: 'ENVIAR_BIENVENIDA' }] })], {
      tipo: 'GRATUITO',
      faltas: [{ campo: 'flujos.flujo-1.pasos.0', mensaje: 'La campaña no tiene bienvenida.' }, { campo: 'flujos.otro.pasos.0', mensaje: 'De otro flujo.' }],
    });
    boton('Abrir').click();
    f.detectChanges();
    expect(texto()).toContain('no le corresponde');
    expect(texto()).toContain('Paso 1: La campaña no tiene bienvenida.');
    expect(texto()).not.toContain('De otro flujo.');
  });

  it('enciende y apaga', () => {
    montar([flujo({ pasos: [{ tipo: 'ENVIAR_BIENVENIDA' }] })]);
    const i = el.querySelector<HTMLInputElement>('input[role=switch]')!;
    i.checked = true;
    i.dispatchEvent(new Event('change'));
    expect(ultimo()[0].activo).toBe(true);
    f.detectChanges();
    expect(texto()).toContain('Encendida');
    i.checked = false;
    i.dispatchEvent(new Event('change'));
    expect(ultimo()[0].activo).toBe(false);
  });

  it('«Simular» muestra el rastro con las dos ramas y los motivos de omisión, sin enviar nada', async () => {
    montar([flujo({ pasos: [{ tipo: 'ESPERAR', minutos: 15 }] })]);
    boton('Abrir').click();
    f.detectChanges();
    boton('Simular').click();
    const r = http.expectOne({ method: 'POST', url: `${BASE}/flujos/flujo-1/simulacion` });
    r.flush({ pasos: [
      { paso: 2, tipo: 'ENVIAR_TEXTO', rama: 'si', enMinutos: 15, descripcion: 'Texto «gracias»', estado: 'ENVIA' },
      { paso: 3, tipo: 'ENVIAR_PLANTILLA', rama: 'no', enMinutos: 15, descripcion: 'Plantilla recordatorio', estado: 'OMITIDO', motivo: 'ventana_cerrada' },
    ] });
    await asentar();
    expect(texto()).toContain('Si respondió');
    expect(texto()).toContain('Si no respondió');
    expect(texto()).toContain('Texto «gracias»');
    expect(texto()).toContain('Pasaron más de 24 h');
  });

  it('«Ejecutar» está apagado con la automatización apagada; encendida pide elegir persona y confirmar antes de enviar', async () => {
    montar([flujo({ activo: false })]);
    boton('Abrir').click();
    f.detectChanges();
    expect(boton('Ejecutar con una persona').disabled).toBe(true);

    montar([flujo({ activo: true, pasos: [{ tipo: 'ENVIAR_BIENVENIDA' }] })]);
    boton('Abrir').click();
    f.detectChanges();
    expect(boton('Ejecutar con una persona').disabled).toBe(false);
    boton('Ejecutar con una persona').click();
    http.expectOne(`${BASE}/personas`).flush([{ recorridoId: 'r1', nombre: 'María', telefono: '+51 987 654 321' }]);
    await asentar();
    expect(texto()).toContain('María (••••••321)');
    expect(texto()).not.toContain('987 654 321');
    const s = el.querySelector<HTMLSelectElement>('.panel select')!;
    s.value = 'r1';
    s.dispatchEvent(new Event('change'));
    f.detectChanges();
    http.expectNone(`${BASE}/flujos/flujo-1/ejecuciones`);
    boton('Ejecutar').click();
    f.detectChanges();
    expect(texto()).toContain('Se le enviará de verdad');
    boton('Sí, ejecutar').click();
    const p = http.expectOne({ method: 'POST', url: `${BASE}/flujos/flujo-1/ejecuciones` });
    expect(p.request.body).toEqual({ recorridoId: 'r1' });
    expect(p.request.headers.get('Idempotency-Key')).toBeTruthy();
    p.flush({}, { status: 202, statusText: 'Accepted' });
    await asentar();
    expect(texto()).toContain('la automatización empezó con esa persona');
  });

  it('un 409 flujo_apagado se dice con las palabras del servidor', async () => {
    montar([flujo({ activo: true, pasos: [{ tipo: 'ENVIAR_BIENVENIDA' }] })]);
    boton('Abrir').click();
    f.detectChanges();
    boton('Ejecutar con una persona').click();
    http.expectOne(`${BASE}/personas`).flush([{ recorridoId: 'r1', nombre: 'María' }]);
    await asentar();
    const s = el.querySelector<HTMLSelectElement>('.panel select')!;
    s.value = 'r1';
    s.dispatchEvent(new Event('change'));
    f.detectChanges();
    boton('Ejecutar').click();
    f.detectChanges();
    boton('Sí, ejecutar').click();
    http.expectOne({ method: 'POST', url: `${BASE}/flujos/flujo-1/ejecuciones` })
      .flush({ code: 'flujo_apagado', detail: 'Publica la automatización encendida para ejecutarla.' }, { status: 409, statusText: 'Conflict' });
    await asentar();
    expect(texto()).toContain('Publica la automatización encendida para ejecutarla.');
  });

  it('las ejecuciones se ven por paso y nunca con el teléfono completo', async () => {
    montar([flujo()]);
    boton('Abrir').click();
    f.detectChanges();
    boton('Ver ejecuciones').click();
    http.expectOne((r) => r.url === `${BASE}/flujos/flujo-1/ejecuciones` && r.params.get('pagina') === '0').flush({
      items: [
        { persona: '+51987654321', paso: 2, descripcion: 'Texto «gracias»', estado: 'ENVIADO', hora: '2026-11-24T15:00:00Z' },
        { persona: '•••321', paso: 3, estado: 'OMITIDO', motivo: 'ventana_cerrada' },
      ],
    });
    await asentar();
    expect(texto()).toContain('••••••321');
    expect(texto()).not.toContain('987654321');
    expect(texto()).toContain('Enviado');
    expect(texto()).toContain('Omitido');
    expect(texto()).toContain('Pasaron más de 24 h');
  });

  it('no deja probar mientras hay cambios sin guardar', () => {
    montar([flujo()], { guardando: true });
    boton('Abrir').click();
    f.detectChanges();
    expect(boton('Simular').disabled).toBe(true);
    expect(texto()).toContain('Guardando tus cambios');
  });
});
