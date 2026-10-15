import { normalizar } from '../../../core/grupos/grupos-api';
import { AccionRegla, Alcance, CuentaAuto, ModoCoincidencia, Regla, ReglaNueva } from '../../../core/redes-auto/tipos';

/**
 * El formulario de una regla, en palabras de la persona, y su paso de ida y vuelta al cuerpo del contrato.
 * Funciones puras: el editor solo las pinta (spec 014, FR-018, US3).
 */

export const MAX_VARIACIONES = 10;
export const MAX_TITULO_BOTON = 20;
export const MAX_TEXTO_DM = 1000;
export const MAX_TEXTO_PUBLICO = 300;

export interface FormularioRegla {
  /** Id de la cuenta; vacío = en todas las cuentas de la red que lo permitan. */
  cuenta: string;
  alcance: Alcance;
  publicacion: string;
  publicacionTitulo: string;
  /** Palabras separadas por comas o renglones. Obligatorias: responder a cualquier comentario llega en otra fase. */
  palabras: string;
  modo: ModoCoincidencia;
  excluir: string;
  responderEnPublico: boolean;
  /** Una por renglón. */
  variaciones: string;
  mandarMensaje: boolean;
  mensaje: string;
  botonTitulo: string;
  /** `WHATSAPP` o `URL`. */
  botonDestino: 'WHATSAPP' | 'URL';
  botonUrl: string;
  campana: string;
  etiqueta: string;
  activa: boolean;
}

export const FORMULARIO_VACIO: FormularioRegla = {
  cuenta: '',
  alcance: 'PUBLICACION',
  publicacion: '',
  publicacionTitulo: '',
  palabras: '',
  modo: 'PALABRA_EXACTA',
  excluir: '',
  responderEnPublico: true,
  variaciones: '',
  mandarMensaje: true,
  mensaje: '',
  botonTitulo: '',
  botonDestino: 'WHATSAPP',
  botonUrl: '',
  campana: '',
  etiqueta: '',
  activa: true,
};

/** Separa por comas, punto y coma o renglones; sin vacíos ni repetidos (sin distinguir mayúsculas ni tildes). */
export function listaDesde(texto: string): string[] {
  const vistas = new Map<string, string>();
  for (const trozo of texto.split(/[,;\n]+/)) {
    const limpia = trozo.trim().replace(/\s+/g, ' ');
    const clave = normalizar(limpia);
    if (clave && !vistas.has(clave)) vistas.set(clave, limpia);
  }
  return [...vistas.values()];
}

/** Las variaciones van una por renglón (una variación puede llevar comas). */
export function variacionesDesde(texto: string): string[] {
  const vistas = new Set<string>();
  const salida: string[] = [];
  for (const r of texto.split('\n')) {
    const limpia = r.trim().replace(/[ \t]+/g, ' ');
    if (limpia && !vistas.has(limpia)) {
      vistas.add(limpia);
      salida.push(limpia);
    }
  }
  return salida;
}

export type CampoRegla = 'cuenta' | 'publicacion' | 'palabras' | 'variaciones' | 'mensaje' | 'botonTitulo' | 'botonUrl' | 'acciones';

/** Qué falta o está mal, por campo, en palabras llanas. Vacío = se puede guardar. */
export function validar(f: FormularioRegla, cuentas: readonly CuentaAuto[] = []): Partial<Record<CampoRegla, string>> {
  const e: Partial<Record<CampoRegla, string>> = {};
  if (f.alcance !== 'TODAS' && !f.cuenta) e.cuenta = 'Elige la cuenta donde publicaron.';
  if (f.alcance === 'PUBLICACION' && f.cuenta && !f.publicacion) e.publicacion = 'Elige la publicación a la que responde esta regla.';
  if (!listaDesde(f.palabras).length) e.palabras = 'Escribe al menos una palabra, por ejemplo CATÁLOGO.';
  const variaciones = variacionesDesde(f.variaciones);
  if (variaciones.length > MAX_VARIACIONES) e.variaciones = `Pon como máximo ${MAX_VARIACIONES} respuestas distintas.`;
  else if (variaciones.some((v) => v.length > MAX_TEXTO_PUBLICO)) {
    e.variaciones = `Cada respuesta pública puede tener hasta ${MAX_TEXTO_PUBLICO} letras.`;
  }
  if (f.responderEnPublico && !variaciones.length) e.variaciones = 'Escribe al menos una respuesta pública, o apaga esa opción.';
  if (f.mandarMensaje) {
    if (!f.mensaje.trim()) e.mensaje = 'Escribe el mensaje privado que recibirá la persona.';
    else if (f.mensaje.length > MAX_TEXTO_DM) e.mensaje = `El mensaje privado puede tener hasta ${MAX_TEXTO_DM} letras.`;
    if (f.botonTitulo.trim().length > MAX_TITULO_BOTON) {
      e.botonTitulo = `El texto del botón puede tener hasta ${MAX_TITULO_BOTON} letras.`;
    }
    if (f.botonTitulo.trim() && f.botonDestino === 'URL' && !/^https:\/\/\S+$/i.test(f.botonUrl.trim())) {
      e.botonUrl = 'Pega un enlace que empiece con https://';
    }
  }
  if (!f.responderEnPublico && !f.mandarMensaje) e.acciones = 'Elige al menos una cosa que haga la regla: responder en público o mandar un mensaje privado.';
  const cuenta = cuentas.find((c) => c.id === f.cuenta);
  if (cuenta?.capacidades) {
    if (f.responderEnPublico && cuenta.capacidades['respuesta_publica'] === false) {
      e.variaciones = `${cuenta.usuario} no permite responder en público. Apaga esa opción.`;
    }
    if (f.mandarMensaje && cuenta.capacidades['mensajes'] === false) {
      e.mensaje = `${cuenta.usuario} no permite mandar mensajes privados desde aquí. Usa el enlace a WhatsApp.`;
    }
  }
  return e;
}

