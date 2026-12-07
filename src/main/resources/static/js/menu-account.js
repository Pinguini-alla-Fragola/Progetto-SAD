import { api, esci } from './area-client.js';
import { collegaPannelloTestata } from './pannello-testata.js';

/** API del tema dell'account (#379): GET lo legge, PUT {tema} lo salva e risponde con lo stesso corpo. */
export const API_TEMA = '/api/account/tema';

function salvaTema(tema) {
    return api(API_TEMA, { method: 'PUT', body: { tema } });
}

/**
 * Menu dell'account nella testata (#380): tema applicato subito e salvato sull'account, uscita. Le pagine senza
 * menu, come quelle prima dell'accesso, restano come sono.
 *
 * @param {Document} doc pagina con il menu
 * @param {{salva?: (tema: string) => Promise<unknown>, esci?: () => Promise<void>, finestra?: Window}} dipendenze
 *        salvataggio del tema, uscita e finestra, sostituibili nei test
 */
export function collegaMenuAccount(doc = document, { salva = salvaTema, esci: uscita = esci, finestra = window } = {}) {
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
    collegaTema(pannello.querySelector('[data-temi]'), doc.documentElement, esito, salva);
    collegaUscita(pannello.querySelector('[data-esci]'), esito, uscita);
}

/**
 * Ogni scelta si vede subito. I salvataggi partono uno alla volta e, se nel frattempo l'utente ha cambiato ancora
 * tema, si salva solo l'ultima scelta: il server riceve le scelte nell'ordine in cui l'utente le ha fatte. Se il
 * salvataggio dell'ultima scelta non riesce, tornano il tema e la voce salvati prima, con il motivo.
 */
export function collegaTema(gruppo, radice, esito, salva) {
    let salvato = radice.dataset.tema;
    let daSalvare = null;
    let inCorso = false;

    function ripristina(causa) {
        radice.dataset.tema = salvato;
        for (const voce of gruppo.querySelectorAll('input')) voce.checked = voce.value === salvato;
        esito.textContent = `Tema non salvato. ${causa.message}`;
    }

    async function salvaInOrdine() {
        inCorso = true;
        while (daSalvare !== null) {
            const tema = daSalvare;
            daSalvare = null;
            try {
                await salva(tema);
                salvato = tema;
            } catch (causa) {
                if (daSalvare === null) ripristina(causa);
            }
        }
        inCorso = false;
    }

    gruppo.addEventListener('change', evento => {
        radice.dataset.tema = evento.target.value;
        daSalvare = evento.target.value;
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
