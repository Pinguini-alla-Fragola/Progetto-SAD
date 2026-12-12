import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { inSerie, mostraContatoreVoce } from './contatori.js';

function testoAccessibile(numero) {
    return numero === 1 ? '1 comunicazione da confermare' : numero + ' comunicazioni da confermare';
}

/**
 * Mostra accanto alla voce «Comunicazioni» quante comunicazioni ricevute aspettano la conferma di ricezione.
 * Aprire una comunicazione la toglie dal conteggio solo se il Banco ha scelto la conferma all'apertura; altrimenti
 * serve il pulsante «Confermo la lettura».
 * Il conteggio si aggiorna all'apertura della pagina, quando si entra nella sezione e a ogni segnale sulle
 * comunicazioni (#441), così una comunicazione arrivata nel frattempo compare senza ricaricare la pagina.
 */
function avvia(voce, altre) {
    const aggiorna = inSerie(async ({ automatica }) => {
        const { daConfermare } = await api('/api/comunicazioni/da-confermare', { automatica });
        for (const mostrata of [voce, ...altre]) mostraContatoreVoce(mostrata, daConfermare, testoAccessibile(daConfermare));
    }, 'Contatore delle comunicazioni non disponibile');
    voce.addEventListener('click', aggiorna);
    document.addEventListener('comunicazioni:ricezione-confermata', aggiorna);
    window.addEventListener('hashchange', () => {
        if (location.hash === voce.hash) void aggiorna();
    });
    // La prima lettura parte quando il server segue già la pagina, così all'apertura il contatore si legge una volta.
    iscrivi('comunicazioni', aggiorna, { primaLettura: true });
}

/**
 * Il contatore delle comunicazioni da confermare accanto alla voce del menu e, sul telefono, alla voce della barra
 * in basso (barra-schede.js), che al tocco passa per la voce del menu.
 */
export function avviaNotificheComunicazioni(voce = document.querySelector('.area-nav a[href="#comunicazioni"]'),
    altre = [...document.querySelectorAll('.barra-schede a[href="#comunicazioni"]')]) {
    if (voce) avvia(voce, altre);
}
