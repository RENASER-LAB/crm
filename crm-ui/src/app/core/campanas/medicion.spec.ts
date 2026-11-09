import { describe, expect, it } from 'vitest';
import type { MetaCampana, OpcionDisparador } from './campanas-api';
import {
  AVISO_NOMBRE_NUEVO,
  claveEtapa,
  errorDePixel,
  errorDePrefijo,
  eventoDeEtapa,
  franjaMeta,
  haceCuanto,
  loQueRecibioMeta,
  momentoLibre,
  notaDeLanding,
  revisarEtapas,
} from './medicion';

const opciones: OpcionDisparador[] = [
  { valor: 'entro', etiqueta: 'Al entrar a la página', disponible: true },
  { valor: 'bajo:50', etiqueta: 'Al bajar a la mitad', disponible: true },
  { valor: 'seccion:inicio', etiqueta: 'Al ver «Reserva tu lugar»', disponible: true },
  { valor: 'clic:whatsapp', etiqueta: 'Al tocar WhatsApp', disponible: true },
  { valor: 'clic:pago', etiqueta: 'Al tocar pagar', disponible: false, motivo: 'Esta página no tiene enlace de pago: elige otro momento.' },
  { valor: 'registro', etiqueta: 'Al inscribirse (lo confirma el CRM)', disponible: true },
];

describe('nombre de la etapa en Meta (el mismo contrato que el kit y el CRM)', () => {
  it('da los mismos nombres que contracts/etapas-meta.json', () => {
    expect(claveEtapa('Bajó a la mitad')).toBe('Bajo_A_La_Mitad');
    expect(claveEtapa('  Tocó   pagar! ')).toBe('Toco_Pagar');
    expect(claveEtapa('Año nuevo — ñandú')).toBe('Ano_Nuevo_Nandu');
    expect(claveEtapa('iPhone y más')).toBe('IPhone_Y_Mas');
    expect(eventoDeEtapa('Mujeres_Imperios', 'Entró')).toBe('Etapa_Mujeres_Imperios_Entro');
    expect(eventoDeEtapa(null, '  Tocó   pagar! ')).toBe('Etapa_Toco_Pagar');
    expect(eventoDeEtapa('Crea_Reino', '!!!')).toBe('Etapa_Crea_Reino');
  });

  it('el prefijo y el número del Pixel se revisan como en el CRM', () => {
    expect(errorDePrefijo('Mujeres_Imperios')).toBe('');
    expect(errorDePrefijo('con tilde á')).toBe('Usa de 1 a 24 letras sin tilde, números o _.');
    expect(errorDePrefijo('X'.repeat(25))).not.toBe('');
    expect(errorDePixel('778440021931735')).toBe('');
    expect(errorDePixel('12ab')).toContain('de 10 a 20 dígitos');
  });
});

describe('revisar las etapas antes de guardar', () => {
  it('marca lo que no se puede guardar, en llano', () => {
    const filas = revisarEtapas('Mujeres_Imperios', [
      { id: 1, nombre: 'Entró', disparador: 'entro' },
      { id: 2, nombre: 'Entro', disparador: 'bajo:50' },
      { id: 3, nombre: '¡¡¡', disparador: 'seccion:inicio' },
      { id: 4, nombre: 'Tocó pagar', disparador: 'clic:pago' },
      { id: 5, nombre: 'Llegó hasta el final de la página', disparador: 'registro' },
      { id: 6, nombre: 'Tocó WhatsApp', disparador: 'entro' },
    ], opciones);
    expect(filas.map((f) => f.error)).toEqual([
      '',
      'Ya hay una etapa con este nombre.',
      'Ponle un nombre con letras o números.',
      'Esta página no tiene enlace de pago: elige otro momento.',
      'El nombre en Meta pasa de 50 letras: acórtalo o usa un prefijo más corto.',
      'Otra etapa ya cuenta en este momento: elige otro.',
    ]);
    expect(filas[0].evento).toBe('Etapa_Mujeres_Imperios_Entro');
    expect(filas[0].largo).toBe(28);
  });

  it('avisa sin bloquear cuando una etapa con datos cambia de nombre en Meta', () => {
    const [f] = revisarEtapas('Mujeres_Imperios', [
      { id: 1, nombre: 'Llegó a la mitad', disparador: 'bajo:50', antes: { evento: 'Etapa_Mujeres_Imperios_Bajo_A_La_Mitad', conDatos: true } },
    ], opciones);
    expect(f.error).toBe('');
    expect(f.aviso).toBe(AVISO_NOMBRE_NUEVO);
    expect(f.aviso).toContain('Meta la contará como una etapa nueva; lo anterior queda con el nombre viejo');
    const [sinDatos] = revisarEtapas('X', [
      { id: 1, nombre: 'Otra', disparador: 'bajo:50', antes: { evento: 'Etapa_X_Vieja', conDatos: false } },
    ], opciones);
    expect(sinDatos.aviso).toBe('');
  });

  it('«+ Agregar etapa» propone el primer momento disponible que nadie usa', () => {
    expect(momentoLibre([{ id: 1, nombre: 'Entró', disparador: 'entro' }], opciones)).toBe('bajo:50');
  });
});

