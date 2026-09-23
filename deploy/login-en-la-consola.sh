#!/usr/bin/env bash
# Una sola vez, DESPUES de desplegar la version con /login: la clave la pide la consola.
#   INSTANCIA=i-xxxxxxxx ./deploy/login-en-la-consola.sh
exec "$(dirname "$0")/ejecutar-en-instancia.sh" "$(dirname "$0")/login-en-la-consola.remoto.sh"
