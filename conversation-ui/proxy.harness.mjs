// Proxy de la bandeja hacia la API del trabajo del harness (ng serve --proxy-config proxy.harness.mjs).
// proxy.conf.json sigue siendo el de desarrollo (127.0.0.1:8010). Aquí el destino es obligatorio:
// sin CONVERSATION_API_URL no arranca, para no caer en la API de otro entorno.
const destino = process.env.CONVERSATION_API_URL;
if (!destino) {
  throw new Error('Define CONVERSATION_API_URL con la API del trabajo');
}

export default {
  '/v1/**': { target: destino, secure: false, changeOrigin: false },
  '/health/**': { target: destino, secure: false, changeOrigin: false },
};
