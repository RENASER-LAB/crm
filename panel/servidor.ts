/**
 * Arranca el panel en http://localhost:8790.
 *   PUERTO=…              otro puerto
 *   RN_GENERADOR=simulado no llama al agente: recorre las etapas y deja páginas de muestra
 *   RN_RAIZ=…             otra raíz de repositorio (pruebas)
 */
import './src/env.ts';
import { crearApp } from './src/app.ts';

const puerto = Number(process.env.PUERTO ?? 8790);
const { app, esSimulado } = await crearApp({ log: process.env.RN_LOG !== '0', raiz: process.env.RN_RAIZ || undefined, msSimulador: process.env.RN_SIMULADOR_MS ? Number(process.env.RN_SIMULADOR_MS) : undefined });
await app.listen({ port: puerto, host: process.env.HOST ?? '127.0.0.1' });
console.log(`\nPanel listo en http://localhost:${puerto}${esSimulado() ? '  (generador simulado: no se llama a la IA)' : ''}\n`);