/** El cuerpo del contrato. Ya viene validado. */
export function aCuerpo(f: FormularioRegla, prioridad = 100): ReglaNueva {
  const palabras = listaDesde(f.palabras);
  const acciones: AccionRegla[] = [];
  if (f.responderEnPublico) acciones.push({ tipo: 'RESPONDER_PUBLICO' });
  if (f.mandarMensaje) {
    const titulo = f.botonTitulo.trim();
    acciones.push({
      tipo: 'ENVIAR_DM',
      texto: f.mensaje.trim(),
      boton: titulo
        ? { titulo, destino: f.botonDestino, url: f.botonDestino === 'URL' ? f.botonUrl.trim() : null }
        : null,
    });
  }
  const etiqueta = f.etiqueta.trim();
  if (etiqueta) acciones.push({ tipo: 'ETIQUETAR' });
  return {
    cuenta_id: f.cuenta || null,
    alcance: f.alcance,
    publicacion_externa: f.alcance === 'PUBLICACION' ? f.publicacion : null,
    publicacion_titulo: f.alcance === 'PUBLICACION' ? f.publicacionTitulo || null : null,
    disparador: palabras.length ? 'PALABRA_EN_COMENTARIO' : 'CUALQUIER_COMENTARIO',
    parametros: { palabras, modo: f.modo, excluir: listaDesde(f.excluir) },
    acciones,
    prioridad,
    campana_id: f.campana || null,
    etiqueta: etiqueta || null,
    variaciones: f.responderEnPublico ? variacionesDesde(f.variaciones) : [],
    activa: f.activa,
  };
}

/** La regla guardada, de vuelta al formulario. */
export function aFormulario(r: Regla): FormularioRegla {
  const dm = r.acciones.find((a): a is Extract<AccionRegla, { tipo: 'ENVIAR_DM' }> => a.tipo === 'ENVIAR_DM');
  return {
    cuenta: r.cuenta_id ?? '',
    alcance: r.alcance,
    publicacion: r.publicacion_externa ?? '',
    publicacionTitulo: r.publicacion_titulo ?? '',
    palabras: r.parametros.palabras.join(', '),
    modo: r.parametros.modo,
    excluir: r.parametros.excluir.join(', '),
    responderEnPublico: r.acciones.some((a) => a.tipo === 'RESPONDER_PUBLICO'),
    variaciones: r.variaciones.join('\n'),
    mandarMensaje: !!dm,
    mensaje: dm?.texto ?? '',
    botonTitulo: dm?.boton?.titulo ?? '',
    botonDestino: dm?.boton?.destino ?? 'WHATSAPP',
    botonUrl: dm?.boton?.url ?? '',
    campana: r.campana_id ?? '',
    etiqueta: r.etiqueta ?? '',
    activa: r.activa,
  };
}

/** Una línea para la lista: qué dispara la regla. */
export function resumenDeReglaDisparo(r: Pick<Regla, 'parametros' | 'disparador'>): string {
  const p = r.parametros.palabras;
  if (!p.length) return 'Cualquier comentario';
  return p.map((x) => `«${x}»`).join(', ');
}

export function dondeAplica(r: Pick<Regla, 'alcance' | 'publicacion_titulo'>): string {
  switch (r.alcance) {
    case 'TODAS':
      return 'Todas las publicaciones';
    case 'PROXIMO':
      return 'El próximo reel que publique';
    case 'ANUNCIO':
      return 'Un anuncio';
    default:
      return r.publicacion_titulo?.trim() || 'Una publicación';
  }
}

export interface VistaPrevia {
  comentario: string;
  respuestaPublica: string | null;
  mensajePrivado: string | null;
  boton: string | null;
}

/** Cómo se verá, con la primera palabra como ejemplo de comentario y la primera respuesta aprobada. */
export function vistaPrevia(f: FormularioRegla): VistaPrevia {
  const palabras = listaDesde(f.palabras);
  const variaciones = variacionesDesde(f.variaciones);
  return {
    comentario: palabras[0] ? palabras[0].toUpperCase() : 'Quiero información',
    respuestaPublica: f.responderEnPublico ? (variaciones[0] ?? null) : null,
    mensajePrivado: f.mandarMensaje && f.mensaje.trim() ? f.mensaje.trim() : null,
    boton: f.mandarMensaje && f.botonTitulo.trim() ? f.botonTitulo.trim() : null,
  };
}
