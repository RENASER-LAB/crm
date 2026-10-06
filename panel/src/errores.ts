/** Error con código HTTP y mensaje para mostrar tal cual en el panel. */
export class ErrorPanel extends Error {
  constructor(public codigo: number, mensaje: string, public detalles: string[] = []) { super(mensaje); }
}
