/* El panel dentro de la consola del CRM (sección «Landings»). La consola lo abre en un iframe con
   ?consola=1&tema=claro|oscuro&acento=<hex>: aquí se toma su tema y su color, y se habla con ella por
   postMessage (mensajes { rn: 'generador', tipo, … }):
   - al panel: «ruta» cada vez que cambia el #/… (la consola lo guarda en su URL para volver al mismo lugar),
     «navegar» para ir a una pantalla de la consola (la variante del CRM) sin abrir otra pestaña y
     «cambios» con lo que no se guardó, cuando la consola pregunta antes de salir.
   - a la consola: «¿cambios?». Solo se responde a la ventana que abrió el panel. */

const q = new URLSearchParams(location.search);
export const enConsola = q.has('consola') && window.parent !== window;

/** #1d4ed8 → [29, 78, 216]; null si no es un color en hex. */
const rgb = hex => /^#[0-9a-f]{6}$/i.test(hex) ? [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16)) : null;

if (enConsola) {
  const raiz = document.documentElement;
  raiz.dataset.consola = '';
  // La letra de la consola (Geist), que también está en Google Fonts.
  const letra = document.createElement('link');
  letra.rel = 'stylesheet';
  letra.href = 'https://fonts.googleapis.com/css2?family=Geist:wght@400..800&display=swap';
  document.head.append(letra);
  raiz.dataset.theme = q.get('tema') === 'oscuro' ? 'dark' : 'light';
  const c = rgb(q.get('acento') ?? '');
  if (c) {
    // Texto sobre el acento: blanco salvo que el acento sea claro (como el gris del tema oscuro).
    const claro = (0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2]) / 255 > 0.6;
    raiz.style.setProperty('--accent', q.get('acento'));
    raiz.style.setProperty('--accent-ink', claro ? '#111113' : '#ffffff');
    raiz.style.setProperty('--accent-soft', `rgba(${c.join(',')},.12)`);
  }
}

const aConsola = mensaje => { if (enConsola) window.parent.postMessage({ rn: 'generador', ...mensaje }, '*'); };

/** Ir a una pantalla de la consola, como /variantes/<id>. */
export const navegarConsola = ruta => aConsola({ tipo: 'navegar', ruta });

/** `hayCambios()` dice si hay algo sin guardar: la consola lo pregunta antes de salir de «Landings». */
export function conectar({ hayCambios }) {
  if (!enConsola) return;
  let ultima = null;
  const avisarRuta = () => { if (location.hash !== ultima) { ultima = location.hash; aConsola({ tipo: 'ruta', hash: location.hash }); } };
  window.addEventListener('hashchange', avisarRuta);
  // El panel cambia el #/… con history.replaceState, que no avisa con hashchange.
  for (const m of ['pushState', 'replaceState']) {
    const original = history[m].bind(history);
    history[m] = (...args) => { original(...args); avisarRuta(); };
  }
  avisarRuta();
  window.addEventListener('message', ev => {
    if (ev.source !== window.parent || ev.data?.rn !== 'generador') return;
    if (ev.data.tipo === '¿cambios?') aConsola({ tipo: 'cambios', id: ev.data.id, hay: !!hayCambios() });
  });
  // Los enlaces a la consola (data-consola-ruta) se abren en la consola, no en otra pestaña.
  document.addEventListener('click', ev => {
    const a = ev.target.closest?.('a[data-consola-ruta]');
    if (!a) return;
    ev.preventDefault();
    navegarConsola(a.dataset.consolaRuta);
  });
}

/** El atributo para un enlace a la consola: su ruta, sacada de la URL completa (https://crm…/variantes/x). */
export function rutaConsola(url) {
  try { return ` data-consola-ruta="${new URL(url).pathname}"`; } catch { return ''; }
}
