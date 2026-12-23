/**
 * Lo que se dejó a medio escribir en cada chat (spec 052), como en WhatsApp. Vive en esta pestaña (`sessionStorage`):
 * aguanta recargar la página y se borra al cerrarla, para no dejar textos de clientes en un equipo compartido.
 */
export const CLAVE_BORRADORES = 'crm.borradores';

export function leerBorradores(almacen: () => Storage = () => sessionStorage): Record<string, string> {
  try {
    const crudo: unknown = JSON.parse(almacen().getItem(CLAVE_BORRADORES) ?? '{}');
    if (!crudo || typeof crudo !== 'object' || Array.isArray(crudo)) return {};
    return Object.fromEntries(Object.entries(crudo).filter((e): e is [string, string] => typeof e[1] === 'string' && !!e[1].trim()));
  } catch {
    return {};
  }
}

/** Se cerró la sesión: no queda nada de los clientes en este equipo. */
export function olvidarBorradores(almacen: () => Storage = () => sessionStorage): void {
  try {
    almacen().removeItem(CLAVE_BORRADORES);
  } catch {
    // Sin almacenamiento no había nada guardado.
  }
}

/** Los borradores con este cambiado; sin texto, se quita. Si el navegador no deja guardar, siguen en memoria. */
export function guardarBorrador(
  actuales: Record<string, string>,
  id: string,
  texto: string,
  almacen: () => Storage = () => sessionStorage,
): Record<string, string> {
  const { [id]: _, ...resto } = actuales;
  const nuevos = texto ? { ...resto, [id]: texto } : resto;
  try {
    almacen().setItem(CLAVE_BORRADORES, JSON.stringify(nuevos));
  } catch {
    // Modo privado o sin espacio: el borrador vale mientras la pantalla siga abierta.
  }
  return nuevos;
}
