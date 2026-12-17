import { describe, expect, it } from 'vitest';
import { EstadoAtencion, FalloBandeja, MensajeBandeja } from '../../core/conversaciones/bandeja-api';
import {
  autorMensaje,
  leyendaDeMedio,
  medioDeMensaje,
  urlDeMedio,
  esImportado,
  cuerpoMensaje,
  estadoConversacion,
  etiquetaPostulante,
  estadoEntrega,
  opcionesMensaje,
  rotuloPlantilla,
  telefonoLegible,
  textoDeFallo,
  tomaVigente,
  ventanaAbierta,
  colorDeNumero,
  diaDeMensaje,
  duracionCorta,
  horaDeLista,
  horaDeMensaje,
  minutosDeVentana,
  partesDeTexto,
  siglasDeNumero,
  vistaPrevia,
} from './presentacion';
import { guardarBorrador, leerBorradores } from './borradores';

const AHORA = Date.parse('2026-10-14T15:00:00Z');
const ABIERTA = '2026-10-15T10:00:00Z';
const CERRADA = '2026-10-13T10:00:00Z';

const mensaje = (extra: Partial<MensajeBandeja>): MensajeBandeja => ({
  message_id: 'm', sequence: 1, direction: 'ENTRANTE', content: {}, occurred_at: '2026-10-14T14:00:00Z',
  source: 'WHATSAPP', execution: null, delivery: null, ...extra,
});

const conv = { state: 'TOMADA' as const, revision: 4, responsable: 'CONSOLA' as const, window_until: ABIERTA };
const toma: EstadoAtencion = {
  conversation_id: 'c', state: 'TOMADA', revision: 4, operador_id: 'consola', window_until: ABIERTA,
  subject_ref: {
    account_id: 'a', conversation_id: 'c', interlocutor: '51999999999', message_id: 'm', provider_message_id: 'w',
    occurred_at: '2026-10-14T14:00:00Z', evidence_hash: 'a'.repeat(64),
  },
  authorization_ref: { id: 'g', revision: 1 },
};

describe('estado «Importada»', () => {
  it('una conversación traída de Meta y sin tráfico en vivo no es «Bot»', () => {
    expect(estadoConversacion('AUTOMATICA', true)).toEqual({ texto: 'Importada', tono: 'neutro' });
    expect(estadoConversacion('AUTOMATICA', false).texto).toBe('Bot');
    expect(estadoConversacion('AUTOMATICA').texto).toBe('Bot');
    // Si una persona la tomó, manda su estado real.
    expect(estadoConversacion('TOMADA', true).texto).toBe('Equipo');
  });
});

describe('etiqueta de postulante (spec 045)', () => {
  it('la que empezó el bot se distingue de un postulante que escribió primero y de un lead', () => {
    expect(etiquetaPostulante({ postulante: true, iniciada_por_bot: true })).toBe('Postulante · la empezó el bot');
    expect(etiquetaPostulante({ postulante: true, iniciada_por_bot: false })).toBe('Postulante');
    expect(etiquetaPostulante({ postulante: false })).toBeNull();
    expect(etiquetaPostulante({})).toBeNull();
  });
});

