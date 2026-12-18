#!/usr/bin/env bash
# SSM antepone estas funciones a los dos scripts remotos. Ambos definen env_get y esperar_sano.

inicio_agente() {
  # Este trabajador no tiene HTTP. En un bucle de reinicios conserva el id pero cambia StartedAt.
  local id
  id=$(docker compose ps -q conversation-agente) || return 1
  [ -n "$id" ] || return 1
  docker inspect --format '{{if and .State.Running (not .State.Restarting)}}{{.State.StartedAt}}{{end}}' "$id"
}

arrancar_bot() {
  # También al pasar a apagado se reconcilia el contenedor anterior. En ese modo Compose lo deja salir con 0.
  docker compose up -d conversation-api conversation-worker conversation-agente "$@" || return 1
  esperar_sano conversation-api || { echo "!! conversation-api no quedó sana"; return 1; }
  case "$(env_get CONVERSATION_AGENTE_MODO)" in
    ""|apagado) return 0 ;;
  esac

  local inicio
  inicio=$(inicio_agente) || inicio=""
  if [ -n "$inicio" ]; then
    sleep 10
    if [ "$(inicio_agente)" = "$inicio" ]; then
      echo "-- conversation-agente en marcha sin reinicios"
      return 0
    fi
  fi
  echo "!! conversation-agente no arrancó o se reinició durante la comprobación"
  return 1
}

actualizar_bot() {
  local anterior=$1
  if arrancar_bot; then return 0; fi
  docker compose logs --tail 40 conversation-api conversation-agente || true
  if [ -n "$anterior" ]; then
    echo "-- volviendo a la imagen anterior del bot"
    if docker tag "$anterior" renaser-conversation:local && arrancar_bot; then
      echo "-- imagen anterior del bot restaurada y comprobada"
    else
      echo "!! tampoco se pudo restaurar el bot anterior. Se necesita intervención manual."
    fi
  else
    echo "!! no hay una imagen anterior del bot para restaurar"
  fi
  return 1
}
