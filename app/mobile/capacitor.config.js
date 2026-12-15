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
    // Con l'Apple ID gratuito le notifiche push non sono permesse: l'app iOS non include quel plugin. La vibrazione
    // leggera (Haptics) non chiede permessi e c'è anche su iOS.
    includePlugins: ['@capacitor/haptics'],
    // Il margine della pagina lo decide PicusViewController (CapacitorView.swift): sotto la barra di stato sì, sopra
    // la barretta della Home no, così la pagina arriva fino al bordo basso.
    contentInset: 'never'
  },
  plugins: {
    // Gli avvisi di Firebase usano il canale «notifiche» creato da MainActivity.
    PushNotifications: { presentationOptions: [] },
    // Letto da MainActivity: da qui l'app Android scarica versione.json.
    AggiornamentiPicus: { indirizzo: aggiornamenti }
  }
};
