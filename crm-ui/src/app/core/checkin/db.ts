import { DBSchema, IDBPDatabase, openDB } from 'idb';

const NOMBRE_DB = 'crm-puerta';
const VERSION = 1;

export interface EscaneoPendiente {
  /** Autoincremental. Conserva el orden de llegada al sincronizar. */
  id?: number;
  token: string;
  dispositivoId: string;
  /** ISO. La hora real del escaneo, no la del envío. */
  escaneadoEn: string;
  intentos: number;
}

export interface EscaneoLocal {
  /** ticketId (`t` del payload). Es la clave de unicidad del escaneo. */
  ticketId: string;
  escaneadoEn: string;
  /** Solo se sabe si alguna vez respondió el servidor: el token no lleva PII. */
  nombre?: string;
}

interface EsquemaPuerta extends DBSchema {
  cola: { key: number; value: EscaneoPendiente };
  escaneados: { key: string; value: EscaneoLocal };
  config: { key: string; value: unknown };
}

let promesaDb: Promise<IDBPDatabase<EsquemaPuerta>> | null = null;

/**
 * Abre la base del dispositivo.
 *
 * Puede fallar en navegación privada o con el almacenamiento bloqueado. Quien
 * llama decide qué hacer: en la puerta, no poder persistir es algo que hay que
 * avisar en pantalla, no tragarse en silencio.
 */
export function abrirDb(): Promise<IDBPDatabase<EsquemaPuerta>> {
  promesaDb ??= openDB<EsquemaPuerta>(NOMBRE_DB, VERSION, {
    upgrade(db) {
      db.createObjectStore('cola', { keyPath: 'id', autoIncrement: true });
      db.createObjectStore('escaneados', { keyPath: 'ticketId' });
      db.createObjectStore('config');
    },
  }).catch((error) => {
    promesaDb = null; // que un reintento pueda volver a abrirla
    throw error;
  });

  return promesaDb;
}
