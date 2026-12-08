import { api, esci } from './area-client.js';
import { collegaPannelloTestata } from './pannello-testata.js';

/** API dell'interfaccia dell'account: GET la legge, PUT {tema, aspetto} la salva e risponde con lo stesso corpo. */
export const API_TEMA = '/api/account/tema';

/** Le due scelte dell'interfaccia: ognuna è un attributo di <html> e un campo del corpo dell'API. */
const SCELTE = ['tema', 'aspetto'];

function salvaInterfaccia(scelta) {
    return api(API_TEMA, { method: 'PUT', body: scelta });
}

/**
 * Menu dell'account nella testata (#380): tema e aspetto applicati subito e salvati sull'account, uscita. Le pagine
 * senza menu, come quelle prima dell'accesso, restano come sono.
 *
 * @param {Document} doc pagina con il menu
 * @param {{salva?: (scelta: {tema: string, aspetto: string}) => Promise<unknown>, esci?: () => Promise<void>,
 *          finestra?: Window}} dipendenze salvataggio dell'interfaccia, uscita e finestra, sostituibili nei test
 */
export function collegaMenuAccount(doc = document,
    { salva = salvaInterfaccia, esci: uscita = esci, finestra = window } = {}) {
    const pannello = doc.getElementById('menu-account');
    if (!pannello) return;
    for (const foto of doc.querySelectorAll('.account-cerchio [data-foto-account]')) {
        const mostraInizialiSeMancaFoto = () => {
            if (foto.complete && !foto.naturalWidth) foto.hidden = true;
        };
        foto.addEventListener('error', mostraInizialiSeMancaFoto);
        mostraInizialiSeMancaFoto();
    }
    const esito = pannello.querySelector('[data-esito-menu]');
    collegaPannelloTestata(pannello, finestra);
    collegaInterfaccia(pannello.querySelector('[data-interfaccia]'), doc.documentElement, esito, salva);
    collegaUscita(pannello.querySelector('[data-esci]'), esito, uscita);
}

function sceltaDi(radice) {
    return Object.fromEntries(SCELTE.map(nome => [nome, radice.dataset[nome]]));
}

/**
 * Tema e aspetto si vedono subito e si salvano sempre insieme, così il server non tiene mai metà di una scelta. I
 * salvataggi partono uno alla volta e, se nel frattempo l'utente ha cambiato ancora, si salva solo l'ultima scelta: il
 * server riceve le scelte nell'ordine in cui l'utente le ha fatte. Se il salvataggio dell'ultima scelta non riesce,
 * tornano tema, aspetto e voci salvati prima, con il motivo.
 *
 * @param {Element} gruppo contenitore dei radio di tema e aspetto, ognuno con data-scelta
 * @param {HTMLElement} radice elemento con data-tema e data-aspetto, di norma <html>
 * @param {Element} esito dove scrivere il motivo di un salvataggio non riuscito
 * @param {(scelta: {tema: string, aspetto: string}) => Promise<unknown>} salva salvataggio sul server
 */
export function collegaInterfaccia(gruppo, radice, esito, salva) {
    let salvata = sceltaDi(radice);
    let daSalvare = null;
    let inCorso = false;

    function ripristina(causa) {
        Object.assign(radice.dataset, salvata);
        for (const voce of gruppo.querySelectorAll('input[data-scelta]')) {
            voce.checked = voce.value === salvata[voce.dataset.scelta];
        }
        esito.textContent = `Scelta non salvata. ${causa.message}`;
    }

    async function salvaInOrdine() {
        inCorso = true;
        while (daSalvare !== null) {
            const scelta = daSalvare;
            daSalvare = null;
            try {
                await salva(scelta);
                salvata = scelta;
            } catch (causa) {
                if (daSalvare === null) ripristina(causa);
            }
        }
        inCorso = false;
    }

    gruppo.addEventListener('change', evento => {
        const nome = evento.target.dataset.scelta;
        if (!SCELTE.includes(nome)) return;
        radice.dataset[nome] = evento.target.value;
        daSalvare = sceltaDi(radice);
        esito.textContent = '';
        if (!inCorso) void salvaInOrdine();
    });
}

function collegaUscita(pulsante, esito, uscita) {
    pulsante.addEventListener('click', async () => {
        pulsante.disabled = true;
        esito.textContent = '';
        try {
            await uscita();
        } catch (causa) {
            esito.textContent = causa.message;
            pulsante.disabled = false;
        }
    });
}
