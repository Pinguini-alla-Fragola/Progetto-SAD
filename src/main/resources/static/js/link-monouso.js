import { messaggioErrore, mostraEsito } from './esiti-form.js';

/**
 * Parti comuni alle pagine dei link monouso, l'attivazione dell'account e il recupero della password: lettura del
 * token, verifica del link all'apertura, messaggi d'errore ed esito della pagina.
 */

/** Il limite superato può essere quello di pochi minuti o quello di un giorno: il testo non promette un tempo. */
const ATTESA_LIMITE = 'Riprova più tardi.';
const RICHIESTA_NON_INVIATA = 'Richiesta non inviata. Riprova tra qualche minuto.';
const VERIFICA_NON_CONFERMATA = 'Verifica del link non confermata. Riprova.';

/**
 * Token dei link monouso di attivazione e di recupero della password.
 *
 * Il link porta il token nel frammento (`#token=...`), che il browser non invia al server: non finisce nei log
 * di accesso né nell'header Referer. Un token nella query string non vale.
 *
 * L'indirizzo viene ripulito subito, frammento e query string, così il token non resta nella cronologia né nella
 * barra degli indirizzi.
 */
export function leggiTokenDelLink(posizione = location, cronologia = history) {
    const token = new URLSearchParams(posizione.hash.slice(1)).get('token');
    if (posizione.hash || posizione.search) {
        cronologia.replaceState(null, '', posizione.pathname);
    }
    return token && token.trim() ? token : null;
}

/**
 * Messaggi d'errore della pagina. Il server dà già un messaggio leggibile; il limite di richieste ha il suo testo,
 * perché non dura un minuto.
 *
 * @param {string} limite cosa ha superato chi scrive, in minuscolo: «hai chiesto troppi link per questo indirizzo»
 * @returns {{descriviErrore: (causa: any) => string, descriviRichiestaNonInviata: (causa: any) => string}}
 */
export function messaggiDelLink(limite) {
    return {
        descriviErrore(causa) {
            if (causa?.stato === 429) return `${limite[0].toUpperCase()}${limite.slice(1)}. ${ATTESA_LIMITE}`;
            return messaggioErrore(causa);
        },
        /**
         * Richiesta di un link che non è partita: un'email da correggere ha il testo del server, il limite il suo; per
         * servizio occupato, errore del server o rete basta dire che la richiesta non è stata inviata.
         */
        descriviRichiestaNonInviata(causa) {
            if (causa?.stato === 429) return `Richiesta non inviata: ${limite}. ${ATTESA_LIMITE}`;
            if (causa?.stato === 400) return messaggioErrore(causa);
            return RICHIESTA_NON_INVIATA;
        }
    };
}

/** Scrive l'esito della pagina nel riquadro: rosso se è un errore, verde se no. */
export function scriviEsito(esito, testo, errore = false) {
    mostraEsito(esito, testo, { errore });
}

/**
 * Verifica il link all'apertura della pagina. Un link valido apre la scelta della password; uno scaduto, già usato
 * o inventato ha l'avviso «link-non-valido»; il limite di tentativi ha l'avviso «troppi-tentativi». Errori di rete,
 * del server o del limite non dicono nulla sul link: il token resta in memoria finché il server non lo dichiara non
 * valido, così «Riprova la verifica» la ripete senza riaprire l'email. Il token non va nel documento, nell'URL o
 * nello storage.
 *
 * @param {object} pagina
 * @param {(token: string) => Promise<object>} pagina.verifica chiede al server se il token vale: `{ valido, ... }`
 * @param {(token: string, risposta: object) => void} pagina.valido apre la scelta della password
 * @param {(id: string) => void} pagina.avviso mostra l'avviso con l'id indicato
 * @param {(testo: string, errore?: boolean) => void} pagina.esito scrive l'esito della pagina
 * @param {(causa: any) => string} pagina.descriviErrore messaggio per un errore della verifica
 */
export async function collegaVerificaDelLink({ verifica, valido, avviso, esito, descriviErrore }) {
    const riprova = document.getElementById('riprova-verifica');
    const pulsante = document.getElementById('pulsante-riprova-verifica');
    let daVerificare = leggiTokenDelLink();

    async function verificaLink() {
        esito('');
        document.getElementById('troppi-tentativi').hidden = true;
        const token = daVerificare;
        try {
            const risposta = await verifica(token);
            if (risposta?.valido !== true && risposta?.valido !== false) {
                esito(VERIFICA_NON_CONFERMATA, true);
                riprova.hidden = false;
                return;
            }
            riprova.hidden = true;
            daVerificare = null;
            if (risposta.valido) valido(token, risposta);
            else avviso('link-non-valido');
        } catch (causa) {
            if (causa?.stato === 429) avviso('troppi-tentativi');
            else esito(descriviErrore(causa), true);
            riprova.hidden = false;
        }
    }

    pulsante?.addEventListener('click', async () => {
        if (pulsante.disabled || !daVerificare) return;
        pulsante.disabled = true;
        try {
            await verificaLink();
        } finally {
            pulsante.disabled = false;
        }
    });

    if (daVerificare) await verificaLink();
}
