// Datos únicos por corrida: así las corridas no chocan entre sí en la base de desarrollo.
// Se ejecuta en el motor JS de Maestro (no en el navegador).
var ahora = Date.now();
output.sufijo = String(ahora).slice(-7);

function dosCifras(n) { return (n < 10 ? '0' : '') + n; }
// Lo que se teclea en un <input type="date">: mm dd aaaa, sin separadores. Aunque Chrome lo pinte
// dd/mm/aaaa (locale es), el sendKeys de ChromeDriver lo interpreta en orden estadounidense
// (comprobado: «05032027» queda 03/05/2027 y «12152026» queda 15/12/2026).
function paraTeclear(d) { return dosCifras(d.getMonth() + 1) + dosCifras(d.getDate()) + d.getFullYear(); }

// Dos fechas futuras (a 60 y 61 días): lejos de «hoy en Lima» y del cambio de día UTC.
var f1 = new Date(ahora + 60 * 86400000);
var f2 = new Date(ahora + 61 * 86400000);
output.fecha1 = paraTeclear(f1);
output.fecha2 = paraTeclear(f2);
output.dia1 = String(f1.getDate());
output.dia2 = String(f2.getDate());
