/**
 * Nombre del archivo que manda el servidor en `Content-Disposition`. Vive aparte para que la bandeja
 * (que carga al inicio) no arrastre todo el cliente de campañas.
 */

/** `attachment; filename="riqueza-hero-negro-v2.html"` → `riqueza-hero-negro-v2.html`. Admite `filename*=UTF-8''…`. */
export function nombreDeDescarga(cabecera: string | null): string | null {
  if (!cabecera) return null;
  const extendido = cabecera.match(/filename\*\s*=\s*(?:UTF-8|utf-8)''([^;]+)/);
  if (extendido) {
    try {
      return decodeURIComponent(extendido[1].trim().replace(/^"|"$/g, ''));
    } catch {
      /* se intenta con el simple */
    }
  }
  const simple = cabecera.match(/filename\s*=\s*"([^"]+)"|filename\s*=\s*([^;]+)/);
  const nombre = (simple?.[1] ?? simple?.[2])?.trim();
  return nombre || null;
}
