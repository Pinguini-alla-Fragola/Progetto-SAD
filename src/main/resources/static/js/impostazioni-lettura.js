import { iscrivi } from './aggiornamenti.js';
import { collegaLevaImpostazione } from './apertura-impostazioni.js';
import { dalGiorno, formattaDataOra } from './formato-data.js';

const byId = id => document.getElementById(id);

/** {@return da quando vale la scelta, se è stata cambiata: la levetta dice già se la conferma è all'apertura} */
export function descriviLettura({ confermaAllApertura, aggiornataIl }) {
    if (!aggiornataIl) return '';
    return `${confermaAllApertura ? 'Accesa' : 'Spenta'} ${dalGiorno(formattaDataOra(aggiornataIl))}`;
}

/**
 * Collega la scheda «Conferma di lettura» delle impostazioni del Banco: una levetta, accesa per confermare la lettura
 * all'apertura, spenta per il pulsante. Si cambia senza dialog, perché si può sempre tornare indietro.
 *
 * @param {{segui?: typeof iscrivi}} [dipendenze] iscrizione agli aggiornamenti, sostituibile nei test
 */
export function initLetturaBanco({ segui = iscrivi } = {}) {
    const pannello = byId('impostazioni-lettura');
    if (!pannello) return undefined;
    const stato = byId('stato-lettura');
    return collegaLevaImpostazione({
        pannello,
        endpoint: '/api/comunicazioni/lettura',
        nodi: { leva: byId('leva-lettura'), riprova: byId('riprova-lettura'), esito: byId('lettura-esito') },
        accesa: ({ confermaAllApertura }) => confermaAllApertura,
        corpo: (confermaAllApertura, versioneRecord) => ({ confermaAllApertura, versioneRecord }),
        mostra: letta => { stato.textContent = descriviLettura(letta); },
        nascondi: () => { stato.textContent = ''; },
        segui
    });
}