describe('presentación de la bandeja · mensajes', () => {
  it('el texto se devuelve tal cual: Angular lo pinta como texto, sin interpretar HTML', () => {
    expect(cuerpoMensaje(mensaje({ content: { type: 'text', text: { body: '<script>alert(1)</script>' } } })))
      .toBe('<script>alert(1)</script>');
    expect(cuerpoMensaje(mensaje({ content: { type: 'text', body: 'Hola Rosa' } }))).toBe('Hola Rosa');
  });

  it('describe en una frase lo que no es texto', () => {
    expect(cuerpoMensaje(mensaje({ content: { type: 'audio', audio: { id: 'x' } } }))).toBe('Audio');
    expect(cuerpoMensaje(mensaje({ content: { type: 'image', image: { caption: 'mi voucher' } } }))).toBe('Imagen: mi voucher');
    expect(cuerpoMensaje(mensaje({ content: { type: 'image' } }))).toBe('Imagen');
    expect(cuerpoMensaje(mensaje({ content: { type: 'location', location: { name: 'Hotel', address: 'Av. Sol 1' } } })))
      .toBe('Ubicación: Hotel · Av. Sol 1');
    expect(cuerpoMensaje(mensaje({ content: { type: 'template', name: 'recordatorio_evento' } }))).toBe('Plantilla: Recordatorio evento');
    const enviada = mensaje({
      content: { type: 'template', name: 'invitacion_evento' },
      plantilla: { texto: 'Hola Rosa 👋\n\nTe invitamos', botones: ['Sí, inscribirme', 'Ahora no'] },
    });
    expect(cuerpoMensaje(enviada)).toBe('Hola Rosa 👋\n\nTe invitamos');
    expect(rotuloPlantilla(enviada)).toBe('Plantilla: Invitacion evento');
    expect(opcionesMensaje(enviada)).toEqual(['Sí, inscribirme', 'Ahora no']);
    expect(rotuloPlantilla(mensaje({ content: { type: 'template', name: 'recordatorio_evento' } }))).toBeNull();
    expect(cuerpoMensaje(mensaje({ content: { type: 'interactive', interactive: { type: 'button_reply', button_reply: { id: 'SI', title: 'Sí, voy' } } } })))
      .toBe('Eligió: Sí, voy');
    expect(cuerpoMensaje(mensaje({ content: { type: 'interactive', interactive: { type: 'nfm_reply' } } }))).toBe('Llenó un formulario');
    expect(cuerpoMensaje(mensaje({ content: { type: 'reaction', reaction: { emoji: '👍' } } }))).toBe('Reaccionó con 👍');
    expect(cuerpoMensaje(mensaje({ content: {} }))).toBe('Mensaje sin texto');
  });

  it('enseña los botones que llevaba un mensaje del bot', () => {
    const m = mensaje({ direction: 'SALIENTE', content: { type: 'interactive', body: '¿Qué necesitas?', buttons: [{ id: 'a', title: 'Eventos' }, { id: 'b', title: 'Hablar con alguien' }] } });
    expect(cuerpoMensaje(m)).toBe('¿Qué necesitas?');
    expect(opcionesMensaje(m)).toEqual(['Eventos', 'Hablar con alguien']);
  });

  it('dice quién escribió', () => {
    expect(autorMensaje({ direction: 'ENTRANTE', source: 'WHATSAPP' })).toBe('La persona');
    expect(autorMensaje({ direction: 'SALIENTE', source: 'MANUAL' })).toBe('El equipo');
    expect(autorMensaje({ direction: 'SALIENTE', source: 'RESPUESTA' })).toBe('Bot');
    // lo importado de Meta lo escribió la cuenta (la Página), no el bot
    expect(autorMensaje({ direction: 'SALIENTE', source: 'WHATSAPP', content: { importado: true, body: 'Hola' } })).toBe('La cuenta');
    expect(autorMensaje({ direction: 'ENTRANTE', source: 'WHATSAPP', content: { importado: true } })).toBe('La persona');
  });
});

describe('presentación de la bandeja · estado de entrega', () => {
  const saliente = (execution: string | null, delivery: string | null) => estadoEntrega(mensaje({ direction: 'SALIENTE', execution, delivery }));

  it('aceptado no es entregado, y entregado no es leído', () => {
    expect(saliente('ACEPTADO', null)?.texto).toBe('Aceptado');
    expect(saliente('ACEPTADO', 'sent')?.texto).toBe('Aceptado');
    expect(saliente('ACEPTADO', 'delivered')?.texto).toBe('Entregado');
    expect(saliente('ACEPTADO', 'read')?.texto).toBe('Leído');
  });

  it('enviando, no salió y sin confirmar se distinguen y marcan el problema', () => {
    expect(saliente('PENDIENTE', null)).toMatchObject({ texto: 'Enviando', problema: false });
    expect(saliente('DESPACHANDO', null)).toMatchObject({ texto: 'Enviando' });
    expect(saliente('RECHAZADO', null)).toMatchObject({ texto: 'No salió', problema: true, tono: 'mal' });
    expect(saliente('ACEPTADO', 'failed')).toMatchObject({ texto: 'No salió', problema: true });
    expect(saliente('INCIERTO', null)).toMatchObject({ texto: 'Sin confirmar', problema: true, tono: 'aviso' });
  });

  it('cada estado lleva símbolo Y texto, nunca solo uno', () => {
    for (const [e, d] of [['PENDIENTE', null], ['ACEPTADO', null], ['ACEPTADO', 'delivered'], ['ACEPTADO', 'read'], ['RECHAZADO', null], ['INCIERTO', null]] as const) {
      const r = saliente(e, d)!;
      expect(r.simbolo.length).toBeGreaterThan(0);
      expect(r.texto.length).toBeGreaterThan(2);
      expect(r.ayuda.length).toBeGreaterThan(10);
    }
  });

  it('los mensajes de la persona no tienen estado de entrega', () => {
    expect(estadoEntrega(mensaje({ direction: 'ENTRANTE', delivery: 'read' }))).toBeNull();
    expect(saliente(null, null)).toBeNull();
  });
});

