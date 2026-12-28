/** Las flechas recorren unos cuadros en renglones; hacia arriba y abajo, al más cercano del renglón de al lado. `alSalir`: no hay renglón encima. */
export function moverConFlechas(e: KeyboardEvent, botones: readonly HTMLElement[], alSalir?: () => void): void {
  const paso = ({ ArrowRight: 1, ArrowLeft: -1, ArrowDown: 1, ArrowUp: -1 } as Record<string, number>)[e.key];
  if (!paso) return;
  e.preventDefault();
  const i = botones.indexOf(e.target as HTMLElement);
  if (i < 0) return botones[0]?.focus();
  if (e.key === 'ArrowRight' || e.key === 'ArrowLeft') return botones[i + paso]?.focus();
  const aqui = botones[i].getBoundingClientRect();
  let mejor: HTMLElement | null = null;
  let renglon = 0;
  let lejos = Infinity;
  for (let j = i + paso; botones[j]; j += paso) {
    const caja = botones[j].getBoundingClientRect();
    if (Math.abs(caja.top - aqui.top) < 2) continue;
    if (!mejor) renglon = caja.top;
    else if (Math.abs(caja.top - renglon) > 2) break;
    const d = Math.abs(caja.left - aqui.left);
    if (d < lejos) [mejor, lejos] = [botones[j], d];
  }
  if (mejor) mejor.focus();
  else if (paso < 0) alSalir?.();
}
