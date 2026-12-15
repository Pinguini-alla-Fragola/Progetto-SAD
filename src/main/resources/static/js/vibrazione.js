/*
 * Vibrazione leggera dell'app per telefono, con il plugin Haptics di Capacitor (app/mobile). Nel browser, e nelle
 * versioni dell'app senza il plugin, non fa nulla: la pagina si comporta come prima.
 */

/**
 * Un colpo leggero, come quello delle app native quando si cambia scheda o un'azione riesce.
 *
 * @param {object} finestra la finestra della pagina, sostituibile nei test
 */
export function vibraLeggero(finestra = globalThis) {
    // Tutto il ponte con l'app sta nel blocco protetto, anche il controllo del plugin: una vibrazione mancata non
    // deve fermare l'azione che l'ha chiesta, né il cambio di sezione né il ritorno del pulsante com'era.
    try {
        const capacitor = finestra.Capacitor;
        if (!capacitor?.isPluginAvailable?.('Haptics')) return;
        capacitor.Plugins?.Haptics?.impact?.({ style: 'LIGHT' })?.catch?.(() => {});
    } catch {
        // Il ponte non risponde: si continua senza vibrare.
    }
}
