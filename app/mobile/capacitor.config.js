// Configurazione di Capacitor. L'indirizzo di PICUS e quello degli aggiornamenti stanno in
// app/configurazione.json, lo stesso file che usa l'app desktop.
const { indirizzo, aggiornamenti } = require('../configurazione.json');
const { version } = require('./package.json');

module.exports = {
  appId: 'it.unina.picus.app',
  appName: 'PICUS',
  webDir: 'www',
  server: {
    url: indirizzo,
    errorPath: 'non-raggiungibile.html'
  },
  android: {
    appendUserAgent: `PICUS-App/${version} (Android)`
  },
  ios: {
    appendUserAgent: `PICUS-App/${version} (iOS)`,
    contentInset: 'automatic'
  },
  plugins: {
    // Letto da MainActivity: da qui l'app Android scarica versione.json.
    AggiornamentiPicus: { indirizzo: aggiornamenti }
  }
};
