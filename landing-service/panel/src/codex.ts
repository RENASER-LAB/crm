/**
 * La IA del panel con la suscripción de ChatGPT (LANDINGS_AUTH, ver agente/src/autenticacion.ts).
 * El cuestionario corre con Codex del agente (agente/src/texto.ts) y las fotos con IA con su herramienta de imágenes
 * (agente/src/imagenes.ts): el panel no lleva el binario de Codex.
 * Si el agente no está (desarrollo del panel solo), queda el modo apikey.
 */
import path from 'node:path';
import { pathToFileURL } from 'node:url';

export type ModoAuth = 'chatgpt' | 'apikey';
export interface EstadoAuth { modo: ModoAuth; lista: boolean; mensaje: string | null }

/** Lo que el panel usa de Codex. Las pruebas pasan uno falso. */
export interface MotorCodex {
  estado(): EstadoAuth;
  /** Respuesta JSON que cumple `esquema`. Lanza un Error con el motivo en palabras simples (y `causa`). */
  pedirJson(p: { instrucciones: string; entrada: string; esquema: Record<string, unknown> }): Promise<string>;
  /**
   * Una foto con la herramienta de imágenes de Codex y la suscripción de ChatGPT: PNG de `ancho`×`alto`.
   * Lanza un Error en palabras simples con `causa` y `sinRespaldo` (sesión o límite del plan: no pasar a la clave).
   */
  crearImagen?(p: { prompt: string; referencias: { nombre: string; datos: Buffer }[]; ancho: number; alto: number }): Promise<{ png: Buffer; prompt?: string }>;
}

/** Carga el motor del agente (agente/src/texto.ts) o null si no está. */
export async function cargarMotorCodex(raiz: string, log: (m: string) => void = () => {}): Promise<MotorCodex | null> {
  try {
    const mod = await import(pathToFileURL(path.join(raiz, 'agente', 'src', 'texto.ts')).href);
    if (typeof mod.pedirJson !== 'function' || typeof mod.estadoAuth !== 'function') return null;
    const motor: MotorCodex = { estado: () => mod.estadoAuth(), pedirJson: p => mod.pedirJson(p) };
    try {
      const img = await import(pathToFileURL(path.join(raiz, 'agente', 'src', 'imagenes.ts')).href);
      if (typeof img.crearImagen === 'function') motor.crearImagen = p => img.crearImagen(p);
    } catch (e) {
      log(`No pude cargar las fotos con Codex (${(e as Error).message.split('\n')[0]}): las fotos con IA solo usan la clave de la API.`);
    }
    return motor;
  } catch (e) {
    log(`No pude cargar Codex del agente (${(e as Error).message.split('\n')[0]}): el cuestionario solo usa la clave de la API.`);
    return null;
  }
}
