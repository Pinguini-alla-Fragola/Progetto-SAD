import { api } from './area-client.js';
import { inSerie, mostraContatoreVoce, quandoTornaVisibile } from './contatori.js';

function testoAccessibile(numero) {
    return numero === 1 ? '1 comunicazione da confermare' : numero + ' comunicazioni da confermare';
}

/**
 * Mostra accanto alla voce «Comunicazioni» quante comunicazioni ricevute aspettano la conferma di ricezione.
 * Aprire una comunicazione non la toglie dal conteggio: serve il pulsante «Confermo la ricezione».
 * Il conteggio si aggiorna all'apertura della pagina, quando si entra nella sezione e quando la scheda del
 * browser torna visibile, così una comunicazione arrivata nel frattempo compare senza ricaricare la pagina.
 */
function avvia(voce) {
    const aggiorna = inSerie(async () => {
        const { daConfermare } = await api('/api/comunicazioni/da-confermare');
        mostraContatoreVoce(voce, daConfermare, testoAccessibile(daConfermare));
    }, 'Contatore delle comunicazioni non disponibile');
    voce.addEventListener('click', aggiorna);
    document.addEventListener('comunicazioni:ricezione-confermata', aggiorna);
    window.addEventListener('hashchange', () => {
        if (location.hash === voce.hash) void aggiorna();
    });
    quandoTornaVisibile(aggiorna);
    void aggiorna();
}

/** Il contatore delle comunicazioni da confermare accanto alla voce del menu. */
export function avviaNotificheComunicazioni(voce = document.querySelector('.area-nav a[href="#comunicazioni"]')) {
    if (voce) avvia(voce);
}
