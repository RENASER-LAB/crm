#!/usr/bin/env python3
"""
Comprueba que el SMTP del correo de entradas responde y autentica.

Lee las variables de .env y hace el mismo saludo que hace la aplicación:
conectar, STARTTLS y login. Da la respuesta en dos segundos, en vez de tener que
levantar todo el backend para descubrir que la contraseña está mal.

Uso:
    python3 tools/probar-smtp.py            # solo comprueba la conexión
    python3 tools/probar-smtp.py destino@correo.com   # además manda una prueba

No imprime la contraseña ni la guarda en ninguna parte.
"""
import os, pathlib, smtplib, ssl, sys
from email.message import EmailMessage

def cargar_env(ruta=".env"):
    archivo = pathlib.Path(ruta)
    if not archivo.exists():
        salir(f"No encuentro {ruta}. Créalo a partir de .env.example.")
    for linea in archivo.read_text(encoding="utf8").splitlines():
        linea = linea.strip()
        if not linea or linea.startswith("#") or "=" not in linea:
            continue
        clave, valor = linea.split("=", 1)
        os.environ.setdefault(clave.strip(), valor.strip())

def salir(mensaje):
    print(f"  ✗ {mensaje}")
    sys.exit(1)

cargar_env()
host = os.environ.get("MAIL_HOST", "")
puerto = int(os.environ.get("MAIL_PORT", "587"))
usuario = os.environ.get("MAIL_USERNAME", "")
clave = os.environ.get("MAIL_PASSWORD", "")
remitente = os.environ.get("CORREO_REMITENTE", "")

print(f"  servidor   {host}:{puerto}")
print(f"  cuenta     {usuario}")
print(f"  remitente  {remitente}")

if not clave:
    salir("MAIL_PASSWORD está vacío en .env. Pega ahí la contraseña de aplicación.")
if " " in clave:
    print("  · la contraseña lleva espacios; Google los muestra en grupos de 4 pero van sin ellos")
    clave = clave.replace(" ", "")
if usuario and remitente and usuario.lower() != remitente.lower():
    # Gmail no deja falsear el "De:": o coincide, o reescribe la cabecera.
    print(f"  · OJO: CORREO_REMITENTE no es la cuenta que autentica. En Gmail tienen que coincidir.")

try:
    with smtplib.SMTP(host, puerto, timeout=10) as s:
        s.ehlo()
        s.starttls(context=ssl.create_default_context())
        s.ehlo()
        s.login(usuario, clave)
        print("  ✓ conexión y autenticación correctas")

        destino = sys.argv[1] if len(sys.argv) > 1 else None
        if destino:
            m = EmailMessage()
            m["From"] = f"{os.environ.get('CORREO_NOMBRE_REMITENTE', 'RENASER')} <{remitente or usuario}>"
            m["To"] = destino
            m["Subject"] = "Prueba de envío · RENASER"
            m.set_content("Si lees esto, el SMTP de las entradas funciona.")
            s.send_message(m)
            print(f"  ✓ prueba enviada a {destino} — revisa también la carpeta de spam")
except smtplib.SMTPAuthenticationError:
    salir("Google rechazó la contraseña. Tiene que ser una CONTRASEÑA DE APLICACIÓN\n"
          "    (Cuenta de Google → Seguridad → Verificación en 2 pasos → Contraseñas de\n"
          "    aplicación), no la del correo. Y la cuenta necesita la verificación en 2 pasos.")
except (TimeoutError, OSError) as e:
    salir(f"No se pudo conectar con {host}:{puerto} — {e}")
