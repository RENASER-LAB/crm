/**
 * Carga las claves del archivo .env de la raíz del repositorio (no se versiona; ver .env.example).
 * Se importa primero en cada punto de entrada. Las variables ya definidas en el entorno ganan.
 */
import { existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const archivo = fileURLToPath(new URL('../../.env', import.meta.url));
if (existsSync(archivo)) process.loadEnvFile(archivo);
