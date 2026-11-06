# Generador de landings (specs/010-generador-landings del CRM): el panel (Fastify), el agente diseñador
# (Codex de OpenAI, @openai/codex-sdk) y el sitio (Astro), con Chromium para la revisión automática (Playwright).
# El binario de Codex (y su bubblewrap) llega con npm ci en agente/ (@openai/codex-linux-x64 o -arm64).
# Contexto: esta carpeta. docker build -f landing-service/Dockerfile -t renaser-landings:local landing-service
FROM node:22-bookworm-slim

# git: Codex lo usa si lo encuentra; ffmpeg: videos de los eventos; DejaVu: textos de la hoja de fotos (sharp).
RUN apt-get update \
 && apt-get install -y --no-install-recommends ca-certificates git ffmpeg fonts-dejavu-core \
 && rm -rf /var/lib/apt/lists/*

ENV PLAYWRIGHT_BROWSERS_PATH=/ms-playwright \
    HOST=0.0.0.0 \
    PUERTO=8790 \
    RN_LOG=1
WORKDIR /app

# Dependencias primero: cambian poco y la capa se reutiliza. Los paquetes usan contratos con file:../contratos.
COPY contratos/package.json contratos/package-lock.json contratos/
COPY sitio/package.json sitio/package-lock.json sitio/
COPY agente/package.json agente/package-lock.json agente/
COPY panel/package.json panel/package-lock.json panel/
RUN for p in contratos sitio agente panel; do (cd $p && npm ci --no-audit --no-fund --loglevel=error) || exit 1; done \
 && cd agente && npx playwright install --with-deps chromium \
 && node -e "import('@openai/codex-sdk').then(()=>console.log('codex-sdk ok'))" \
 && find node_modules/@openai -path '*/bin/codex' -type f -exec {} --version \; \
 && rm -rf /root/.npm /var/lib/apt/lists/*

COPY . .

# Lo que el panel escribe y tiene que sobrevivir a una imagen nueva va en volúmenes (deploy/compose.yaml):
# sitio/src/eventos, trabajo, salida y marca. La primera vez se llenan con lo que trae la imagen.
EXPOSE 8790
HEALTHCHECK --interval=30s --timeout=5s --start-period=40s CMD node -e "fetch('http://127.0.0.1:8790/api/estado').then(r=>process.exit(r.ok?0:1)).catch(()=>process.exit(1))"
WORKDIR /app/panel
CMD ["npm", "start"]