describe('presentación de la bandeja · conversación y responder', () => {
  it('estado y teléfono en llano', () => {
    expect(estadoConversacion('PENDIENTE_HUMANO')).toEqual({ texto: 'Espera', tono: 'aviso' });
    expect(estadoConversacion('AUTOMATICA').texto).toBe('Bot');
    expect(estadoConversacion('CERRADA').texto).toBe('Resuelta');
    expect(telefonoLegible('51999888777')).toBe('+51 999 888 777');
    expect(telefonoLegible('15551234567')).toBe('+15551234567');
  });

  it('la prueba de la toma vale si es propia, vigente y de esta revisión', () => {
    expect(tomaVigente(conv, toma)).toBe(true);
    expect(tomaVigente(conv, null)).toBe(false);
    expect(tomaVigente({ ...conv, responsable: 'OTRA_PERSONA' }, toma)).toBe(false);
    expect(tomaVigente({ ...conv, revision: 5 }, toma)).toBe(false);
    expect(tomaVigente({ ...conv, state: 'PENDIENTE_HUMANO' }, toma)).toBe(false);
    expect(tomaVigente(conv, { ...toma, state: 'PENDIENTE_HUMANO' })).toBe(false);
    expect(tomaVigente(conv, { ...toma, subject_ref: null })).toBe(false);
    expect(tomaVigente(conv, { ...toma, authorization_ref: null })).toBe(false);
    expect(ventanaAbierta(null, AHORA)).toBe(false);
  });
});

describe('como en WhatsApp (spec 052)', () => {
  // AHORA son las 10:00 del miércoles 14 en Lima.
  it('la hora de la lista: hoy, ayer, el día de la semana o la fecha, siempre en Lima', () => {
    expect(horaDeLista('2026-10-14T14:05:00Z', AHORA)).toBe('09:05');
    expect(horaDeLista('2026-10-14T04:59:00Z', AHORA)).toBe('Ayer'); // 23:59 del 13 en Lima
    expect(horaDeLista('2026-10-10T15:00:00Z', AHORA)).toBe('Sábado');
    expect(horaDeLista('2026-10-07T15:00:00Z', AHORA)).toMatch(/^0?7\/10\/26$/);
    expect(horaDeLista(null, AHORA)).toBe('');
    expect(horaDeMensaje('2026-10-14T05:00:00Z')).toBe('00:00');
  });

  it('el separador de días', () => {
    expect(diaDeMensaje('2026-10-14T14:00:00Z', AHORA)).toBe('Hoy');
    expect(diaDeMensaje('2026-10-13T14:00:00Z', AHORA)).toBe('Ayer');
    expect(diaDeMensaje('2026-10-05T14:00:00Z', AHORA)).toBe('Lunes, 5 de octubre');
    expect(diaDeMensaje('2026-10-12T14:00:00Z', AHORA)).toBe('Lunes');
  });

  it('cuánto queda de la ventana de 24 h', () => {
    expect(minutosDeVentana(ABIERTA, AHORA)).toBe(19 * 60);
    expect(minutosDeVentana(CERRADA, AHORA)).toBeNull();
    expect(minutosDeVentana(null, AHORA)).toBeNull();
    expect(duracionCorta(52)).toBe('52 min');
    expect(duracionCorta(119)).toBe('1 h');
  });

  it('la vista previa dice si fue el bot y, si fue el equipo, cómo va el envío', () => {
    expect(vistaPrevia(mensaje({ content: { type: 'text', body: 'Hola\n\n¿qué tal?' } }))).toEqual({ bot: false, texto: 'Hola ¿qué tal?', entrega: null });
    expect(vistaPrevia(mensaje({ direction: 'SALIENTE', source: 'RESPUESTA', execution: 'ACEPTADO', content: { type: 'text', body: 'Va' } }))).toMatchObject({ bot: true, entrega: null });
    expect(vistaPrevia(mensaje({ direction: 'SALIENTE', source: 'MANUAL', execution: 'ACEPTADO', delivery: 'read', content: { type: 'text', body: 'Va' } }))).toMatchObject({ bot: false, entrega: { clave: 'leido' } });
    expect(vistaPrevia(null)).toBeNull();
  });

  it('parte el texto en enlaces, *negrita* y _cursiva_, y nunca interpreta HTML ni javascript:', () => {
    expect(partesDeTexto('Mira *esto* en https://renaser.pe/a_b?x=1. _Gracias_')).toEqual([
      { tipo: 'texto', texto: 'Mira ' }, { tipo: 'negrita', texto: 'esto' }, { tipo: 'texto', texto: ' en ' },
      { tipo: 'enlace', texto: 'https://renaser.pe/a_b?x=1' }, { tipo: 'texto', texto: '. ' }, { tipo: 'cursiva', texto: 'Gracias' },
    ]);
    const igual = (t: string) => expect(partesDeTexto(t)).toEqual([{ tipo: 'texto', texto: t }]);
    igual('<b>hola</b> javascript:alert(1)');
    igual('2*3*4 y mi_archivo_final');
    igual('* no es negrita *');
    expect(partesDeTexto('')).toEqual([]);
  });

  it('cada número tiene su color y sus siglas', () => {
    const numeros = Array.from({ length: 8 }, (_, i) => ({ id: `n${i}` }));
    expect(colorDeNumero(numeros, 'n0')).toBe(1);
    expect(colorDeNumero(numeros, 'n6')).toBe(1);
    expect(colorDeNumero(numeros, 'otro')).toBeNull();
    expect(siglasDeNumero('Kelin Merma')).toBe('KM');
    expect(siglasDeNumero('Ventas')).toBe('VE');
    expect(siglasDeNumero(null)).toBe('#');
  });

  it('los borradores se guardan por chat en la pestaña y vacíos se borran', () => {
    const datos = new Map<string, string>();
    const almacen = () => ({ getItem: (k: string) => datos.get(k) ?? null, setItem: (k: string, v: string) => void datos.set(k, v) }) as unknown as Storage;
    const uno = guardarBorrador({}, 'a', 'Hola', almacen);
    expect(leerBorradores(almacen)).toEqual({ a: 'Hola' });
    expect(guardarBorrador(uno, 'a', '', almacen)).toEqual({});
    expect(leerBorradores(almacen)).toEqual({});
    expect(leerBorradores(() => { throw new Error('bloqueado'); })).toEqual({});
    expect(guardarBorrador({}, 'a', 'x', () => { throw new Error('bloqueado'); })).toEqual({ a: 'x' });
  });
});