describe('la franja de Meta', () => {
  const ahora = new Date('2026-10-20T19:42:00Z');
  const base: MetaCampana = {
    estado: 'OK', pixelNombre: 'Pixel de Alto Rendimiento', actualizadoEn: '2026-10-20T19:30:00Z',
    intentadoEn: '2026-10-20T19:30:00Z', desde: '2026-10-13T19:30:00Z', proximaLectura: '2026-10-20T20:00:00Z',
    cadaMinutos: 30, pixeles: [{ id: '778440021931735', nombre: 'Pixel de Alto Rendimiento', estado: 'OK' }],
  };

  it('dice cuándo se actualizó, cada cuánto y desde cuándo hay datos', () => {
    const f = franjaMeta(base, ahora, false);
    expect(f.titulo).toBe('Meta actualizado hace 12 min');
    expect(f.detalle).toBe('Se lee sola cada 30 minutos · Meta: desde el 13/10 · Pixel de Alto Rendimiento');
    expect(f.motivo).toBe('');
    expect(franjaMeta(base, ahora, true).titulo).toBe('Leyendo los datos de Meta…');
    expect(haceCuanto('2026-10-20T19:41:40Z', ahora)).toBe('hace un momento');
  });

  it('sin token, sin acceso o con Meta caído: los últimos datos con su hora y el motivo, nunca lo que dijo Meta', () => {
    const sinToken = franjaMeta({ ...base, estado: 'SIN_TOKEN', actualizadoEn: null }, ahora, false);
    expect(sinToken.titulo).toBe('Meta: sin datos');
    expect(sinToken.motivo).toContain('Falta conectar la cuenta de Meta');
    expect(sinToken.sePuedeActualizar).toBe(false);
    const sinAcceso = franjaMeta({ ...base, estado: 'SIN_ACCESO' }, ahora, false);
    expect(sinAcceso.titulo).toBe('Meta actualizado a las 14:30');
    expect(sinAcceso.motivo).toBe('La cuenta de Meta del CRM no tiene acceso al Pixel de Alto Rendimiento. En Meta, asígnalo a '
      + '«Renaser Lab Backend»: Configuración del negocio › Orígenes de datos › Píxeles.');
    const caido = franjaMeta({ ...base, estado: 'NO_RESPONDE' }, ahora, false);
    expect(caido.motivo).toBe('Meta no respondió. Se reintenta en la próxima lectura, a las 15:00. Mientras tanto ves los datos de las 14:30.');
  });

  it('las landings que no se comparan lo dicen, y cada etapa dice cuánto recibió Meta', () => {
    expect(notaDeLanding('Landing 2', { tipo: 'GENERADOR', estado: 'PRUEBA' })).toContain('se publicó en modo de prueba');
    expect(notaDeLanding('Landing 3', { tipo: 'GENERADOR', estado: 'ANTES' })).toContain('Vuelve a publicarla desde el generador');
    expect(notaDeLanding('Landing 1', { tipo: 'SUBIDA', estado: 'OK' })).toBe('');
    expect(loQueRecibioMeta({ personas: 412, meta: 358 })).toBe('Meta recibió 87 %');
    expect(loQueRecibioMeta({ personas: 61, meta: null })).toBe('Meta no la informó');
  });

  it('QA F-06: en el total, lo que recibió Meta se mide con las visitas de las landings que se comparan con Meta', () => {
    // 12 en el CRM, 10 de una landing sin Pixel: Meta recibió las 2 que podía recibir, no el 17 %.
    expect(loQueRecibioMeta({ personas: 12, meta: 2, personasComparables: 2 })).toBe('Meta recibió 100 %');
    // La que tiene Pixel no tiene visitas en el CRM: la cifra de Meta, sin porcentaje (no el 150 %).
    expect(loQueRecibioMeta({ personas: 4, meta: 6, personasComparables: 0 })).toBe('Meta recibió 6');
    expect(loQueRecibioMeta({ personas: 10, meta: null, personasComparables: null })).toBe('Meta no la informó');
    // Con la misma base, lo que diga Meta (aunque pase del 100 %).
    expect(loQueRecibioMeta({ personas: 5, meta: 5, personasComparables: 4 })).toBe('Meta recibió 125 %');
  });
});
