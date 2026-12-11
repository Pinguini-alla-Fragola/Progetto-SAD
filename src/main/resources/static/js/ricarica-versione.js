// Caricato nella testata, prima dei moduli. Una pagina aperta prima di un rilascio chiede i moduli della sua versione,
// che il server non ha più (404): il modulo che non si carica fa ricaricare la pagina, che torna con i moduli della
// versione nuova invece di mescolarli con quelli vecchi. Vale per i moduli della pagina e per quelli che l'avvio
// importa dopo, con import(): sia quando nessuno gestisce l'errore sia quando chi importava lo gestisce e lo annuncia
// (evento picus:errore-gestito, registro-errori.js). Al più una volta al minuto, così una rete assente o un server
// fermo non ricaricano la pagina all'infinito.
(() => {
    const CHIAVE = 'picus.ricaricaVersione';
    const INTERVALLO = 60_000;
    // Il testo dell'errore di import() cambia da un browser all'altro.
    const MODULO_MANCANTE = /dynamically imported module|module script failed/i;

    const ricarica = () => {
        try {
            if (Date.now() - Number(sessionStorage.getItem(CHIAVE)) < INTERVALLO) return;
            sessionStorage.setItem(CHIAVE, String(Date.now()));
        } catch {
            return;
        }
        location.reload();
    };

    addEventListener('error', evento => {
        const script = evento.target;
        if (script instanceof HTMLScriptElement && script.type === 'module') ricarica();
    }, true);
    const seModuloMancante = causa => {
        if (causa instanceof TypeError && MODULO_MANCANTE.test(causa.message)) ricarica();
    };
    addEventListener('unhandledrejection', evento => seModuloMancante(evento.reason));
    addEventListener('picus:errore-gestito', evento => seModuloMancante(evento.detail));
})();