describe('presentación de la bandeja · errores', () => {
  const fallo = (codigo: string | null, status = 409) => new FalloBandeja(status, codigo, false, 'Mensaje por estado');

  it('traduce los códigos del bot a palabras de la consola', () => {
    expect(textoDeFallo(fallo('responsable_ajeno'))).toContain('otra persona');
    expect(textoDeFallo(fallo('revision_obsoleta'))).toContain('cambió');
    expect(textoDeFallo(fallo('ventana_cerrada', 422))).toContain('plantilla aprobada');
    expect(textoDeFallo(fallo('baja', 422))).toContain('no recibir más mensajes');
  });

  it('un código que no conoce usa el mensaje por estado, nunca el del servidor', () => {
    expect(textoDeFallo(fallo('codigo_nuevo'))).toBe('Mensaje por estado');
    expect(textoDeFallo(fallo(null, 503))).toBe('Mensaje por estado');
  });
});

describe('historia importada de Meta', () => {
  it('se reconoce por la marca del contenido; un mensaje normal no la tiene', () => {
    expect(esImportado({ content: { type: 'text', body: 'Hola', importado: true } })).toBe(true);
    expect(esImportado({ content: { type: 'text', body: 'Hola' } })).toBe(false);
    expect(esImportado({ content: { importado: 'true' } })).toBe(false);
    expect(esImportado({})).toBe(false);
  });
});

describe('archivos de un mensaje (spec 048)', () => {
  const entrante = (content: Record<string, unknown>) => ({ direction: 'ENTRANTE' as const, content });

  it('reconoce cada tipo en lo que manda WhatsApp', () => {
    expect(medioDeMensaje(entrante({ type: 'image', image: { id: 'a' } }))?.tipo).toBe('imagen');
    expect(medioDeMensaje(entrante({ type: 'sticker', sticker: { id: 'a' } }))?.tipo).toBe('sticker');
    expect(medioDeMensaje(entrante({ type: 'video', video: { id: 'a' } }))?.tipo).toBe('video');
    expect(medioDeMensaje(entrante({ type: 'audio', audio: { id: 'a' } }))?.tipo).toBe('audio');
    expect(medioDeMensaje(entrante({ type: 'document', document: { id: 'a', filename: 'temario.pdf' } }))).toEqual({ tipo: 'documento', nombre: 'temario.pdf' });
  });

  it('un texto o un mensaje saliente no tiene archivo', () => {
    expect(medioDeMensaje(entrante({ type: 'text', text: { body: 'hola' } }))).toBeNull();
    expect(medioDeMensaje({ direction: 'SALIENTE', content: { type: 'image', image: { id: 'a' } } })).toBeNull();
  });

  it('lee la leyenda y arma la URL del CRM escapando los ids', () => {
    expect(leyendaDeMedio({ content: { type: 'image', image: { caption: 'Mi voucher' } } })).toBe('Mi voucher');
    expect(leyendaDeMedio({ content: { type: 'image', image: {} } })).toBeNull();
    expect(urlDeMedio('c1', 'm/1')).toBe('/api/bandeja/conversaciones/c1/mensajes/m%2F1/medio');
  });
});
